"""CARTUCHO MEMORY FORMAT (.engram v2 with v1 backward compatibility).

Model-independent, tokenizer-independent canonical storage format:
  - Stable record IDs, canonical content, chunks, metadata, relations, provenance
  - Versioned manifest + creation/update timestamps + validity state + external refs
  - Optional model-agnostic semantic embeddings (float16 or int8) in separate slabs
  - Separate neural sidecars keyed by architecture space_id (never mixed)
"""

from __future__ import annotations

import hashlib
import json
import re
import unicodedata
import uuid
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Callable, Optional

import numpy as np

FORMAT_VERSION = "2.0.0"
_WORD_RE = re.compile(r"[a-z0-9]+(?:[-_][a-z0-9]+)*")


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).isoformat()


def canonicalize_text(text: str) -> str:
    """Tokenizer-independent NFKC + strip-accents + lowercase + whitespace collapse."""
    norm = unicodedata.normalize("NFKC", text).lower()
    norm = unicodedata.normalize("NFD", norm)
    norm = "".join(ch for ch in norm if not unicodedata.combining(ch))
    return " ".join(norm.split())


def canonical_words(text: str) -> list[str]:
    return _WORD_RE.findall(canonicalize_text(text))


def content_digest(
    content: str,
    subject: str = "",
    predicate: str = "",
    object_value: str = "",
) -> str:
    payload = "|".join([
        canonicalize_text(content),
        canonicalize_text(subject),
        canonicalize_text(predicate),
        canonicalize_text(object_value),
    ])
    return hashlib.sha256(payload.encode("utf-8")).hexdigest()[:24]


@dataclass
class Provenance:
    source_uri: str = "inline"
    extractor: str = "api"
    external_ref: str = ""
    source_hash: str = ""

    def to_json(self) -> str:
        return json.dumps(asdict(self), ensure_ascii=False, sort_keys=True)

    @classmethod
    def from_json(cls, raw: str) -> "Provenance":
        return cls(**json.loads(raw))


@dataclass
class MemoryRecord:
    """Model-agnostic knowledge record stored in .engram v2."""

    content: str
    kind: str = "fact"  # fact | document | chunk | entity | rule
    subject: str = ""
    predicate: str = ""
    object_value: str = ""
    record_id: str = field(default_factory=lambda: uuid.uuid4().hex[:16])
    provenance: Provenance = field(default_factory=Provenance)
    metadata: dict[str, Any] = field(default_factory=dict)
    valid_from: str = field(default_factory=utc_now_iso)
    valid_to: Optional[str] = None
    created_at: str = field(default_factory=utc_now_iso)
    updated_at: str = field(default_factory=utc_now_iso)
    version: int = 1
    supersedes_id: Optional[str] = None
    confidence: float = 1.0
    status: str = "active"  # active | superseded | deleted
    slab_row: int = -1

    @property
    def digest(self) -> str:
        return content_digest(self.content, self.subject, self.predicate, self.object_value)

    @property
    def normalized_text(self) -> str:
        parts = [self.content]
        if self.subject:
            parts.append(self.subject)
        if self.predicate:
            parts.append(self.predicate)
        if self.object_value:
            parts.append(self.object_value)
        return canonicalize_text(" ".join(parts))


@dataclass
class Relation:
    src_entity: str
    relation_type: str
    dst_entity: str
    record_id: str
    weight: float = 1.0
    valid_from: str = field(default_factory=utc_now_iso)
    valid_to: Optional[str] = None


@dataclass
class CartridgeManifest:
    name: str
    format_version: str = FORMAT_VERSION
    embed_dim: int = 256
    embed_space_id: str = "portable-hash-ngram-v1"
    slab_dtype: str = "float16"  # float16 | int8
    created_at: str = field(default_factory=utc_now_iso)
    updated_at: str = field(default_factory=utc_now_iso)
    active_records: int = 0
    total_records: int = 0
    slab_sha256: str = ""
    v1_legacy_compatible: bool = False
    neural_sidecars: dict[str, dict[str, Any]] = field(default_factory=dict)

    def to_json(self) -> str:
        return json.dumps(asdict(self), indent=2, ensure_ascii=False)

    @classmethod
    def from_json(cls, raw: str) -> "CartridgeManifest":
        data = json.loads(raw)
        # Support reading minimal/legacy fields gracefully
        return cls(
            name=data.get("name", data.get("model_id", "legacy")),
            format_version=data.get("format_version", "1.0.0"),
            embed_dim=int(data.get("embed_dim", data.get("hidden_size", 256))),
            embed_space_id=data.get("embed_space_id", "legacy"),
            slab_dtype=data.get("slab_dtype", data.get("dtype", "float16")),
            created_at=data.get("created_at", utc_now_iso()),
            updated_at=data.get("updated_at", utc_now_iso()),
            active_records=int(data.get("active_records", data.get("num_vectors", 0))),
            total_records=int(data.get("total_records", data.get("num_vectors", 0))),
            slab_sha256=data.get("slab_sha256", ""),
            v1_legacy_compatible=bool(data.get("v1_legacy_compatible", False)),
            neural_sidecars=data.get("neural_sidecars", {}),
        )


def detect_engram_version(path: str | Path) -> str:
    p = Path(path)
    if (p / "catalog.sqlite").exists():
        return "2"
    if (p / "index.sqlite").exists() and (p / "vectors.bin").exists():
        return "1"
    return "2"


class PortableSemanticEncoder:
    """Fast, deterministic, tokenizer-independent semantic encoder (CPU-friendly)."""

    def __init__(self, dim: int = 256, space_id: str = "portable-hash-ngram-v1") -> None:
        if dim <= 0:
            raise ValueError("dim must be positive")
        self.dim = int(dim)
        self.space_id = space_id
        self._cache: dict[str, tuple[int, float]] = {}

    def _index_sign(self, token: str) -> tuple[int, float]:
        cached = self._cache.get(token)
        if cached is not None:
            return cached
        digest = hashlib.blake2b(token.encode("utf-8"), digest_size=8).digest()
        val = int.from_bytes(digest, "little", signed=False)
        res = (val % self.dim, 1.0 if ((val >> 32) & 1) == 0 else -1.0)
        if len(self._cache) < 32768:
            self._cache[token] = res
        return res

    def encode(self, text: str) -> np.ndarray:
        vec = np.zeros(self.dim, dtype=np.float32)
        words = _WORD_RE.findall(canonicalize_text(text))
        for w in words:
            idx, sign = self._index_sign(f"w:{w}")
            vec[idx] += sign
            if len(w) >= 4:
                padded = f"<{w}>"
                for n in (3, 4):
                    for i in range(len(padded) - n + 1):
                        ci, cs = self._index_sign(f"c{n}:{padded[i:i+n]}")
                        vec[ci] += cs * 0.35
        for i in range(len(words) - 1):
            bi, bs = self._index_sign(f"bg:{words[i]}_{words[i+1]}")
            vec[bi] += bs * 0.85

        norm = float(np.linalg.norm(vec))
        if norm > 1e-12:
            vec /= norm
        return vec

    def encode_batch(self, texts: list[str]) -> np.ndarray:
        if not texts:
            return np.zeros((0, self.dim), dtype=np.float32)
        return np.stack([self.encode(t) for t in texts], axis=0)


EncoderFn = Callable[[str], np.ndarray]
