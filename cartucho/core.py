"""CARTUCHO CORE — Model-independent memory engine and public developer API."""

from __future__ import annotations

from collections import defaultdict
from pathlib import Path
from typing import Any, Optional, Sequence

import numpy as np

from .evolution import EvolutionResult, MemoryEvolutionEngine
from .format import (
    EncoderFn,
    MemoryRecord,
    PortableSemanticEncoder,
    Provenance,
    canonical_words,
    canonicalize_text,
)
from .readers import (
    BaseCartuchoReader,
    CartuchoReader,
    MemoryContext,
    RetrievalHit,
    StructuredGraphReader,
)
from .storage import HierarchicalStorageEngine, StorageTelemetry


class HybridRetrievalEngine:
    """Combines FTS5/BM25 + vectorized mmap semantic cosine + 1-hop graph + temporal + Markov prefetch."""

    def __init__(
        self,
        storage: HierarchicalStorageEngine,
        encoder: EncoderFn,
        *,
        w_lexical: float = 0.45,
        w_semantic: float = 0.40,
        w_graph: float = 0.15,
        min_semantic_sim: float = 0.08,
        enable_prefetch: bool = True,
    ) -> None:
        self.storage = storage
        self.encoder = encoder
        self.w_lexical = float(w_lexical)
        self.w_semantic = float(w_semantic)
        self.w_graph = float(w_graph)
        self.min_semantic_sim = float(min_semantic_sim)
        self.enable_prefetch = bool(enable_prefetch)
        self._last_top_id: Optional[str] = None
        self._transitions: dict[str, dict[str, int]] = defaultdict(lambda: defaultdict(int))

    @staticmethod
    def _build_fts_query(query: str) -> str:
        words = [w for w in canonical_words(query) if len(w) >= 2]
        return " OR ".join(f'"{w}"' for w in words[:16]) if words else ""

    def retrieve(
        self,
        query: str,
        *,
        top_k: int = 5,
        mode: str = "hybrid",  # hybrid | lexical | semantic
        as_of: Optional[str] = None,
        min_confidence: float = 0.0,
    ) -> list[RetrievalHit]:
        if mode not in {"hybrid", "lexical", "semantic"}:
            raise ValueError(f"Unsupported mode: {mode}")

        query_vec = np.asarray(self.encoder(canonicalize_text(query)), dtype=np.float32)

        lex_scores: dict[str, float] = {}
        if mode in {"hybrid", "lexical"}:
            fts_q = self._build_fts_query(query)
            if fts_q:
                raw_lex = self.storage.fts_search(fts_q, limit=max(top_k * 5, 25))
                if raw_lex:
                    max_lex = max(s for _, s in raw_lex) or 1.0
                    for rid, s in raw_lex:
                        lex_scores[rid] = max(0.0, s / max_lex)

        sem_scores: dict[str, float] = {}
        cached_vecs: dict[str, np.ndarray] = {}
        if mode in {"hybrid", "semantic"}:
            sem_hits = self.storage.vectorized_semantic_topk(
                query_vec, top_k=max(top_k * 5, 25), min_sim=self.min_semantic_sim
            )
            for rid, sim, vec in sem_hits:
                sem_scores[rid] = max(0.0, sim)
                cached_vecs[rid] = vec

        graph_scores: dict[str, float] = {}
        if mode == "hybrid":
            seed_ids = list(dict.fromkeys(list(lex_scores.keys())[:5] + list(sem_scores.keys())[:5]))
            entities: list[str] = []
            for rid in seed_ids:
                r = self.storage.get_record(rid)
                if r is None:
                    continue
                if r.subject:
                    entities.append(r.subject)
                if r.object_value:
                    entities.append(r.object_value)
            if entities:
                for n_rid, w in self.storage.get_neighbor_record_ids(entities, limit=top_k * 4):
                    if n_rid not in seed_ids:
                        graph_scores[n_rid] = min(1.0, w)

        all_ids = set(lex_scores) | set(sem_scores) | set(graph_scores)
        hits: list[RetrievalHit] = []
        for rid in all_ids:
            rec = self.storage.get_record(rid)
            if rec is None or rec.status != "active" or rec.confidence < min_confidence:
                continue
            if as_of is not None:
                if rec.valid_from > as_of or (rec.valid_to is not None and rec.valid_to <= as_of):
                    continue
            l_s = lex_scores.get(rid, 0.0)
            s_s = sem_scores.get(rid, 0.0)
            g_s = graph_scores.get(rid, 0.0)
            fused = l_s if mode == "lexical" else (s_s if mode == "semantic" else self.w_lexical * l_s + self.w_semantic * s_s + self.w_graph * g_s)
            fused *= 0.8 + 0.2 * rec.confidence
            channels = [c for c, v in (("lexical", l_s), ("semantic", s_s), ("graph", g_s)) if v > 0]
            vec = cached_vecs.get(rid)
            if vec is None and rec.slab_row >= 0:
                vec = self.storage.get_vector(rec.slab_row)
            hits.append(RetrievalHit(rec, float(fused), float(l_s), float(s_s), float(g_s), vec, channels))

        hits.sort(key=lambda h: h.score, reverse=True)
        top_hits = hits[:top_k]

        if self.enable_prefetch and top_hits:
            self._prefetch_next(top_hits)
        return top_hits

    def _prefetch_next(self, top_hits: list[RetrievalHit]) -> None:
        cur = top_hits[0].record.record_id
        if self._last_top_id is not None and self._last_top_id != cur:
            self._transitions[self._last_top_id][cur] += 1
        self._last_top_id = cur

        rows: list[int] = []
        for nxt, _ in sorted(self._transitions.get(cur, {}).items(), key=lambda kv: kv[1], reverse=True)[:4]:
            r = self.storage.get_record(nxt)
            if r is not None and r.slab_row >= 0:
                rows.append(r.slab_row)
        ents = [h.record.subject for h in top_hits[:2] if h.record.subject]
        ents.extend(h.record.object_value for h in top_hits[:2] if h.record.object_value)
        if ents:
            for n_rid, _ in self.storage.get_neighbor_record_ids(ents, limit=4):
                r = self.storage.get_record(n_rid)
                if r is not None and r.slab_row >= 0:
                    rows.append(r.slab_row)
        if rows:
            self.storage.prefetch_rows_async(rows, pin_to_l1=True)


class Cartucho:
    """Public developer API for model-independent .engram memory cartridges."""

    def __init__(
        self,
        path: str | Path,
        *,
        name: str = "default",
        embed_dim: int = 256,
        slab_dtype: str = "float16",
        encoder: Optional[EncoderFn] = None,
        max_l1_items: int = 64,
        max_l2_items: int = 512,
        enable_prefetch: bool = True,
    ) -> None:
        self._default_encoder = PortableSemanticEncoder(dim=embed_dim)
        self.encoder: EncoderFn = encoder or self._default_encoder.encode
        self.storage = HierarchicalStorageEngine(
            cartridge_dir=path,
            name=name,
            embed_dim=embed_dim,
            embed_space_id=getattr(encoder, "space_id", self._default_encoder.space_id),
            slab_dtype=slab_dtype,
            max_l1_items=max_l1_items,
            max_l2_items=max_l2_items,
        )
        self.evolution = MemoryEvolutionEngine(self.storage, self.encoder)
        self.retrieval = HybridRetrievalEngine(self.storage, self.encoder, enable_prefetch=enable_prefetch)
        self.default_reader: BaseCartuchoReader = StructuredGraphReader()

    @classmethod
    def open(
        cls,
        path: str | Path,
        *,
        name: str = "default",
        embed_dim: int = 256,
        slab_dtype: str = "float16",
        encoder: Optional[EncoderFn] = None,
        max_l1_items: int = 64,
        max_l2_items: int = 512,
        enable_prefetch: bool = True,
    ) -> "Cartucho":
        return cls(
            path=path,
            name=name,
            embed_dim=embed_dim,
            slab_dtype=slab_dtype,
            encoder=encoder,
            max_l1_items=max_l1_items,
            max_l2_items=max_l2_items,
            enable_prefetch=enable_prefetch,
        )

    def add(
        self,
        content: str,
        *,
        kind: str = "fact",
        subject: str = "",
        predicate: str = "",
        object_value: str = "",
        provenance: Optional[Provenance] = None,
        metadata: Optional[dict] = None,
        confidence: float = 1.0,
        relations: Optional[list[tuple[str, str, str]]] = None,
    ) -> EvolutionResult:
        return self.evolution.add(
            content=content,
            kind=kind,
            subject=subject,
            predicate=predicate,
            object_value=object_value,
            provenance=provenance,
            metadata=metadata,
            confidence=confidence,
            relations=relations,
        )

    def add_many(self, items: Sequence[dict]) -> list[MemoryRecord]:
        return self.evolution.add_batch(items)

    def search(
        self,
        query: str,
        *,
        top_k: int = 5,
        mode: str = "hybrid",
        as_of: Optional[str] = None,
        min_confidence: float = 0.0,
    ) -> list[RetrievalHit]:
        return self.retrieval.retrieve(
            query=query,
            top_k=top_k,
            mode=mode,
            as_of=as_of,
            min_confidence=min_confidence,
        )

    def retrieve(
        self,
        query: str,
        *,
        reader: Optional[BaseCartuchoReader] = None,
        top_k: int = 5,
        mode: str = "hybrid",
        **reader_kwargs: Any,
    ) -> MemoryContext:
        hits = self.search(query, top_k=top_k, mode=mode)
        active = reader or self.default_reader
        return active.read(query, hits, **reader_kwargs)

    def update(self, record_id: str, new_content: str, *, reason: str = "manual_update") -> EvolutionResult:
        return self.evolution.update(record_id, new_content, reason=reason)

    def delete(self, record_id: str, *, reason: str = "obsolete") -> EvolutionResult:
        return self.evolution.delete(record_id, reason=reason)

    def compact(self) -> dict[str, int]:
        return self.evolution.compact()

    def save(self) -> None:
        self.storage.save()

    def verify_integrity(self) -> dict[str, object]:
        return self.storage.verify_integrity()

    def telemetry(self) -> StorageTelemetry:
        return self.storage.telemetry

    def close(self) -> None:
        self.storage.close()

    def __enter__(self) -> "Cartucho":
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        self.close()
