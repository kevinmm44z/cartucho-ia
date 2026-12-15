"""CARTUCHO EVOLUTION ENGINE — Transactional, incremental dynamic memory."""

from __future__ import annotations

from dataclasses import dataclass
from typing import Optional, Sequence

import numpy as np

from .format import (
    EncoderFn,
    MemoryRecord,
    Provenance,
    Relation,
    canonicalize_text,
    utc_now_iso,
)
from .storage import HierarchicalStorageEngine


@dataclass
class EvolutionResult:
    action: str  # inserted | deduplicated | superseded | updated | deleted
    record: Optional[MemoryRecord]
    superseded_ids: list[str]
    reason: str


class MemoryEvolutionEngine:
    """Manages incremental lifecycle of knowledge without rebuilding the cartridge."""

    def __init__(self, storage: HierarchicalStorageEngine, encoder: EncoderFn) -> None:
        self.storage = storage
        self.encoder = encoder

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
        allow_contradiction_supersede: bool = True,
    ) -> EvolutionResult:
        rec = MemoryRecord(
            content=content.strip(),
            kind=kind,
            subject=subject.strip(),
            predicate=predicate.strip(),
            object_value=object_value.strip(),
            provenance=provenance or Provenance(),
            metadata=metadata or {},
            confidence=max(0.0, min(1.0, float(confidence))),
        )

        # 1. Exact canonical digest deduplication
        existing = self.storage.find_active_by_digest(rec.digest)
        if existing is not None:
            new_conf = min(1.0, max(existing.confidence, rec.confidence) + 0.02)
            self.storage.update_record_status(existing.record_id, "active", confidence=new_conf)
            self.storage.log_revision(existing.record_id, "deduplicated", "Exact canonical digest match")
            existing.confidence = new_conf
            return EvolutionResult("deduplicated", existing, [], "exact_digest_match")

        # 2. Structured contradiction detection on (subject, predicate)
        superseded_ids: list[str] = []
        if allow_contradiction_supersede and rec.subject and rec.predicate:
            conflicts = self.storage.find_active_by_subject_predicate(rec.subject, rec.predicate)
            for old in conflicts:
                if canonicalize_text(old.object_value) == canonicalize_text(rec.object_value):
                    new_conf = min(1.0, max(old.confidence, rec.confidence) + 0.02)
                    self.storage.update_record_status(old.record_id, "active", confidence=new_conf)
                    self.storage.log_revision(old.record_id, "deduplicated", "Structured S-P-O match")
                    old.confidence = new_conf
                    return EvolutionResult("deduplicated", old, [], "structured_fact_match")

                self.storage.update_record_status(old.record_id, "superseded", valid_to=utc_now_iso())
                superseded_ids.append(old.record_id)
                rec.version = max(rec.version, old.version + 1)
                rec.supersedes_id = old.record_id

        vec = np.asarray(self.encoder(rec.normalized_text), dtype=np.float32)
        rels: list[Relation] = []
        if rec.subject and rec.object_value:
            rels.append(Relation(rec.subject, rec.predicate or "relates_to", rec.object_value, rec.record_id, rec.confidence))
        if relations:
            for src, rel_type, dst in relations:
                rels.append(Relation(src, rel_type, dst, rec.record_id, rec.confidence))

        self.storage.insert_batch([(rec, vec)], relations=rels)

        if superseded_ids:
            self.storage.log_revision(
                rec.record_id,
                "superseded",
                f"Resolved contradiction for ({rec.subject}, {rec.predicate})",
                previous_record_id=superseded_ids[-1],
            )
            return EvolutionResult("superseded", rec, superseded_ids, "contradiction_resolved")

        self.storage.log_revision(rec.record_id, "inserted", "New active memory record")
        return EvolutionResult("inserted", rec, [], "new_record")

    def add_batch(self, items: Sequence[dict]) -> list[MemoryRecord]:
        """High-throughput batched ingestion (single slab write + single SQLite transaction)."""
        if not items:
            return []
        records: list[MemoryRecord] = []
        texts: list[str] = []
        relations: list[Relation] = []
        seen_digests: set[str] = set()

        for item in items:
            rec = MemoryRecord(
                content=str(item["content"]).strip(),
                kind=str(item.get("kind", "fact")),
                subject=str(item.get("subject", "")).strip(),
                predicate=str(item.get("predicate", "")).strip(),
                object_value=str(item.get("object_value", "")).strip(),
                provenance=item.get("provenance") or Provenance(),
                metadata=item.get("metadata") or {},
                confidence=max(0.0, min(1.0, float(item.get("confidence", 1.0)))),
            )
            d = rec.digest
            if d in seen_digests or self.storage.find_active_by_digest(d) is not None:
                continue
            seen_digests.add(d)
            records.append(rec)
            texts.append(rec.normalized_text)
            if rec.subject and rec.object_value:
                relations.append(Relation(rec.subject, rec.predicate or "relates_to", rec.object_value, rec.record_id, rec.confidence))

        if not records:
            return []

        vecs = np.stack([np.asarray(self.encoder(t), dtype=np.float32) for t in texts], axis=0)
        return self.storage.insert_batch(list(zip(records, vecs)), relations=relations)

    def update(self, record_id: str, new_content: str, *, reason: str = "manual_update") -> EvolutionResult:
        old = self.storage.get_record(record_id)
        if old is None:
            return EvolutionResult("updated", None, [], "not_found")
        self.storage.update_record_status(old.record_id, "superseded", valid_to=utc_now_iso())
        new_rec = MemoryRecord(
            content=new_content.strip(),
            kind=old.kind,
            subject=old.subject,
            predicate=old.predicate,
            object_value=old.object_value,
            provenance=old.provenance,
            metadata=old.metadata,
            version=old.version + 1,
            supersedes_id=old.record_id,
            confidence=old.confidence,
        )
        vec = np.asarray(self.encoder(new_rec.normalized_text), dtype=np.float32)
        rels = []
        if new_rec.subject and new_rec.object_value:
            rels.append(Relation(new_rec.subject, new_rec.predicate or "relates_to", new_rec.object_value, new_rec.record_id, new_rec.confidence))
        self.storage.insert_batch([(new_rec, vec)], relations=rels)
        self.storage.log_revision(new_rec.record_id, "updated", reason, previous_record_id=old.record_id)
        return EvolutionResult("updated", new_rec, [old.record_id], reason)

    def delete(self, record_id: str, reason: str = "obsolete") -> EvolutionResult:
        existing = self.storage.get_record(record_id)
        if existing is None:
            return EvolutionResult("deleted", None, [], "not_found")
        now = utc_now_iso()
        self.storage.update_record_status(record_id, "deleted", valid_to=now)
        self.storage.log_revision(record_id, "deleted", reason)
        existing.status = "deleted"
        existing.valid_to = now
        return EvolutionResult("deleted", existing, [], reason)

    def compact(self) -> dict[str, int]:
        stats = self.storage.compact()
        self.storage.log_revision("__system__", "compacted", f"Reclaimed {stats['reclaimed_rows']} rows")
        return stats
