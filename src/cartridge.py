from __future__ import annotations

import json
import sqlite3
import threading
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
from typing import Iterable, Optional

import numpy as np
import torch


class PortableEngramCartridge:
    """Portable .engram cartridge using SQLite and raw float16 memmaps."""

    def __init__(
        self,
        cartridge_path: str | Path,
        model_id: str = "Qwen/Qwen2.5-0.5B",
        hidden_size: int = 896,
        window_size: int = 12,
        mode: str = "rw",
        max_ram_items: int = 256,
        max_workers: int = 2,
    ) -> None:
        self.path = Path(cartridge_path)
        self.model_id = model_id
        self.hidden_size = hidden_size
        self.window_size = window_size
        self.mode = mode
        self.max_ram_items = max_ram_items

        self.path.mkdir(parents=True, exist_ok=True)
        self.manifest_path = self.path / "manifest.json"
        self.index_path = self.path / "index.sqlite"
        self.vector_path = self.path / "vectors.bin"
        self.key_path = self.path / "keys.bin"

        self.cache_hits = 0
        self.cache_misses = 0
        self.prefetch_submitted = 0
        self._cache = OrderedDict()
        self._cache_lock = threading.Lock()
        self._db_lock = threading.RLock()
        self._executor = ThreadPoolExecutor(max_workers=max_workers, thread_name_prefix="portable-prefetch")

        self._sqlite = sqlite3.connect(str(self.index_path), check_same_thread=False, timeout=30)
        self._sqlite.execute(
            "CREATE TABLE IF NOT EXISTS engram_index "
            "(prefix BLOB PRIMARY KEY, row_id INTEGER)"
        )
        self._sqlite.commit()

        self._vectors: Optional[np.memmap] = None
        self._keys: Optional[np.memmap] = None
        self.num_vectors = 0

        if mode == "rw":
            if not self.vector_path.exists():
                self.vector_path.write_bytes(b"")
            if not self.key_path.exists():
                self.key_path.write_bytes(b"")
        elif not (self.vector_path.exists() and self.key_path.exists() and self.manifest_path.exists()):
            raise FileNotFoundError("Incomplete portable .engram cartridge")

        self._open_memmaps()

    def _open_memmaps(self) -> None:
        vector_bytes = self.vector_path.stat().st_size
        key_bytes = self.key_path.stat().st_size
        row_size = self.hidden_size * np.dtype("float16").itemsize

        if vector_bytes % row_size:
            raise ValueError("vectors.bin size is not aligned to hidden_size float16 rows")
        if key_bytes % row_size:
            raise ValueError("keys.bin size is not aligned to hidden_size float16 rows")

        num_vectors = vector_bytes // row_size
        key_vectors = key_bytes // row_size
        if num_vectors != key_vectors:
            raise ValueError("vectors.bin and keys.bin contain different row counts")

        mmap_mode = "r" if self.mode == "r" else "r+"
        if num_vectors:
            self._vectors = np.memmap(str(self.vector_path), mode=mmap_mode, dtype="float16", shape=(num_vectors, self.hidden_size))
            self._keys = np.memmap(str(self.key_path), mode=mmap_mode, dtype="float16", shape=(key_vectors, self.hidden_size))
        else:
            self._vectors = None
            self._keys = None

        self.num_vectors = num_vectors

    @staticmethod
    def prefix_bytes(token_ids: Iterable[int], window_size: int) -> bytes:
        ids = list(token_ids)[-window_size:]
        return (" ".join(str(int(i)) for i in ids)).encode("utf-8")

    def put_gated(self, token_ids: Iterable[int], m_t: torch.Tensor | np.ndarray, k_t: torch.Tensor | np.ndarray) -> int:
        if self.mode == "r":
            raise PermissionError("Cartridge is open in read mode")

        if isinstance(m_t, torch.Tensor):
            m_t = m_t.detach().cpu().float().numpy()
        if isinstance(k_t, torch.Tensor):
            k_t = k_t.detach().cpu().float().numpy()

        m_t = np.asarray(m_t, dtype="float32").reshape(-1)
        k_t = np.asarray(k_t, dtype="float32").reshape(-1)
        if m_t.shape[0] != self.hidden_size or k_t.shape[0] != self.hidden_size:
            raise ValueError("m_t and k_t must match hidden_size")

        row_id = self.num_vectors
        m_bytes = m_t.astype("float16", copy=False).tobytes(order="C")
        k_bytes = k_t.astype("float16", copy=False).tobytes(order="C")
        expected_bytes = self.hidden_size * np.dtype("float16").itemsize
        if len(m_bytes) != expected_bytes or len(k_bytes) != expected_bytes:
            raise ValueError(
                f"Unexpected row byte size: m={len(m_bytes)}, k={len(k_bytes)}, expected={expected_bytes}"
            )

        with open(self.vector_path, "ab") as f:
            f.write(m_bytes)
        with open(self.key_path, "ab") as f:
            f.write(k_bytes)

        prefix = self.prefix_bytes(token_ids, self.window_size)
        with self._db_lock, self._sqlite:
            self._sqlite.execute(
                "INSERT OR REPLACE INTO engram_index(prefix, row_id) VALUES (?, ?)",
                (sqlite3.Binary(prefix), row_id),
            )

        self.num_vectors = row_id + 1
        # Keep writes append-only; memmaps are reopened only when the cartridge is reopened.
        return row_id

    def put_gated_multi(
        self,
        prefixes: list[list[int]],
        m_t: torch.Tensor | np.ndarray,
        k_t: torch.Tensor | np.ndarray,
    ) -> int:
        if not prefixes:
            raise ValueError("At least one prefix is required")

        row_id = self._put_one_gated_row(m_t, k_t)
        with self._db_lock, self._sqlite:
            for prefix_ids in prefixes:
                prefix = self.prefix_bytes(prefix_ids, self.window_size)
                self._sqlite.execute(
                    "INSERT OR REPLACE INTO engram_index(prefix, row_id) VALUES (?, ?)",
                    (sqlite3.Binary(prefix), row_id),
                )
        return row_id

    def _put_one_gated_row(
        self,
        m_t: torch.Tensor | np.ndarray,
        k_t: torch.Tensor | np.ndarray,
    ) -> int:
        if self.mode == "r":
            raise PermissionError("Cartridge is open in read mode")

        if isinstance(m_t, torch.Tensor):
            m_t = m_t.detach().cpu().float().numpy()
        if isinstance(k_t, torch.Tensor):
            k_t = k_t.detach().cpu().float().numpy()

        m_t = np.asarray(m_t, dtype="float32").reshape(-1)
        k_t = np.asarray(k_t, dtype="float32").reshape(-1)
        if m_t.shape[0] != self.hidden_size or k_t.shape[0] != self.hidden_size:
            raise ValueError("m_t and k_t must match hidden_size")

        row_id = self.num_vectors
        m_bytes = m_t.astype("float16", copy=False).tobytes(order="C")
        k_bytes = k_t.astype("float16", copy=False).tobytes(order="C")
        expected_bytes = self.hidden_size * np.dtype("float16").itemsize
        if len(m_bytes) != expected_bytes or len(k_bytes) != expected_bytes:
            raise ValueError("Unexpected float16 row byte size")

        with open(self.vector_path, "ab") as f:
            f.write(m_bytes)
        with open(self.key_path, "ab") as f:
            f.write(k_bytes)

        self.num_vectors = row_id + 1
        return row_id

    def get_gated(self, token_ids: Iterable[int]):
        ids = list(token_ids)

        for n in (4, 3):
            prefix = self.prefix_bytes(ids[-n:] if len(ids) >= n else ids, self.window_size)
            pair = self._get_gated_prefix(prefix)
            if pair is not None:
                return pair
        return None

    def _get_gated_prefix(self, prefix: bytes):
        with self._cache_lock:
            cached = self._cache.get(prefix)
            if cached is not None:
                self._cache.move_to_end(prefix)
                self.cache_hits += 1
                return cached
            self.cache_misses += 1

        with self._db_lock:
            cursor = self._sqlite.execute(
                "SELECT row_id FROM engram_index WHERE prefix = ?",
                (sqlite3.Binary(prefix),),
            )
            result = cursor.fetchone()
        if result is None:
            return None

        row_id = int(result[0])
        if self._vectors is None or self._keys is None:
            self._open_memmaps()
        if row_id >= self.num_vectors:
            return None

        m_t = torch.from_numpy(np.array(self._vectors[row_id], dtype="float32", copy=True))
        k_t = torch.from_numpy(np.array(self._keys[row_id], dtype="float32", copy=True))
        pair = (m_t, k_t)

        with self._cache_lock:
            self._cache[prefix] = pair
            self._cache.move_to_end(prefix)
            while len(self._cache) > self.max_ram_items:
                self._cache.popitem(last=False)
        return pair

    def prefetch_async(self, token_id_sequences: list[list[int]]) -> None:
        for ids in token_id_sequences:
            if not ids:
                continue
            prefix = self.prefix_bytes(ids, self.window_size)
            with self._cache_lock:
                if prefix in self._cache:
                    continue
            self.prefetch_submitted += 1
            self._executor.submit(self._prefetch_one, list(ids))

    def _prefetch_one(self, ids: list[int]) -> None:
        self.get_gated(ids)

    def flush_memmaps(self) -> None:
        self._open_memmaps()

    @property
    def cache_hit_rate(self) -> float:
        total = self.cache_hits + self.cache_misses
        return 100.0 * self.cache_hits / total if total else 0.0

    def write_manifest(self, source_files: list[str], num_vectors: Optional[int] = None) -> dict:
        manifest = {
            "model_id": self.model_id,
            "hidden_size": self.hidden_size,
            "dtype": "float16",
            "window_size": self.window_size,
            "num_vectors": self.num_vectors if num_vectors is None else num_vectors,
            "source_files": source_files,
            "created_at": datetime.now(timezone.utc).isoformat(),
        }
        self.manifest_path.write_text(json.dumps(manifest, indent=2, ensure_ascii=False), encoding="utf-8")
        return manifest

    def read_manifest(self) -> dict:
        return json.loads(self.manifest_path.read_text(encoding="utf-8"))

    def close(self) -> None:
        self._executor.shutdown(wait=True, cancel_futures=True)
        self._sqlite.close()
