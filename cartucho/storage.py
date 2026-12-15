"""CARTUCHO STORAGE ENGINE — Hierarchical L1 (Pinned) -> L2 (LRU) -> L3 (SSD mmap + SQLite WAL).

Key efficiency features:
  - Bounded RAM cache (L1 + L2 LRU) so cartridge size scales independently of RAM.
  - Block-vectorized cosine scan directly over SSD mmap slabs (4096 rows/block).
  - Batched ingestion (`insert_batch`) with single SQLite COMMIT and single slab write.
  - Supports float16 and int8 quantized slabs + SHA-256 integrity verification.
  - Backward-compatible read/import of v1 .engram cartridges (index.sqlite + vectors.bin).
"""

from __future__ import annotations

import hashlib
import json
import os
import sqlite3
import threading
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, Optional

import numpy as np

try:
    import psutil
except ImportError:  # pragma: no cover
    psutil = None

from .format import (
    CartridgeManifest,
    MemoryRecord,
    Provenance,
    Relation,
    canonicalize_text,
    detect_engram_version,
    utc_now_iso,
)


@dataclass
class StorageTelemetry:
    l1_hits: int = 0
    l2_hits: int = 0
    l3_reads: int = 0
    evictions: int = 0
    prefetch_submitted: int = 0
    prefetch_loaded: int = 0
    bytes_read_from_disk: int = 0

    @property
    def total_lookups(self) -> int:
        return self.l1_hits + self.l2_hits + self.l3_reads

    @property
    def cache_hit_rate(self) -> float:
        total = self.total_lookups
        return (100.0 * (self.l1_hits + self.l2_hits) / total) if total else 0.0

    @staticmethod
    def rss_mb() -> float:
        if psutil is None:
            return 0.0
        return psutil.Process(os.getpid()).memory_info().rss / (1024 * 1024)


class HierarchicalStorageEngine:
    """Thread-safe, bounded-RAM hierarchical storage engine for .engram cartridges."""

    def __init__(
        self,
        cartridge_dir: str | Path,
        name: str = "default",
        embed_dim: int = 256,
        embed_space_id: str = "portable-hash-ngram-v1",
        slab_dtype: str = "float16",  # float16 | int8
        max_l1_items: int = 64,
        max_l2_items: int = 512,
        promote_threshold: int = 3,
        prefetch_workers: int = 2,
    ) -> None:
        if slab_dtype not in {"float16", "int8"}:
            raise ValueError("slab_dtype must be 'float16' or 'int8'")

        self.path = Path(cartridge_dir)
        self.path.mkdir(parents=True, exist_ok=True)
        self.slabs_dir = self.path / "slabs"
        self.slabs_dir.mkdir(parents=True, exist_ok=True)

        self.manifest_path = self.path / "manifest.json"
        self.db_path = self.path / "catalog.sqlite"

        self.max_l1_items = max(1, int(max_l1_items))
        self.max_l2_items = max(1, int(max_l2_items))
        self.promote_threshold = max(1, int(promote_threshold))

        self._db_lock = threading.RLock()
        self._cache_lock = threading.RLock()
        self._slab_lock = threading.RLock()

        legacy_v1 = detect_engram_version(self.path) == "1"

        if self.manifest_path.exists() and not legacy_v1:
            self.manifest = CartridgeManifest.from_json(
                self.manifest_path.read_text(encoding="utf-8")
            )
            self.embed_dim = self.manifest.embed_dim
            self.slab_dtype_name = self.manifest.slab_dtype if self.manifest.slab_dtype in {"float16", "int8"} else "float16"
        else:
            self.embed_dim = int(embed_dim)
            self.slab_dtype_name = slab_dtype
            self.manifest = CartridgeManifest(
                name=name,
                embed_dim=self.embed_dim,
                embed_space_id=embed_space_id,
                slab_dtype=self.slab_dtype_name,
                v1_legacy_compatible=legacy_v1,
            )

        self._dtype = np.dtype(self.slab_dtype_name)
        self._row_bytes = self.embed_dim * self._dtype.itemsize
        self.semantic_slab_path = self.slabs_dir / f"semantic_{self.slab_dtype_name}.bin"
        if not self.semantic_slab_path.exists():
            self.semantic_slab_path.write_bytes(b"")

        self._conn = sqlite3.connect(
            str(self.db_path),
            check_same_thread=False,
            timeout=30.0,
        )
        self._conn.row_factory = sqlite3.Row
        self._init_schema()

        self._mmap: Optional[np.memmap] = None
        self._slab_rows: int = 0
        self._reopen_slab()

        self._l1_cache: OrderedDict[int, np.ndarray] = OrderedDict()
        self._l2_cache: OrderedDict[int, np.ndarray] = OrderedDict()
        self._access_counts: dict[int, int] = {}

        self.telemetry = StorageTelemetry()
        self._executor = ThreadPoolExecutor(
            max_workers=max(1, prefetch_workers),
            thread_name_prefix="cartucho-prefetch",
        )
        self._closed = False

        if legacy_v1:
            self._import_v1_metadata()
        self._save_manifest()

    def _init_schema(self) -> None:
        with self._db_lock:
            self._conn.execute("PRAGMA journal_mode=WAL;")
            self._conn.execute("PRAGMA synchronous=NORMAL;")
            self._conn.execute("PRAGMA temp_store=MEMORY;")
            self._conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS memory_records (
                    record_id TEXT PRIMARY KEY,
                    digest TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    subject TEXT NOT NULL,
                    predicate TEXT NOT NULL,
                    object_value TEXT NOT NULL,
                    content TEXT NOT NULL,
                    normalized_text TEXT NOT NULL,
                    provenance_json TEXT NOT NULL,
                    metadata_json TEXT NOT NULL,
                    valid_from TEXT NOT NULL,
                    valid_to TEXT,
                    created_at TEXT NOT NULL,
                    updated_at TEXT NOT NULL,
                    version INTEGER NOT NULL,
                    supersedes_id TEXT,
                    confidence REAL NOT NULL,
                    status TEXT NOT NULL,
                    slab_row INTEGER NOT NULL
                );
                CREATE INDEX IF NOT EXISTS idx_rec_status ON memory_records(status);
                CREATE INDEX IF NOT EXISTS idx_rec_digest ON memory_records(digest);
                CREATE INDEX IF NOT EXISTS idx_rec_sp ON memory_records(subject, predicate, status);
                CREATE INDEX IF NOT EXISTS idx_rec_slab_row ON memory_records(slab_row);

                CREATE VIRTUAL TABLE IF NOT EXISTS fts_records USING fts5(
                    record_id UNINDEXED,
                    normalized_text,
                    subject,
                    predicate,
                    object_value
                );

                CREATE TABLE IF NOT EXISTS relations (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    src_entity TEXT NOT NULL,
                    relation_type TEXT NOT NULL,
                    dst_entity TEXT NOT NULL,
                    record_id TEXT NOT NULL,
                    weight REAL NOT NULL,
                    valid_from TEXT NOT NULL,
                    valid_to TEXT
                );
                CREATE INDEX IF NOT EXISTS idx_rel_src ON relations(src_entity);
                CREATE INDEX IF NOT EXISTS idx_rel_dst ON relations(dst_entity);
                CREATE INDEX IF NOT EXISTS idx_rel_rec ON relations(record_id);

                CREATE TABLE IF NOT EXISTS revisions (
                    rev_id INTEGER PRIMARY KEY AUTOINCREMENT,
                    record_id TEXT NOT NULL,
                    action TEXT NOT NULL,
                    reason TEXT NOT NULL,
                    previous_record_id TEXT,
                    timestamp TEXT NOT NULL
                );
                """
            )
            self._conn.commit()

    def _import_v1_metadata(self) -> None:
        """Preserve compatibility with v1 .engram cartridges (index.sqlite + manifest.json)."""
        v1_manifest_path = self.path / "manifest.json"
        if v1_manifest_path.exists():
            try:
                v1_meta = json.loads(v1_manifest_path.read_text(encoding="utf-8"))
                self.manifest.neural_sidecars["v1_residual"] = {
                    "model_id": v1_meta.get("model_id", "unknown"),
                    "hidden_size": v1_meta.get("hidden_size", 0),
                    "num_vectors": v1_meta.get("num_vectors", 0),
                    "vectors_file": "vectors.bin",
                    "keys_file": "keys.bin",
                    "index_file": "index.sqlite",
                }
            except Exception:
                pass

    def _save_manifest(self) -> None:
        self.manifest.updated_at = utc_now_iso()
        self.manifest_path.write_text(self.manifest.to_json(), encoding="utf-8")

    def _reopen_slab(self) -> None:
        with self._slab_lock:
            size = self.semantic_slab_path.stat().st_size
            if size % self._row_bytes != 0:
                raise ValueError(f"Corrupted slab: {size} bytes not aligned to {self._row_bytes}")
            rows = size // self._row_bytes
            self._slab_rows = rows
            self._mmap = (
                np.memmap(
                    str(self.semantic_slab_path),
                    mode="r",
                    dtype=self._dtype,
                    shape=(rows, self.embed_dim),
                )
                if rows > 0
                else None
            )

    def _encode_slab_rows(self, vectors: np.ndarray) -> bytes:
        arr = np.asarray(vectors, dtype=np.float32)
        if arr.ndim == 1:
            arr = arr.reshape(1, -1)
        if arr.shape[1] != self.embed_dim:
            raise ValueError(f"Expected dim {self.embed_dim}, got {arr.shape[1]}")
        if self.slab_dtype_name == "int8":
            # Symmetric unit-vector quantization: scale by 127.0 (vectors are L2-normalized)
            q = np.clip(np.rint(arr * 127.0), -127, 127).astype(np.int8)
            return q.tobytes(order="C")
        return arr.astype(np.float16, copy=False).tobytes(order="C")

    def _decode_slab_rows(self, raw_slice: np.ndarray) -> np.ndarray:
        if self.slab_dtype_name == "int8":
            return raw_slice.astype(np.float32) / 127.0
        return raw_slice.astype(np.float32)

    def append_vectors_batch(self, vectors: np.ndarray) -> int:
        raw = self._encode_slab_rows(vectors)
        n_rows = 1 if vectors.ndim == 1 else vectors.shape[0]
        with self._slab_lock:
            start_row = self._slab_rows
            with open(self.semantic_slab_path, "ab") as fh:
                fh.write(raw)
            self._slab_rows = start_row + n_rows
            self._mmap = np.memmap(
                str(self.semantic_slab_path),
                mode="r",
                dtype=self._dtype,
                shape=(self._slab_rows, self.embed_dim),
            )
        return start_row

    def _put_l1(self, row_id: int, vec: np.ndarray) -> None:
        with self._cache_lock:
            self._l1_cache[row_id] = vec
            self._l1_cache.move_to_end(row_id)
            while len(self._l1_cache) > self.max_l1_items:
                evicted_row, evicted_vec = self._l1_cache.popitem(last=False)
                self._l2_cache[evicted_row] = evicted_vec
                self._l2_cache.move_to_end(evicted_row)
                self._trim_l2_locked()

    def _put_l2(self, row_id: int, vec: np.ndarray) -> None:
        with self._cache_lock:
            if row_id in self._l1_cache:
                self._l1_cache.move_to_end(row_id)
                return
            self._l2_cache[row_id] = vec
            self._l2_cache.move_to_end(row_id)
            self._trim_l2_locked()

    def _trim_l2_locked(self) -> None:
        while len(self._l2_cache) > self.max_l2_items:
            self._l2_cache.popitem(last=False)
            self.telemetry.evictions += 1

    def get_vector(self, row_id: int, *, record_telemetry: bool = True) -> Optional[np.ndarray]:
        if row_id < 0:
            return None
        with self._cache_lock:
            if row_id in self._l1_cache:
                self._l1_cache.move_to_end(row_id)
                if record_telemetry:
                    self.telemetry.l1_hits += 1
                return self._l1_cache[row_id]

            if row_id in self._l2_cache:
                vec = self._l2_cache[row_id]
                self._l2_cache.move_to_end(row_id)
                self._access_counts[row_id] = self._access_counts.get(row_id, 0) + 1
                if self._access_counts[row_id] >= self.promote_threshold:
                    del self._l2_cache[row_id]
                    self._put_l1(row_id, vec)
                if record_telemetry:
                    self.telemetry.l2_hits += 1
                return vec

        with self._slab_lock:
            if self._mmap is None or row_id >= self._slab_rows:
                return None
            vec = self._decode_slab_rows(np.array(self._mmap[row_id], copy=True))

        if record_telemetry:
            self.telemetry.l3_reads += 1
            self.telemetry.bytes_read_from_disk += self._row_bytes

        self._access_counts[row_id] = self._access_counts.get(row_id, 0) + 1
        self._put_l2(row_id, vec)
        return vec

    def vectorized_semantic_topk(
        self,
        query_vec: np.ndarray,
        *,
        top_k: int = 15,
        min_sim: float = 0.08,
        block_rows: int = 4096,
    ) -> list[tuple[str, float, np.ndarray]]:
        """Block-vectorized cosine similarity directly over SSD mmap without loading full slab into RAM."""
        q = np.asarray(query_vec, dtype=np.float32).reshape(-1)
        q_norm = float(np.linalg.norm(q))
        if q_norm < 1e-12:
            return []
        q = q / q_norm

        # Fetch active (slab_row -> record_id) map from SQLite
        with self._db_lock:
            rows = self._conn.execute(
                "SELECT slab_row, record_id FROM memory_records WHERE status = 'active' AND slab_row >= 0"
            ).fetchall()
        if not rows:
            return []

        active_map = {int(r["slab_row"]): str(r["record_id"]) for r in rows}
        row_indices = np.fromiter(active_map.keys(), dtype=np.int64)
        row_indices.sort()

        candidates: list[tuple[float, int, str]] = []
        with self._slab_lock:
            if self._mmap is None:
                return []
            total = len(row_indices)
            for start in range(0, total, block_rows):
                idx_block = row_indices[start : start + block_rows]
                mat = self._decode_slab_rows(self._mmap[idx_block])
                sims = mat @ q
                self.telemetry.bytes_read_from_disk += int(len(idx_block) * self._row_bytes)
                self.telemetry.l3_reads += 1
                mask = sims >= min_sim
                if not np.any(mask):
                    continue
                valid_pos = np.where(mask)[0]
                for p in valid_pos:
                    r_id = int(idx_block[p])
                    candidates.append((float(sims[p]), r_id, active_map[r_id]))

        candidates.sort(key=lambda x: x[0], reverse=True)
        out: list[tuple[str, float, np.ndarray]] = []
        for sim, r_id, rec_id in candidates[:top_k]:
            vec = self.get_vector(r_id, record_telemetry=False)
            if vec is not None:
                out.append((rec_id, sim, vec))
        return out

    def prefetch_rows_async(self, row_ids: Iterable[int], *, pin_to_l1: bool = False) -> None:
        if self._closed:
            return
        unique_rows = []
        with self._cache_lock:
            for rid in row_ids:
                if rid < 0:
                    continue
                if rid in self._l1_cache or (not pin_to_l1 and rid in self._l2_cache):
                    continue
                unique_rows.append(int(rid))
        if not unique_rows:
            return
        self.telemetry.prefetch_submitted += len(unique_rows)
        self._executor.submit(self._prefetch_worker, unique_rows, pin_to_l1)

    def _prefetch_worker(self, row_ids: list[int], pin_to_l1: bool) -> None:
        for rid in row_ids:
            if self._closed:
                return
            with self._slab_lock:
                if self._mmap is None or rid >= self._slab_rows:
                    continue
                vec = self._decode_slab_rows(np.array(self._mmap[rid], copy=True))
            self.telemetry.bytes_read_from_disk += self._row_bytes
            self.telemetry.prefetch_loaded += 1
            if pin_to_l1:
                self._put_l1(rid, vec)
            else:
                self._put_l2(rid, vec)

    def insert_record(self, rec: MemoryRecord, vector: np.ndarray) -> MemoryRecord:
        self.insert_batch([(rec, vector)])
        return rec

    def insert_batch(
        self,
        items: list[tuple[MemoryRecord, np.ndarray]],
        relations: Optional[list[Relation]] = None,
    ) -> list[MemoryRecord]:
        if not items:
            return []
        vecs = np.stack([np.asarray(v, dtype=np.float32).reshape(-1) for _, v in items], axis=0)
        start_row = self.append_vectors_batch(vecs)

        rec_rows = []
        fts_rows = []
        for idx, (rec, vec) in enumerate(items):
            rec.slab_row = start_row + idx
            self._put_l2(rec.slab_row, vec.copy())
            subj = canonicalize_text(rec.subject)
            pred = canonicalize_text(rec.predicate)
            rec_rows.append((
                rec.record_id, rec.digest, rec.kind, subj, pred, rec.object_value,
                rec.content, rec.normalized_text, rec.provenance.to_json(),
                json.dumps(rec.metadata, ensure_ascii=False),
                rec.valid_from, rec.valid_to, rec.created_at, rec.updated_at,
                rec.version, rec.supersedes_id, float(rec.confidence), rec.status, rec.slab_row,
            ))
            if rec.status == "active":
                fts_rows.append((
                    rec.record_id, rec.normalized_text, subj, pred, canonicalize_text(rec.object_value)
                ))

        with self._db_lock:
            self._conn.execute("BEGIN")
            try:
                self._conn.executemany(
                    """
                    INSERT INTO memory_records (
                        record_id, digest, kind, subject, predicate, object_value,
                        content, normalized_text, provenance_json, metadata_json,
                        valid_from, valid_to, created_at, updated_at, version,
                        supersedes_id, confidence, status, slab_row
                    ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    rec_rows,
                )
                if fts_rows:
                    self._conn.executemany(
                        "INSERT INTO fts_records(record_id, normalized_text, subject, predicate, object_value) VALUES (?, ?, ?, ?, ?)",
                        fts_rows,
                    )
                if relations:
                    self._conn.executemany(
                        "INSERT INTO relations(src_entity, relation_type, dst_entity, record_id, weight, valid_from, valid_to) VALUES (?, ?, ?, ?, ?, ?, ?)",
                        [
                            (
                                canonicalize_text(r.src_entity),
                                canonicalize_text(r.relation_type),
                                canonicalize_text(r.dst_entity),
                                r.record_id,
                                float(r.weight),
                                r.valid_from,
                                r.valid_to,
                            )
                            for r in relations
                        ],
                    )
                self._conn.commit()
            except Exception:
                self._conn.rollback()
                raise

        self._refresh_manifest_counts()
        return [rec for rec, _ in items]

    def insert_relation(self, rel: Relation) -> None:
        with self._db_lock:
            self._conn.execute(
                "INSERT INTO relations(src_entity, relation_type, dst_entity, record_id, weight, valid_from, valid_to) VALUES (?, ?, ?, ?, ?, ?, ?)",
                (
                    canonicalize_text(rel.src_entity),
                    canonicalize_text(rel.relation_type),
                    canonicalize_text(rel.dst_entity),
                    rel.record_id,
                    float(rel.weight),
                    rel.valid_from,
                    rel.valid_to,
                ),
            )
            self._conn.commit()

    def log_revision(
        self,
        record_id: str,
        action: str,
        reason: str,
        previous_record_id: Optional[str] = None,
    ) -> None:
        with self._db_lock:
            self._conn.execute(
                "INSERT INTO revisions(record_id, action, reason, previous_record_id, timestamp) VALUES (?, ?, ?, ?, ?)",
                (record_id, action, reason, previous_record_id, utc_now_iso()),
            )
            self._conn.commit()

    def update_record_status(
        self,
        record_id: str,
        status: str,
        *,
        valid_to: Optional[str] = None,
        confidence: Optional[float] = None,
    ) -> None:
        now = utc_now_iso()
        with self._db_lock:
            self._conn.execute("BEGIN")
            try:
                if confidence is not None:
                    self._conn.execute(
                        "UPDATE memory_records SET status = ?, valid_to = COALESCE(?, valid_to), confidence = ?, updated_at = ? WHERE record_id = ?",
                        (status, valid_to, float(confidence), now, record_id),
                    )
                else:
                    self._conn.execute(
                        "UPDATE memory_records SET status = ?, valid_to = COALESCE(?, valid_to), updated_at = ? WHERE record_id = ?",
                        (status, valid_to, now, record_id),
                    )
                if status != "active":
                    self._conn.execute("DELETE FROM fts_records WHERE record_id = ?", (record_id,))
                self._conn.commit()
            except Exception:
                self._conn.rollback()
                raise
        self._refresh_manifest_counts()

    def _row_to_record(self, row: sqlite3.Row) -> MemoryRecord:
        return MemoryRecord(
            record_id=row["record_id"],
            kind=row["kind"],
            subject=row["subject"],
            predicate=row["predicate"],
            object_value=row["object_value"],
            content=row["content"],
            provenance=Provenance.from_json(row["provenance_json"]),
            metadata=json.loads(row["metadata_json"]),
            valid_from=row["valid_from"],
            valid_to=row["valid_to"],
            created_at=row["created_at"],
            updated_at=row["updated_at"],
            version=row["version"],
            supersedes_id=row["supersedes_id"],
            confidence=row["confidence"],
            status=row["status"],
            slab_row=row["slab_row"],
        )

    def get_record(self, record_id: str) -> Optional[MemoryRecord]:
        with self._db_lock:
            row = self._conn.execute(
                "SELECT * FROM memory_records WHERE record_id = ?", (record_id,)
            ).fetchone()
        return self._row_to_record(row) if row else None

    def find_active_by_digest(self, digest: str) -> Optional[MemoryRecord]:
        with self._db_lock:
            row = self._conn.execute(
                "SELECT * FROM memory_records WHERE digest = ? AND status = 'active' LIMIT 1",
                (digest,),
            ).fetchone()
        return self._row_to_record(row) if row else None

    def find_active_by_subject_predicate(self, subject: str, predicate: str) -> list[MemoryRecord]:
        subj, pred = canonicalize_text(subject), canonicalize_text(predicate)
        if not subj or not pred:
            return []
        with self._db_lock:
            rows = self._conn.execute(
                "SELECT * FROM memory_records WHERE subject = ? AND predicate = ? AND status = 'active'",
                (subj, pred),
            ).fetchall()
        return [self._row_to_record(r) for r in rows]

    def fts_search(self, fts_query: str, limit: int = 20) -> list[tuple[str, float]]:
        if not fts_query.strip():
            return []
        with self._db_lock:
            try:
                rows = self._conn.execute(
                    "SELECT record_id, bm25(fts_records) AS score FROM fts_records WHERE fts_records MATCH ? ORDER BY score ASC LIMIT ?",
                    (fts_query, int(limit)),
                ).fetchall()
            except sqlite3.OperationalError:
                return []
        return [(r["record_id"], float(-r["score"])) for r in rows]

    def get_neighbor_record_ids(self, entities: Iterable[str], limit: int = 20) -> list[tuple[str, float]]:
        ents = [canonicalize_text(e) for e in entities if canonicalize_text(e)]
        if not ents:
            return []
        placeholders = ",".join("?" for _ in ents)
        with self._db_lock:
            rows = self._conn.execute(
                f"""
                SELECT r.record_id, MAX(r.weight) AS w
                FROM relations r
                JOIN memory_records u ON u.record_id = r.record_id
                WHERE u.status = 'active'
                  AND (r.src_entity IN ({placeholders}) OR r.dst_entity IN ({placeholders}))
                GROUP BY r.record_id
                ORDER BY w DESC
                LIMIT ?
                """,
                (*ents, *ents, int(limit)),
            ).fetchall()
        return [(r["record_id"], float(r["w"])) for r in rows]

    def get_revisions(self, record_id: Optional[str] = None) -> list[dict]:
        with self._db_lock:
            if record_id is None:
                rows = self._conn.execute("SELECT * FROM revisions ORDER BY rev_id ASC").fetchall()
            else:
                rows = self._conn.execute(
                    "SELECT * FROM revisions WHERE record_id = ? OR previous_record_id = ? ORDER BY rev_id ASC",
                    (record_id, record_id),
                ).fetchall()
        return [dict(r) for r in rows]

    def compute_slab_sha256(self) -> str:
        h = hashlib.sha256()
        with self._slab_lock, open(self.semantic_slab_path, "rb") as fh:
            for chunk in iter(lambda: fh.read(1024 * 1024), b""):
                h.update(chunk)
        return h.hexdigest()

    def verify_integrity(self) -> dict[str, object]:
        with self._db_lock, self._slab_lock:
            size = self.semantic_slab_path.stat().st_size
            aligned = (size % self._row_bytes == 0)
            actual_rows = size // self._row_bytes if aligned else -1
            max_ref = self._conn.execute(
                "SELECT COALESCE(MAX(slab_row), -1) FROM memory_records WHERE status = 'active'"
            ).fetchone()[0]
            active_count = self._conn.execute(
                "SELECT COUNT(*) FROM memory_records WHERE status = 'active'"
            ).fetchone()[0]
            sha_ok = True
            if self.manifest.slab_sha256:
                sha_ok = (self.compute_slab_sha256() == self.manifest.slab_sha256)
        ok = aligned and (max_ref < actual_rows) and sha_ok
        return {
            "ok": ok,
            "aligned": aligned,
            "slab_rows": actual_rows,
            "active_records": int(active_count),
            "sha256_match": sha_ok,
        }

    def compact(self) -> dict[str, int]:
        with self._db_lock, self._slab_lock, self._cache_lock:
            active_rows = self._conn.execute(
                "SELECT record_id, slab_row FROM memory_records WHERE status = 'active' ORDER BY slab_row ASC"
            ).fetchall()
            old_total = self._slab_rows
            tmp_path = self.semantic_slab_path.with_suffix(".bin.tmp")
            new_mapping: list[tuple[int, str]] = []

            with open(tmp_path, "wb") as out_fh:
                for new_row, r in enumerate(active_rows):
                    old_row = int(r["slab_row"])
                    if self._mmap is not None and 0 <= old_row < self._slab_rows:
                        raw = np.array(self._mmap[old_row], dtype=self._dtype, copy=True).tobytes(order="C")
                    else:
                        raw = np.zeros(self.embed_dim, dtype=self._dtype).tobytes(order="C")
                    out_fh.write(raw)
                    new_mapping.append((new_row, r["record_id"]))

            self._mmap = None
            tmp_path.replace(self.semantic_slab_path)

            self._conn.execute("BEGIN")
            self._conn.execute("UPDATE memory_records SET slab_row = -1 WHERE status != 'active'")
            self._conn.executemany("UPDATE memory_records SET slab_row = ? WHERE record_id = ?", new_mapping)
            self._conn.commit()

            self._l1_cache.clear()
            self._l2_cache.clear()
            self._access_counts.clear()
            self._reopen_slab()

        self._refresh_manifest_counts(update_sha=True)
        return {
            "old_slab_rows": old_total,
            "new_slab_rows": len(new_mapping),
            "reclaimed_rows": max(0, old_total - len(new_mapping)),
        }

    def save(self) -> None:
        with self._db_lock:
            self._conn.commit()
        self._refresh_manifest_counts(update_sha=True)

    def _refresh_manifest_counts(self, *, update_sha: bool = False) -> None:
        with self._db_lock:
            active = self._conn.execute("SELECT COUNT(*) FROM memory_records WHERE status = 'active'").fetchone()[0]
            total = self._conn.execute("SELECT COUNT(*) FROM memory_records").fetchone()[0]
        self.manifest.active_records = int(active)
        self.manifest.total_records = int(total)
        if update_sha:
            self.manifest.slab_sha256 = self.compute_slab_sha256()
        self._save_manifest()

    def disk_usage_bytes(self) -> int:
        return sum(p.stat().st_size for p in self.path.rglob("*") if p.is_file())

    def close(self) -> None:
        if self._closed:
            return
        self._closed = True
        self._executor.shutdown(wait=True, cancel_futures=True)
        with self._db_lock:
            self._conn.close()
        with self._slab_lock:
            self._mmap = None
