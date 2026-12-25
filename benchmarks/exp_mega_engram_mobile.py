"""Experiments 1 & 2: Flash-Engram Mobile Scaling (Dense Wall vs O(1) INT4/INT8 Engram)
and Group-wise INT4/INT8 Quantization Fidelity on Real SSD.

Designed for mobile/edge hardware constraints:
- Creates temporary SSD-backed Engram slabs (cleaned up immediately on exit).
- Measures:
  Exp 1A: Dense weight streaming throughput from SSD (why dense 7B fails on Flash).
  Exp 1B: O(1) Multi-Head (K=4) Flash-Engram lookup on a 1.0 GB INT4 slab
          (= 2.0 BILLION Engram parameters!) with bounded 8 MB / 16 MB L1 RAM LRU cache.
  Exp 2:  FP16 vs INT8 vs INT4 (group-32) cosine fidelity, gate error, and capacity gain
          using realistic heavy-tailed LLM hidden-state distributions.
"""

from __future__ import annotations

import json
import mmap
import os
import resource
import tempfile
import time
from collections import OrderedDict
from pathlib import Path

import numpy as np


# ---------------------------------------------------------------------------
# Quantization codecs (FP16, per-row INT8, group-32 INT4)
# ---------------------------------------------------------------------------

def quantize_int8_row(x: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
    """Per-row symmetric INT8 quantization: x ~ q * scale."""
    max_abs = np.max(np.abs(x), axis=-1, keepdims=True)
    scale = np.maximum(max_abs / 127.0, 1e-8).astype(np.float16)
    q = np.clip(np.round(x / scale.astype(np.float32)), -127, 127).astype(np.int8)
    return q, scale


def dequantize_int8_row(q: np.ndarray, scale: np.ndarray) -> np.ndarray:
    return q.astype(np.float32) * scale.astype(np.float32)


def quantize_int4_g32(x: np.ndarray, group_size: int = 32) -> tuple[np.ndarray, np.ndarray]:
    """Group-32 symmetric INT4 packed 2-per-byte: 0.5625 bytes/param (3.55x smaller than FP16)."""
    orig_shape = x.shape
    dim = orig_shape[-1]
    assert dim % group_size == 0
    g = x.reshape(-1, dim // group_size, group_size)
    max_abs = np.max(np.abs(g), axis=-1, keepdims=True)
    scale = np.maximum(max_abs / 7.0, 1e-8).astype(np.float16)
    q = np.clip(np.round(g / scale.astype(np.float32)), -7, 7).astype(np.int8)
    # Shift [-7, 7] -> [1, 15] and pack two 4-bit nibbles per uint8
    u = (q + 8).astype(np.uint8).reshape(-1, dim // 2, 2)
    packed = (u[:, :, 0] | (u[:, :, 1] << 4)).astype(np.uint8)
    return packed, scale.reshape(-1, dim // group_size)


def dequantize_int4_g32(packed: np.ndarray, scale: np.ndarray, group_size: int = 32) -> np.ndarray:
    lo = (packed & 0x0F).astype(np.int8) - 8
    hi = ((packed >> 4) & 0x0F).astype(np.int8) - 8
    n = packed.shape[0]
    dim = packed.shape[1] * 2
    q = np.empty((n, dim), dtype=np.int8)
    q[:, 0::2] = lo
    q[:, 1::2] = hi
    return (q.reshape(n, dim // group_size, group_size).astype(np.float32)
            * scale.astype(np.float32)[..., None]).reshape(n, dim)


def cosine_sim_rows(a: np.ndarray, b: np.ndarray) -> np.ndarray:
    num = np.sum(a * b, axis=-1)
    den = np.linalg.norm(a, axis=-1) * np.linalg.norm(b, axis=-1) + 1e-12
    return num / den


# ---------------------------------------------------------------------------
# Exp 1A: Dense Streaming Wall
# ---------------------------------------------------------------------------

def benchmark_dense_streaming(slab_path: Path, size_mb: int) -> dict:
    """Measure sequential read of a dense weight slab from SSD (simulating 1 token of a dense LLM)."""
    chunk = 4 * 1024 * 1024  # 4 MB reads
    times = []
    for _ in range(3):
        t0 = time.perf_counter()
        total = 0
        with open(slab_path, "rb", buffering=0) as f:
            while True:
                buf = f.read(chunk)
                if not buf:
                    break
                total += len(buf)
        times.append(time.perf_counter() - t0)
    median_s = float(np.median(times))
    gb_s = (size_mb / 1024.0) / median_s
    # Project dense 7B Q4_K_M (~4.2 GB read per token) and 14B Q4_K_M (~8.4 GB/token)
    return {
        "measured_slab_mb": size_mb,
        "median_read_ms": round(median_s * 1000.0, 2),
        "ssd_seq_gb_s": round(gb_s, 2),
        "projected_dense_7b_q4_tok_s_on_this_ssd": round(gb_s / 4.2, 2),
        "projected_dense_7b_q4_tok_s_on_ufs31_1_5gbs": round(1.5 / 4.2, 2),
        "projected_dense_14b_q4_tok_s_on_ufs31_1_5gbs": round(1.5 / 8.4, 2),
    }


# ---------------------------------------------------------------------------
# Exp 1B: Multi-Head O(1) Flash-Engram on 1.0 GB INT4 Slab (2.0B Parameters!)
# ---------------------------------------------------------------------------

class MultiHeadFlashEngramInt4:
    """Simulates a 2.0-Billion-parameter INT4 Engram table on Flash with bounded L1 RAM LRU."""

    def __init__(self, slab_path: Path, num_rows: int, dim: int, cache_budget_mb: float) -> None:
        self.num_rows = num_rows
        self.dim = dim
        self.row_bytes = dim // 2  # packed INT4 = 0.5 bytes/param
        self.max_items = max(64, int((cache_budget_mb * 1024 * 1024) / self.row_bytes))
        self._fh = open(slab_path, "rb")
        self._mm = mmap.mmap(self._fh.fileno(), 0, access=mmap.ACCESS_READ)
        if hasattr(mmap, "MADV_RANDOM"):
            self._mm.madvise(mmap.MADV_RANDOM)
        self._cache: OrderedDict[int, np.ndarray] = OrderedDict()
        self.hits = 0
        self.misses = 0
        self.evictions = 0
        self.disk_bytes = 0

    def get_row(self, row_id: int) -> np.ndarray:
        cached = self._cache.get(row_id)
        if cached is not None:
            self._cache.move_to_end(row_id)
            self.hits += 1
            return cached
        self.misses += 1
        off = row_id * self.row_bytes
        raw = self._mm[off : off + self.row_bytes]
        arr = np.frombuffer(raw, dtype=np.uint8).copy()
        self.disk_bytes += self.row_bytes
        self._cache[row_id] = arr
        self._cache.move_to_end(row_id)
        if len(self._cache) > self.max_items:
            self._cache.popitem(last=False)
            self.evictions += 1
        return arr

    def multi_head_lookup(self, head_row_ids: np.ndarray) -> np.ndarray:
        """Fetch K=4 Engram slots (like DeepSeek-Engram multi-head hash) and sum dequantized vectors."""
        acc = np.zeros(self.dim, dtype=np.float32)
        for rid in head_row_ids:
            packed = self.get_row(int(rid))
            lo = (packed & 0x0F).astype(np.int8) - 8
            hi = ((packed >> 4) & 0x0F).astype(np.int8) - 8
            acc[0::2] += lo
            acc[1::2] += hi
        return acc * (0.02 / len(head_row_ids))

    def close(self) -> None:
        self._mm.close()
        self._fh.close()


def benchmark_engram_2b_int4(slab_path: Path, num_rows: int, dim: int, cache_mb: float, n_tokens: int = 2000) -> dict:
    rng = np.random.default_rng(123)
    # Zipfian N-gram traffic across K=4 heads per token
    vocab_hot = min(num_rows, 131_072)
    ranks = np.arange(1, vocab_hot + 1, dtype=np.float64)
    probs = 1.0 / np.power(ranks, 1.15)
    probs /= probs.sum()
    # Mix 85% Zipf hot-core + 15% uniform cold tail across the ENTIRE 2B-param slab
    n_heads = 4
    total_draws = (n_tokens + 100) * n_heads
    is_cold = rng.random(total_draws) < 0.15
    ids = rng.choice(ranks.astype(np.int64) - 1, size=total_draws, p=probs)
    cold_ids = rng.integers(0, num_rows, size=total_draws, dtype=np.int64)
    ids = np.where(is_cold, cold_ids, ids).reshape(n_tokens + 100, n_heads)

    tbl = MultiHeadFlashEngramInt4(slab_path, num_rows, dim, cache_budget_mb=cache_mb)
    for row_ids in ids[:100]:
        tbl.multi_head_lookup(row_ids)
    tbl.hits = tbl.misses = tbl.evictions = tbl.disk_bytes = 0

    lat_us = []
    for row_ids in ids[100:]:
        t0 = time.perf_counter()
        _ = tbl.multi_head_lookup(row_ids)
        lat_us.append((time.perf_counter() - t0) * 1e6)

    lat_us.sort()
    p50 = lat_us[len(lat_us) // 2]
    p95 = lat_us[int(len(lat_us) * 0.95)]
    hit_rate = 100.0 * tbl.hits / max(1, tbl.hits + tbl.misses)
    # Overhead vs a 20 tok/s mobile 0.8B backbone (50,000 us per token)
    overhead_pct = (p50 / 50_000.0) * 100.0
    eff_tok_s = 1e6 / (50_000.0 + p50)
    res = {
        "engram_params_billions": round((num_rows * dim) / 1e9, 2),
        "slab_size_mb": round((num_rows * (dim // 2)) / (1024 * 1024), 1),
        "ram_cache_budget_mb": cache_mb,
        "ram_reduction_x": round(((num_rows * (dim // 2)) / (1024 * 1024)) / cache_mb, 1),
        "heads_per_token": n_heads,
        "tokens_tested": n_tokens,
        "cache_hit_rate_pct": round(hit_rate, 2),
        "evictions": tbl.evictions,
        "disk_read_mb": round(tbl.disk_bytes / (1024 * 1024), 2),
        "token_lookup_p50_us": round(p50, 2),
        "token_lookup_p95_us": round(p95, 2),
        "added_latency_vs_20toks_backbone_pct": round(overhead_pct, 3),
        "projected_combined_tok_s": round(eff_tok_s, 2),
    }
    tbl.close()
    return res


# ---------------------------------------------------------------------------
# Exp 2: Quantization Fidelity (FP16 vs INT8 vs INT4-g32)
# ---------------------------------------------------------------------------

def benchmark_quantization_fidelity(n_vecs: int = 2048, dim: int = 1024) -> dict:
    rng = np.random.default_rng(7)
    # Realistic LLM hidden states: Gaussian + 1% outlier channels (like Qwen/Llama)
    x = rng.normal(0.0, 1.0, size=(n_vecs, dim)).astype(np.float32)
    outlier_cols = rng.choice(dim, size=max(4, dim // 100), replace=False)
    x[:, outlier_cols] *= 6.0

    # FP16
    t0 = time.perf_counter()
    x_fp16 = x.astype(np.float16).astype(np.float32)
    t_fp16_us = (time.perf_counter() - t0) * 1e6 / n_vecs
    sim_fp16 = cosine_sim_rows(x, x_fp16)

    # INT8 per-row
    q8, s8 = quantize_int8_row(x)
    t0 = time.perf_counter()
    x_int8 = dequantize_int8_row(q8, s8)
    t_int8_us = (time.perf_counter() - t0) * 1e6 / n_vecs
    sim_int8 = cosine_sim_rows(x, x_int8)

    # INT4 group-32
    q4, s4 = quantize_int4_g32(x, group_size=32)
    t0 = time.perf_counter()
    x_int4 = dequantize_int4_g32(q4, s4, group_size=32)
    t_int4_us = (time.perf_counter() - t0) * 1e6 / n_vecs
    sim_int4 = cosine_sim_rows(x, x_int4)

    # Gate sensitivity test: g_t = sigmoid(20 * (sim - 0.88))
    queries = x + rng.normal(0.0, 0.35, size=x.shape).astype(np.float32)
    g_ref = 1.0 / (1.0 + np.exp(-20.0 * (cosine_sim_rows(queries, x) - 0.88)))
    g_int8 = 1.0 / (1.0 + np.exp(-20.0 * (cosine_sim_rows(queries, x_int8) - 0.88)))
    g_int4 = 1.0 / (1.0 + np.exp(-20.0 * (cosine_sim_rows(queries, x_int4) - 0.88)))

    return {
        "dim": dim,
        "n_vecs": n_vecs,
        "fp16": {
            "bytes_per_param": 2.0,
            "compression_vs_fp16": 1.0,
            "mean_cosine": round(float(np.mean(sim_fp16)), 6),
            "p5_cosine": round(float(np.percentile(sim_fp16, 5)), 6),
            "dequant_us_per_vec": round(t_fp16_us, 2),
        },
        "int8_per_row": {
            "bytes_per_param": round((dim + 2) / dim, 4),
            "compression_vs_fp16": round(2.0 / ((dim + 2) / dim), 2),
            "mean_cosine": round(float(np.mean(sim_int8)), 6),
            "p5_cosine": round(float(np.percentile(sim_int8, 5)), 6),
            "mean_gate_abs_err": round(float(np.mean(np.abs(g_ref - g_int8))), 5),
            "dequant_us_per_vec": round(t_int8_us, 2),
        },
        "int4_group32": {
            "bytes_per_param": round((dim / 2 + (dim / 32) * 2) / dim, 4),
            "compression_vs_fp16": round(2.0 / ((dim / 2 + (dim / 32) * 2) / dim), 2),
            "mean_cosine": round(float(np.mean(sim_int4)), 6),
            "p5_cosine": round(float(np.percentile(sim_int4, 5)), 6),
            "mean_gate_abs_err": round(float(np.mean(np.abs(g_ref - g_int4))), 5),
            "dequant_us_per_vec": round(t_int4_us, 2),
            "params_in_1gb_flash_billions": round((1024**3) / ((dim / 2 + (dim / 32) * 2) / dim) / 1e9, 2),
            "params_in_2gb_flash_billions": round((2 * 1024**3) / ((dim / 2 + (dim / 32) * 2) / dim) / 1e9, 2),
        },
    }


def main() -> None:
    dim = 1024  # Qwen3.5-0.8B hidden_size
    # 1.0 GB INT4 slab = 2,097,152 rows x 1024 dims = 2.15 BILLION Engram parameters!
    num_rows = 2_097_152
    slab_bytes = num_rows * (dim // 2)  # 1,073,741,824 bytes = 1024 MB

    with tempfile.TemporaryDirectory(prefix="mega_engram_") as tmp:
        slab_path = Path(tmp) / "engram_2B_int4.bin"
        # Create 1.0 GB file fast in 16 MB blocks using deterministic pseudo-random bytes
        block = np.random.default_rng(42).integers(0, 256, size=16 * 1024 * 1024, dtype=np.uint8).tobytes()
        with open(slab_path, "wb") as f:
            for _ in range(slab_bytes // len(block)):
                f.write(block)
            f.flush()

        exp1a = benchmark_dense_streaming(slab_path, size_mb=1024)
        exp1b_8mb = benchmark_engram_2b_int4(slab_path, num_rows, dim, cache_mb=8.0, n_tokens=2000)
        exp1b_16mb = benchmark_engram_2b_int4(slab_path, num_rows, dim, cache_mb=16.0, n_tokens=2000)

    exp2 = benchmark_quantization_fidelity(n_vecs=2048, dim=1024)
    rss_mb = resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / (1024 * 1024)

    out = {
        "exp1a_dense_streaming_wall": exp1a,
        "exp1b_flash_engram_2B_params": {
            "cache_8mb": exp1b_8mb,
            "cache_16mb": exp1b_16mb,
        },
        "exp2_quantization_fidelity": exp2,
        "process_peak_rss_mb": round(rss_mb, 2),
    }
    print(json.dumps(out, indent=2))


if __name__ == "__main__":
    main()
