"""CARTUCHO READER — 5 interchangeable memory readers + CartuchoReader.load() factory.

Implements:
  1. TextRetrievalReader: traditional lexical/text context formatting
  2. SemanticReader: dense semantic embedding retrieval formatting
  3. StructuredGraphReader: structured IDs + relations + provenance formatting
  4. AdaptableNeuralReader: XMemTransfer-inspired multi-branch target-side projector
  5. ExperimentalResidualReader: original h'_t = h_t + g_t * alpha * m_t track
"""

from __future__ import annotations

import math
import time
from abc import ABC, abstractmethod
from dataclasses import dataclass, field
from typing import Any, Optional

import numpy as np

from .format import MemoryRecord

try:
    import torch
    import torch.nn as nn
    import torch.nn.functional as F
except ImportError:  # pragma: no cover
    torch = None
    nn = None
    F = None


@dataclass
class RetrievalHit:
    record: MemoryRecord
    score: float
    lexical_score: float = 0.0
    semantic_score: float = 0.0
    graph_score: float = 0.0
    vector: Optional[np.ndarray] = None
    channels: list[str] = field(default_factory=list)


@dataclass
class MemoryContext:
    query: str
    context: str
    hits: list[RetrievalHit]
    reader_mode: str
    hidden_state: Any = None
    gate_values: Any = None
    metadata: dict[str, Any] = field(default_factory=dict)


class BaseCartuchoReader(ABC):
    mode: str = "base"

    @abstractmethod
    def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
        """Convert retrieved hits into a model-consumable MemoryContext."""


class TextRetrievalReader(BaseCartuchoReader):
    """Reader 1: Traditional text/BM25 context compilation."""

    mode = "text"

    def __init__(self, max_chars: int = 1600) -> None:
        self.max_chars = int(max_chars)

    def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
        del kwargs
        lines = []
        used = 0
        for h in hits:
            line = f"- {h.record.content}"
            if used + len(line) + 1 > self.max_chars:
                break
            lines.append(line)
            used += len(line) + 1
        return MemoryContext(query=query, context="\n".join(lines), hits=hits, reader_mode=self.mode)


class SemanticReader(BaseCartuchoReader):
    """Reader 2: Dense semantic embedding reader (prefers semantic hits & pooled vector)."""

    mode = "semantic"

    def __init__(self, max_chars: int = 1600) -> None:
        self.max_chars = int(max_chars)

    def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
        del kwargs
        ordered = sorted(hits, key=lambda h: (h.semantic_score, h.score), reverse=True)
        lines = ["[SEMANTIC MEMORY]"]
        used = len(lines[0])
        for i, h in enumerate(ordered, start=1):
            line = f"{i}. (sim={h.semantic_score:.2f}) {h.record.content}"
            if used + len(line) + 1 > self.max_chars:
                break
            lines.append(line)
            used += len(line) + 1
        lines.append("[/SEMANTIC MEMORY]")
        return MemoryContext(query=query, context="\n".join(lines), hits=ordered, reader_mode=self.mode)


class StructuredGraphReader(BaseCartuchoReader):
    """Reader 3: Structured IDs, S-P-O triples, versions, confidence, and relations."""

    mode = "structured"

    def __init__(self, max_chars: int = 2000) -> None:
        self.max_chars = int(max_chars)

    def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
        del kwargs
        if not hits:
            return MemoryContext(query=query, context="", hits=[], reader_mode=self.mode)
        lines = ["[CARTUCHO STRUCTURED MEMORY]"]
        used = len(lines[0])
        for h in hits:
            r = h.record
            triple = f" | ({r.subject} -> {r.predicate} -> {r.object_value})" if r.subject and r.predicate else ""
            line = f"[{r.record_id} v{r.version} conf={r.confidence:.2f}{triple}] {r.content}"
            if used + len(line) + 1 > self.max_chars:
                break
            lines.append(line)
            used += len(line) + 1
        lines.append("[/CARTUCHO STRUCTURED MEMORY]")
        return MemoryContext(query=query, context="\n".join(lines), hits=hits, reader_mode=self.mode)


if nn is not None:

    class _RMSNorm(nn.Module):
        def __init__(self, dim: int, eps: float = 1e-6) -> None:
            super().__init__()
            self.eps = eps
            self.weight = nn.Parameter(torch.ones(dim))

        def forward(self, x: "torch.Tensor") -> "torch.Tensor":
            rms = x.pow(2).mean(dim=-1, keepdim=True).add(self.eps).sqrt()
            return (x / rms) * self.weight


    class AdaptableNeuralReader(nn.Module, BaseCartuchoReader):
        """Reader 4: XMemTransfer-inspired multi-branch low-rank target-side reader.

        Uses `num_branches` gating heads sharing a low-rank value projection W_V
        so that gate saturation in one branch does not cause dead-gate vanishing.
        Only this lightweight target-side reader is adapted per model architecture;
        the .engram cartridge remains shared and untouched.
        """

        mode = "neural"

        def __init__(
            self,
            d_mem: int = 256,
            d_model: int = 896,
            rank: int = 16,
            num_branches: int = 4,
            gate_bias_init: float = 0.0,
        ) -> None:
            super().__init__()
            self.d_mem = int(d_mem)
            self.d_model = int(d_model)
            self.rank = min(int(rank), self.d_mem, self.d_model)
            self.num_branches = max(1, int(num_branches))

            self.v_down = nn.Linear(self.d_mem, self.rank, bias=False)
            self.v_up = nn.Linear(self.rank, self.d_model, bias=False)
            self.k_downs = nn.ModuleList([nn.Linear(self.d_mem, self.rank, bias=False) for _ in range(self.num_branches)])
            self.k_ups = nn.ModuleList([nn.Linear(self.rank, self.d_model, bias=False) for _ in range(self.num_branches)])
            self.norm_h = _RMSNorm(self.d_model)
            self.norm_ks = nn.ModuleList([_RMSNorm(self.d_model) for _ in range(self.num_branches)])
            self.gate_bias = nn.Parameter(torch.full((self.num_branches,), float(gate_bias_init)))

            for layer in (self.v_down, self.v_up, *self.k_downs, *self.k_ups):
                nn.init.normal_(layer.weight, mean=0.0, std=0.02)

        @property
        def trainable_param_count(self) -> int:
            return sum(p.numel() for p in self.parameters() if p.requires_grad)

        def forward(self, h_t: "torch.Tensor", m_t: "torch.Tensor") -> tuple["torch.Tensor", "torch.Tensor"]:
            v = self.v_up(self.v_down(m_t))
            norm_h = self.norm_h(h_t)
            contribs = []
            gates = []
            for b in range(self.num_branches):
                k = self.k_ups[b](self.k_downs[b](m_t))
                logit = (norm_h * self.norm_ks[b](k)).sum(dim=-1) / math.sqrt(self.d_model)
                g = torch.sigmoid(logit + self.gate_bias[b])
                contribs.append(g.unsqueeze(-1) * v)
                gates.append(g)
            delta = torch.stack(contribs, dim=0).mean(dim=0)
            gate_mean = torch.stack(gates, dim=0).mean(dim=0)
            return h_t + delta, gate_mean

        def adapt(
            self,
            h_samples: "torch.Tensor",
            m_samples: "torch.Tensor",
            target_h: "torch.Tensor",
            *,
            steps: int = 40,
            lr: float = 3e-2,
        ) -> dict[str, float]:
            t0 = time.perf_counter()
            opt = torch.optim.AdamW(self.parameters(), lr=lr)
            with torch.no_grad():
                mse_before = float(F.mse_loss(self.forward(h_samples, m_samples)[0], target_h).item())
            for _ in range(steps):
                opt.zero_grad()
                h_pred, _ = self.forward(h_samples, m_samples)
                loss = F.mse_loss(h_pred, target_h)
                loss.backward()
                opt.step()
            with torch.no_grad():
                h_after, gate_after = self.forward(h_samples, m_samples)
                mse_after = float(F.mse_loss(h_after, target_h).item())
            return {
                "adapt_time_ms": round((time.perf_counter() - t0) * 1000.0, 2),
                "mse_before": mse_before,
                "mse_after": mse_after,
                "mean_gate": float(gate_after.mean().item()),
                "trainable_params": self.trainable_param_count,
            }

        def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
            h_t = kwargs.get("hidden_state")
            vecs = [h.vector for h in hits if h.vector is not None]
            weights = [max(1e-4, h.score) for h in hits if h.vector is not None]
            ctx_text = StructuredGraphReader().read(query, hits).context
            if not vecs or h_t is None:
                return MemoryContext(query=query, context=ctx_text, hits=hits, reader_mode=self.mode)
            w = np.asarray(weights, dtype=np.float32)
            w /= w.sum()
            pooled = torch.from_numpy(np.tensordot(w, np.stack(vecs, axis=0), axes=(0, 0)).astype(np.float32))
            m_t = pooled.to(device=h_t.device, dtype=h_t.dtype)
            while m_t.ndim < h_t.ndim:
                m_t = m_t.unsqueeze(0)
            m_t = m_t.expand(*h_t.shape[:-1], self.d_mem)
            with torch.no_grad():
                h_prime, gates = self.forward(h_t, m_t)
            return MemoryContext(
                query=query,
                context=ctx_text,
                hits=hits,
                reader_mode=self.mode,
                hidden_state=h_prime,
                gate_values=gates,
            )


class ExperimentalResidualReader(BaseCartuchoReader):
    """Reader 5: Original experimental cosine-gated residual injection h'_t = h_t + g_t * alpha * m_t."""

    mode = "residual"

    def __init__(self, tau: float = 0.88, smoothness: float = 20.0, alpha: float = 1.0) -> None:
        self.tau = float(tau)
        self.smoothness = float(smoothness)
        self.alpha = float(alpha)

    def inject_numpy(self, h_t: np.ndarray, m_t: np.ndarray, k_t: np.ndarray) -> tuple[np.ndarray, float, float]:
        h = np.asarray(h_t, dtype=np.float32).reshape(-1)
        m = np.asarray(m_t, dtype=np.float32).reshape(-1)
        k = np.asarray(k_t, dtype=np.float32).reshape(-1)
        if not (h.shape == m.shape == k.shape):
            raise ValueError("Residual injection requires h_t, m_t, k_t to share the same dimension")
        sim = float(np.clip(np.dot(h, k) / (np.linalg.norm(h) * np.linalg.norm(k) + 1e-12), -1.0, 1.0))
        gate = float(1.0 / (1.0 + math.exp(-self.smoothness * (sim - self.tau))))
        return h + gate * self.alpha * m, sim, gate

    def read(self, query: str, hits: list[RetrievalHit], **kwargs: Any) -> MemoryContext:
        h_t = kwargs.get("hidden_state")
        k_t = kwargs.get("anchor_key")
        ctx_text = TextRetrievalReader().read(query, hits).context
        if h_t is None or not hits or hits[0].vector is None:
            return MemoryContext(query=query, context=ctx_text, hits=hits, reader_mode=self.mode)
        m_t = hits[0].vector
        h_prime, sim, gate = self.inject_numpy(h_t, m_t, k_t if k_t is not None else m_t)
        return MemoryContext(
            query=query,
            context=ctx_text,
            hits=hits,
            reader_mode=self.mode,
            hidden_state=h_prime,
            gate_values=gate,
            metadata={"sim": sim, "gate": gate},
        )


class CartuchoReader:
    """Factory matching `CartuchoReader.load(model=..., mode=...)`."""

    @staticmethod
    def load(
        model: str = "generic",
        *,
        mode: str = "structured",
        d_mem: int = 256,
        d_model: int = 896,
        rank: int = 16,
    ) -> BaseCartuchoReader:
        del model  # Reader selection is decoupled from model weights unless mode='neural'
        if mode == "text":
            return TextRetrievalReader()
        if mode == "semantic":
            return SemanticReader()
        if mode == "structured":
            return StructuredGraphReader()
        if mode == "neural":
            if nn is None:
                raise RuntimeError("PyTorch is required for mode='neural'")
            return AdaptableNeuralReader(d_mem=d_mem, d_model=d_model, rank=rank)
        if mode == "residual":
            return ExperimentalResidualReader()
        raise ValueError(f"Unknown reader mode: {mode}")
