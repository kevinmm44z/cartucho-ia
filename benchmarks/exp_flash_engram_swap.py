"""Experimento Flash-Engram Swap (SSD <-> RAM) con prefetch determinista de capa 0.

Compara sobre almacenamiento real (SSD local) usando tablas cuantizadas int8:
  1. Tabla completa en RAM (baseline sin límite de memoria)
  2. Swap síncrono SSD mmap + caché LRU acotada (8, 16, 32 MB)
  3. Swap + prefetch determinista asíncrono (simula disparo en capa 0 -> uso en capa 6)

Mide:
  - Hit-rate de caché RAM (%)
  - Bytes leídos desde disco (MB)
  - Latencia de lookup p50 / p95 (µs)
  - RAM extra usada por la caché (MB) vs tabla completa en disco
"""

from __future__ import annotations

import json
import os
import tempfile
import threading
import time
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np


class FlashEngramTable:
    def __init__(self, path: Path, num_rows: int, dim: int, cache_budget_mb: float, prefetch_workers: int = 2) -> None:
        self.path = path
        self.num_rows = num_rows
        self.dim = dim
        self.row_bytes = dim  # int8 = 1 byte/elem
        self.max_items = max(16, int((cache_budget_mb * 1024 * 1024) / self.row_bytes))
        self._mmap = np.memmap(str(path), mode="r", dtype=np.int8, shape=(num_rows, dim))
        self._cache: OrderedDict[int, np.ndarray] = OrderedDict()
        self._lock = threading.Lock()
        self._pool = ThreadPoolExecutor(max_workers=prefetch_workers)
        self.hits = 0
        self.misses = 0
        self.evictions = 0
        self.bytes_from_disk = 0

    def reset_stats(self) -> None:
        self.hits = 0
        self.misses = 0
        self.evictions = 0
        self.bytes_from_disk = 0

    def _load_row(self, row_id: int) -> np.ndarray:
        vec = np.array(self._mmap[row_id], dtype=np.int8, copy=True)
        self.bytes_from_disk += self.row_bytes
        return vec

    def _put_cache(self, row_id: int, vec: np.ndarray) -> None:
        with self._lock:
            self._cache[row_id] = vec
            self._cache.move_to_end(row_id)
            while len(self._cache) > self.max_items:
                self._cache.popitem(last=False)
                self.evictions += 1

    def prefetch_async(self, row_id: int) -> None:
        with self._lock:
            if row_id in self._cache:
                return
        def _job() -> None:
            vec = self._load_row(row_id)
            self._put_cache(row_id, vec)
        self._pool.submit(_job)

    def get(self, row_id: int) -> np.ndarray:
        with self._lock:
            cached = self._cache.get(row_id)
            if cached is not None:
                self._cache.move_to_end(row_id)
                self.hits += 1
                return cached
            self.misses += 1
        vec = self._load_row(row_id)
        self._put_cache(row_id, vec)
        return vec

    def close(self) -> None:
        self._pool.shutdown(wait=True, cancel_futures=True)
        self._mmap = None


def generate_zipf_workload(num_rows: int, n_queries: int, alpha: float = 1.15, seed: int = 42) -> np.ndarray:
    """Realistic Zipfian N-gram access pattern (small hot core + long cold tail)."""
    rng = np.random.default_rng(seed)
    ranks = np.arange(1, min(num_rows, 65536) + 1, dtype=np.float64)
    probs = 1.0 / np.power(ranks, alpha)
    probs /= probs.sum()
    return rng.choice(ranks.astype(np.int64) - 1, size=n_queries, p=probs)


def run_mode(path: Path, num_rows: int, dim: int, queries: np.ndarray, cache_mb: float, use_prefetch: bool) -> dict:
    tbl = FlashEngramTable(path, num_rows, dim, cache_budget_mb=cache_mb)
    latencies_us: list[float] = []
    # Warm-up 100 queries
    for q in queries[:100]:
        tbl.get(int(q))
    tbl.reset_stats()

    for q in queries[100:]:
        rid = int(q)
        if use_prefetch:
            # Deterministic layer-0 prefetch overlapped with simulated layers 0..5 (~0.25 ms on mobile CPU)
            tbl.prefetch_async(rid)
            t_wait = time.perf_counter()
            while (time.perf_counter() - t_wait) < 0.00025:
                pass
        t0 = time.perf_counter()
        _ = tbl.get(rid)
        latencies_us.append((time.perf_counter() - t0) * 1e6)

    latencies_us.sort()
    total = tbl.hits + tbl.misses
    hit_rate = (100.0 * tbl.hits / total) if total else 0.0
    out = {
        "cache_budget_mb": cache_mb,
        "prefetch": use_prefetch,
        "cache_slots": tbl.max_items,
        "hit_rate_pct": round(hit_rate, 2),
        "evictions": tbl.evictions,
        "disk_read_mb": round(tbl.bytes_from_disk / (1024 * 1024), 3),
        "lookup_p50_us": round(latencies_us[len(latencies_us) // 2], 2),
        "lookup_p95_us": round(latencies_us[int(len(latencies_us) * 0.95)], 2),
    }
    tbl.close()
    return out


def main() -> None:
    # 128 MB int8 Engram table: 131,072 rows x 1024 dims (matches Qwen3.5-0.8B hidden_size=1024!)
    num_rows = 131_072
    dim = 1024
    table_mb = (num_rows * dim) / (1024 * 1024)
    queries = generate_zipf_workload(num_rows, n_queries=4100, alpha=1.15)

    with tempfile.TemporaryDirectory(prefix="flash_engram_") as tmp:
        slab_path = Path(tmp) / "engram_128mb_int8.bin"
        rng = np.random.default_rng(0)
        # Write table in chunks so script RAM stays low
        with open(slab_path, "wb") as fh:
            for _ in range(num_rows // 4096):
                fh.write(rng.integers(-127, 127, size=(4096, dim), dtype=np.int8).tobytes())

        results = {
            "table_config": {
                "rows": num_rows,
                "dim": dim,
                "dtype": "int8",
                "table_size_mb": round(table_mb, 2),
                "queries": 4000,
                "zipf_alpha": 1.15,
            },
            "runs": [
                run_mode(slab_path, num_rows, dim, queries, cache_mb=4.0, use_prefetch=False),
                run_mode(slab_path, num_rows, dim, queries, cache_mb=16.0, use_prefetch=False),
                run_mode(slab_path, num_rows, dim, queries, cache_mb=16.0, use_prefetch=True),
                run_mode(slab_path, num_rows, dim, queries, cache_mb=32.0, use_prefetch=True),
            ],
        }
    print(json.dumps(results, indent=2))


if __name__ == "__main__":
    main()
