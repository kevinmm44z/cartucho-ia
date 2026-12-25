from __future__ import annotations

import re
from pathlib import Path
from typing import Iterable

import torch

try:
    from .cartridge import PortableEngramCartridge
except ImportError:
    from cartridge import PortableEngramCartridge


try:
    from pypdf import PdfReader
except ImportError:
    PdfReader = None


def read_document(path: Path) -> str:
    suffix = path.suffix.lower()
    if suffix in {".txt", ".md"}:
        return path.read_text(encoding="utf-8", errors="replace")
    if suffix == ".pdf":
        if PdfReader is None:
            raise RuntimeError("pypdf is required to read PDF documents")
        reader = PdfReader(str(path))
        return "\n".join(page.extract_text() or "" for page in reader.pages)
    raise ValueError(f"Unsupported document type: {suffix}")


def clean_text(text: str) -> str:
    text = text.replace("\r\n", "\n").replace("\r", "\n")
    text = re.sub(r"[ \t]+", " ", text)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def discover_documents(path: str | Path) -> list[Path]:
    path = Path(path)
    if path.is_file():
        if path.suffix.lower() not in {".txt", ".md", ".pdf"}:
            raise ValueError("Only .txt, .md and .pdf files are supported")
        return [path]

    files = []
    for suffix in (".txt", ".md", ".pdf"):
        files.extend(sorted(path.rglob(f"*{suffix}")))
    return files


def chunk_text(text: str, tokenizer, min_tokens: int = 60, max_tokens: int = 120) -> list[str]:
    text = clean_text(text)
    if not text:
        return []

    paragraphs = [p.strip() for p in re.split(r"\n\s*\n", text) if p.strip()]
    chunks: list[str] = []

    for paragraph in paragraphs:
        ids = tokenizer(paragraph, add_special_tokens=False, truncation=False)["input_ids"]
        if len(ids) <= max_tokens:
            if len(ids) >= min_tokens // 2:
                chunks.append(paragraph)
            continue

        all_ids = tokenizer(paragraph, add_special_tokens=False)["input_ids"]
        cursor = 0
        while cursor < len(all_ids):
            end = min(cursor + max_tokens, len(all_ids))
            chunk_ids = all_ids[cursor:end]
            chunk = tokenizer.decode(chunk_ids, skip_special_tokens=True).strip()
            if chunk:
                chunks.append(chunk)
            cursor = end

    return chunks


def _get_last_decoder_layer(model):
    inner = getattr(model, "model", model)
    if hasattr(inner, "layers"):
        return inner.layers[-1]
    lang = getattr(inner, "language_model", None)
    if lang is not None and hasattr(lang, "layers"):
        return lang.layers[-1]
    raise ValueError("Could not locate decoder layers[-1] on model")


def capture_final_hidden(model, input_ids: torch.Tensor) -> tuple[torch.Tensor, torch.Tensor]:
    captured = []

    def hook(module, args, output):
        del module, args
        h_out = output[0] if isinstance(output, tuple) else output
        captured.append(h_out[0].detach().float().cpu())
        return output

    handle = _get_last_decoder_layer(model).register_forward_hook(hook)
    try:
        with torch.no_grad():
            outputs = model(input_ids=input_ids, use_cache=False)
    finally:
        handle.remove()

    if not captured:
        raise RuntimeError("Final hidden state was not captured")

    hidden = captured[-1]
    logits = None
    with torch.no_grad():
        logits = outputs.logits[0].detach().float().cpu()
    return hidden, logits


class TrainFreeDocumentIngestor:
    def __init__(
        self,
        model,
        tokenizer,
        cartridge: PortableEngramCartridge,
        device: torch.device,
        surprise_percentile: float = 55.0,
    ) -> None:
        self.model = model
        self.tokenizer = tokenizer
        self.cartridge = cartridge
        self.device = device
        self.surprise_percentile = surprise_percentile

    def ingest(self, documents: Iterable[Path]) -> tuple[int, int, int]:
        import time

        started = time.perf_counter()
        doc_list = list(documents)
        total_candidates = 0
        selected = 0

        fact_lines: list[str] = []
        for path in doc_list:
            text = clean_text(read_document(path))
            for para in text.split("\n"):
                p = para.strip()
                if len(p) >= 12 and not p.startswith("#"):
                    fact_lines.append(p)
            chunks = chunk_text(text, self.tokenizer)

            for chunk in chunks:
                chunk_ids = self.tokenizer(chunk, add_special_tokens=False)["input_ids"]
                if len(chunk_ids) < 4:
                    continue

                base_tensor = torch.tensor([chunk_ids], dtype=torch.long, device=self.device)
                h_base, logits_base = capture_final_hidden(self.model, base_tensor)

                sep_ids = self.tokenizer("\n\n", add_special_tokens=False)["input_ids"]
                double_ids = chunk_ids + sep_ids + chunk_ids
                double_tensor = torch.tensor([double_ids], dtype=torch.long, device=self.device)
                h_double, _ = capture_final_hidden(self.model, double_tensor)
                h_ctx = h_double[-len(chunk_ids):].float().cpu()

                targets = torch.tensor(chunk_ids[1:], dtype=torch.long)
                shifted_logits = logits_base[:-1].float().cpu()
                losses = torch.nn.functional.cross_entropy(
                    shifted_logits,
                    targets,
                    reduction="none",
                )

                total_candidates += max(0, len(chunk_ids) - 3)

                for pos in range(3, len(chunk_ids)):
                    # Use next-token surprise losses[pos] when available; fall back to losses[pos - 1] on the last token
                    loss_idx = pos if pos < losses.numel() else pos - 1
                    if loss_idx < 0 or loss_idx >= losses.numel():
                        continue
                    if float(losses[loss_idx].item()) < 1.0:
                        continue

                    h_ctx_pos = h_ctx[pos].float()
                    h_base_pos = h_base[pos].float()
                    m_t = h_ctx_pos - h_base_pos
                    k_t = torch.nn.functional.normalize(h_base_pos, p=2, dim=-1)

                    if m_t.numel() != self.cartridge.hidden_size:
                        raise ValueError(
                            f"Residual hidden size {m_t.numel()} does not match cartridge {self.cartridge.hidden_size}"
                        )

                    prefixes = [chunk_ids[pos - 3:pos + 1]]
                    prefixes.append(chunk_ids[pos - 2:pos + 1])
                    self.cartridge.put_gated_multi(prefixes, m_t, k_t)
                    selected += 1

        self.cartridge.flush_memmaps()
        if fact_lines:
            facts_path = Path(self.cartridge.path) / "facts.txt"
            facts_path.write_text("\n".join(fact_lines) + "\n", encoding="utf-8")
        elapsed = time.perf_counter() - started
        print(f"Tiempo de ingesta doble pasada={elapsed:.3f} s")
        return total_candidates, selected, len(doc_list)
