from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

from .cartridge import PortableEngramCartridge
from .ingest import TrainFreeDocumentIngestor, discover_documents
from .hooks import GatedSSDEngramHook


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def _get_hidden_size(model) -> int:
    cfg = model.config
    if getattr(cfg, "hidden_size", None):
        return int(cfg.hidden_size)
    text_cfg = getattr(cfg, "text_config", None)
    if text_cfg is not None and getattr(text_cfg, "hidden_size", None):
        return int(text_cfg.hidden_size)
    raise ValueError("Could not determine hidden_size from model config")


def load_model(model_id: str):
    device = get_device()
    tokenizer = AutoTokenizer.from_pretrained(model_id, trust_remote_code=True)
    try:
        model = AutoModelForCausalLM.from_pretrained(model_id, trust_remote_code=True)
    except ValueError:
        from transformers import AutoModelForImageTextToText
        model = AutoModelForImageTextToText.from_pretrained(model_id, trust_remote_code=True)
    model.eval()
    model.to(device)
    return model, tokenizer, device


def build_command(args):
    model, tokenizer, device = load_model(args.model)
    documents = discover_documents(args.ruta_docs)

    out = Path(args.out)
    cartridge = PortableEngramCartridge(
        out,
        model_id=args.model,
        hidden_size=_get_hidden_size(model),
        window_size=12,
        mode="rw",
    )

    ingestor = TrainFreeDocumentIngestor(model, tokenizer, cartridge, device)
    candidates, selected, source_count = ingestor.ingest(documents)
    cartridge.write_manifest([str(p) for p in documents])
    cartridge.close()

    print(json.dumps({
        "output": str(out),
        "sources": source_count,
        "candidate_positions": candidates,
        "saved_vectors": selected,
        "filtered_percent": round(100.0 * (1.0 - selected / candidates), 2) if candidates else 0.0,
    }, indent=2, ensure_ascii=False))


def inspect_command(args):
    path = Path(args.ruta_engram)
    manifest_path = path / "manifest.json"
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))

    total_bytes = sum(p.stat().st_size for p in path.rglob("*") if p.is_file())
    print(json.dumps({
        "manifest": manifest,
        "size_mb": round(total_bytes / (1024 ** 2), 3),
        "num_vectors": manifest["num_vectors"],
    }, indent=2, ensure_ascii=False))


def generate(model, tokenizer, device, prompt):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    with torch.no_grad():
        ids = model.generate(**inputs, do_sample=False, max_new_tokens=12, use_cache=True)[0]
    return tokenizer.decode(ids, skip_special_tokens=True)


def chat_command(args):
    cartridge = PortableEngramCartridge(args.cartridge, mode="r")
    manifest = cartridge.read_manifest() if cartridge.manifest_path.exists() else {}
    model_id = manifest.get("model_id", "Qwen/Qwen2.5-0.5B")
    model, tokenizer, device = load_model(model_id)
    hook = GatedSSDEngramHook(model, cartridge, tau=0.85, smoothness=12.0, alpha=1.0)

    print("TF-Engram chat. Empty line exits.")
    try:
        while True:
            prompt = input("> ").strip()
            if not prompt:
                break
            hook.reset()
            response = generate(model, tokenizer, device, prompt)
            print(response)
            print(f"hits={hook.hits}, cache_hits={cartridge.cache_hits}, cache_misses={cartridge.cache_misses}")
    finally:
        hook.remove()
        cartridge.close()


def main():
    parser = argparse.ArgumentParser(prog="tf-engram")
    sub = parser.add_subparsers(dest="command", required=True)

    build = sub.add_parser("build")
    build.add_argument("ruta_docs")
    build.add_argument("--out", required=True)
    build.add_argument("--model", default="Qwen/Qwen2.5-0.5B")
    build.set_defaults(func=build_command)

    inspect = sub.add_parser("inspect")
    inspect.add_argument("ruta_engram")
    inspect.set_defaults(func=inspect_command)

    chat = sub.add_parser("chat")
    chat.add_argument("--cartridge", required=True)
    chat.set_defaults(func=chat_command)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()
