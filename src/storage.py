from __future__ import annotations

from pathlib import Path
from typing import Iterable, Optional

from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
import threading

import lmdb
import numpy as np
import torch


class SSDEngramStore:
    def __init__(
        self,
        vector_path: str | Path,
        lmdb_path: str | Path,
        hidden_size: int,
        dtype: str = "float16",
        window_size: int = 12,
        map_size: int = 64 * 1024 * 1024,
        mode: str = "rw",
        key_vector_path: str | Path | None = None,
    ) -> None:
        self.vector_path = Path(vector_path)
        self.lmdb_path = Path(lmdb_path)
        self.hidden_size = hidden_size
        self.window_size = window_size
        self.dtype = np.dtype(dtype)
        self.key_vector_path = Path(key_vector_path) if key_vector_path is not None else None

        if mode not in {"r", "rw"}:
            raise ValueError("mode must be 'r' or 'rw'")

        self.vector_path.parent.mkdir(parents=True, exist_ok=True)
        self.lmdb_path.mkdir(parents=True, exist_ok=True)

        self._env = lmdb.open(str(self.lmdb_path), map_size=map_size, subdir=True, readonly=(mode == "r"), lock=(mode == "rw"))

        if self.key_vector_path is not None:
            self.key_vector_path.parent.mkdir(parents=True, exist_ok=True)

            if mode == "rw" and not self.key_vector_path.exists():
                with open(self.key_vector_path, "wb") as f:
                    f.truncate(0)

            if self.key_vector_path.exists():
                key_rows = self.key_vector_path.stat().st_size // (self.hidden_size * self.dtype.itemsize)
                if key_rows:
                    self._keys = np.memmap(
                        str(self.key_vector_path),
                        mode="r" if mode == "r" else "r+",
                        dtype=self.dtype,
                        shape=(key_rows, self.hidden_size),
                    )
                else:
                    self._keys = np.memmap(
                        str(self.key_vector_path),
                        mode="r+",
                        dtype=self.dtype,
                        shape=(0, self.hidden_size),
                    )

        if mode == "rw" and not self.vector_path.exists():
            with open(self.vector_path, "wb") as f:
                f.truncate(0)
            self._vectors = np.memmap(
                str(self.vector_path),
                mode="r+",
                dtype=self.dtype,
                shape=(0, self.hidden_size),
            )
            self._count = 0
        else:
            if not self.vector_path.exists():
                raise FileNotFoundError(str(self.vector_path))
            self._vectors = np.memmap(
                str(self.vector_path),
                mode="r" if mode == "r" else "r+",
                dtype=self.dtype,
                shape=(self._infer_row_count(), self.hidden_size),
            )
            self._count = self._vectors.shape[0]

    def _infer_row_count(self) -> int:
        if not self.vector_path.exists():
            return 0
        byte_count = self.vector_path.stat().st_size
        return byte_count // (self.hidden_size * self.dtype.itemsize)

    def close(self) -> None:
        if hasattr(self, "_env"):
            self._env.close()

    def __enter__(self) -> "SSDEngramStore":
        return self

    def __exit__(self, exc_type, exc, tb) -> None:
        self.close()

    @staticmethod
    def key_for_token_ids(token_ids: Iterable[int]) -> bytes:
        ids = list(token_ids)
        return (" ".join(str(int(i)) for i in ids)).encode("utf-8")

    def put(self, token_ids: Iterable[int], vector: torch.Tensor | np.ndarray) -> int:
        if isinstance(vector, torch.Tensor):
            vec = vector.detach().to(device="cpu", dtype=torch.float32).numpy()
        else:
            vec = np.asarray(vector, dtype=np.float32)

        vec = vec.reshape(-1)
        if vec.shape[0] != self.hidden_size:
            raise ValueError(f"vector has size {vec.shape[0]}, expected {self.hidden_size}")

        vec16 = vec.astype(self.dtype)
        row_id = self._count

        if row_id == 0:
            self._vectors = np.memmap(
                str(self.vector_path),
                mode="w+",
                dtype=self.dtype,
                shape=(1, self.hidden_size),
            )
        elif row_id >= self._vectors.shape[0]:
            old_count = self._vectors.shape[0]
            new_count = row_id + 1
            with open(self.vector_path, "ab") as f:
                f.write(np.zeros(
                    (new_count - old_count, self.hidden_size),
                    dtype=self.dtype,
                ).tobytes())
            self._vectors = np.memmap(
                str(self.vector_path),
                mode="r+",
                dtype=self.dtype,
                shape=(new_count, self.hidden_size),
            )

        self._vectors[row_id, :] = vec16
        self._vectors.flush()
        self._count = row_id + 1

        key = self.key_for_token_ids(token_ids[-self.window_size :])
        with self._env.begin(write=True) as txn:
            txn.put(key, np.asarray(row_id, dtype="<i8").tobytes(), overwrite=True)
        return row_id

    def put_gated(
        self,
        token_ids: Iterable[int],
        m_vector: torch.Tensor | np.ndarray,
        k_vector: torch.Tensor | np.ndarray,
    ) -> int:
        if self.key_vector_path is None:
            raise ValueError("key_vector_path was not configured")

        row_id = self.put(token_ids, m_vector)
        if isinstance(k_vector, torch.Tensor):
            key_vec = k_vector.detach().to(device="cpu", dtype=torch.float32).numpy()
        else:
            key_vec = np.asarray(k_vector, dtype=np.float32)

        key_vec = key_vec.reshape(-1)
        if key_vec.shape[0] != self.hidden_size:
            raise ValueError(f"key vector has size {key_vec.shape[0]}, expected {self.hidden_size}")

        key_vec = key_vec.astype(self.dtype)
        if row_id == 0:
            self._keys = np.memmap(
                str(self.key_vector_path),
                mode="w+",
                dtype=self.dtype,
                shape=(1, self.hidden_size),
            )
        elif row_id >= self._keys.shape[0]:
            old_count = self._keys.shape[0]
            new_count = row_id + 1
            with open(self.key_vector_path, "ab") as f:
                f.write(np.zeros(
                    (new_count - old_count, self.hidden_size),
                    dtype=self.dtype,
                ).tobytes())
            self._keys = np.memmap(
                str(self.key_vector_path),
                mode="r+",
                dtype=self.dtype,
                shape=(new_count, self.hidden_size),
            )

        self._keys[row_id, :] = key_vec
        self._keys.flush()
        return row_id

    def get_gated(self, token_ids: Iterable[int]):
        m_t = self.get(token_ids)
        if m_t is None or self.key_vector_path is None:
            return None

        key = self.key_for_token_ids(token_ids[-self.window_size :])
        with self._env.begin(write=False) as txn:
            value = txn.get(key)
        if value is None:
            return None

        row_id = int(np.frombuffer(value, dtype="<i8", count=1)[0])
        if row_id < 0 or row_id >= self._count:
            return None

        k_t = np.array(self._keys[row_id, :], dtype=np.float32, copy=True)
        return m_t, torch.from_numpy(k_t)

    def get(self, token_ids: Iterable[int]) -> Optional[torch.Tensor]:
        key = self.key_for_token_ids(token_ids[-self.window_size :])
        with self._env.begin(write=False) as txn:
            value = txn.get(key)
        if value is None:
            return None

        row_id = int(np.frombuffer(value, dtype="<i8", count=1)[0])
        if row_id < 0 or row_id >= self._count:
            return None

        vec = np.array(self._vectors[row_id, :], dtype=np.float32, copy=True)
        return torch.from_numpy(vec)


class AsyncTieredEngramStore(SSDEngramStore):
    def __init__(
        self,
        vector_path: str | Path,
        key_vector_path: str | Path,
        lmdb_path: str | Path,
        hidden_size: int,
        dtype: str = "float16",
        window_size: int = 12,
        map_size: int = 128 * 1024 * 1024,
        mode: str = "r",
        max_ram_items: int = 256,
        max_workers: int = 2,
    ) -> None:
        super().__init__(
            vector_path=vector_path,
            key_vector_path=key_vector_path,
            lmdb_path=lmdb_path,
            hidden_size=hidden_size,
            dtype=dtype,
            window_size=window_size,
            map_size=map_size,
            mode=mode,
        )
        self.max_ram_items = max_ram_items
        self._ram_cache = OrderedDict()
        self._cache_lock = threading.Lock()
        self._executor = ThreadPoolExecutor(
            max_workers=max_workers,
            thread_name_prefix="engram-prefetch",
        )
        self.cache_hits = 0
        self.cache_misses = 0
        self.prefetch_submitted = 0

    @property
    def cache_hit_rate(self) -> float:
        total = self.cache_hits + self.cache_misses
        return 100.0 * self.cache_hits / total if total else 0.0

    def _cache_key(self, token_ids: Iterable[int]) -> bytes:
        return self.key_for_token_ids(token_ids[-self.window_size :])

    def get_gated(self, token_ids: Iterable[int]):
        key = self._cache_key(token_ids)

        with self._cache_lock:
            cached = self._ram_cache.get(key)
            if cached is not None:
                self._ram_cache.move_to_end(key)
                self.cache_hits += 1
                return cached
            self.cache_misses += 1

        result = super().get_gated(token_ids)
        if result is not None:
            with self._cache_lock:
                self._ram_cache[key] = result
                self._ram_cache.move_to_end(key)
                while len(self._ram_cache) > self.max_ram_items:
                    self._ram_cache.popitem(last=False)
        return result

    def prefetch_async(self, token_id_sequences: list[list[int]]) -> None:
        for ids in token_id_sequences:
            if not ids:
                continue
            key = self._cache_key(ids)
            with self._cache_lock:
                if key in self._ram_cache:
                    continue
            self.prefetch_submitted += 1
            self._executor.submit(self._prefetch_one, list(ids), key)

    def _prefetch_one(self, ids: list[int], key: bytes) -> None:
        del key
        result = super(AsyncTieredEngramStore, self).get_gated(ids)
        if result is None:
            return

        cache_key = self._cache_key(ids)
        with self._cache_lock:
            self._ram_cache[cache_key] = result
            self._ram_cache.move_to_end(cache_key)
            while len(self._ram_cache) > self.max_ram_items:
                self._ram_cache.popitem(last=False)

    def close(self) -> None:
        self._executor.shutdown(wait=True, cancel_futures=True)
        super().close()
