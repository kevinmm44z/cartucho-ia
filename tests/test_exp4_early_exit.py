import json
import os
import shutil
import sys
import time
from pathlib import Path

import psutil
import torch
import numpy as np
from transformers import AutoModelForCausalLM, AutoTokenizer

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "src"
DATA = ROOT / "data"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from builder import OfflineExp2Builder
from hooks import SyncSSDEngramHook, EarlyExitEngramHook
from storage import SSDEngramStore, AsyncTieredEngramStore


MODEL_NAME = "Qwen/Qwen2.5-0.5B"
MAX_NEW_TOKENS = 12


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def load_model():
    tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)
    model = AutoModelForCausalLM.from_pretrained(MODEL_NAME)
    model.eval()
    device = get_device()
    model.to(device)
    return model, tokenizer, device


def generate(model, tokenizer, device, prompt, max_new_tokens=MAX_NEW_TOKENS):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    start = time.perf_counter()
    with torch.no_grad():
        ids = model.generate(
            **inputs,
            do_sample=False,
            max_new_tokens=max_new_tokens,
            use_cache=True,
        )[0]
    elapsed = time.perf_counter() - start
    text = tokenizer.decode(ids, skip_special_tokens=True)
    ms_per_token = elapsed * 1000.0 / max_new_tokens
    return text, ms_per_token


def remove_path(path: Path):
    if path.is_dir():
        shutil.rmtree(path)
    elif path.exists():
        path.unlink()


def test_exp4_early_exit():
    model, tokenizer, device = load_model()

    with open(DATA / "facts_exp2.json", "r", encoding="utf-8") as f:
        facts = json.load(f)

    vector_path = DATA / "engram_exp4.bin"
    key_path = DATA / "engram_exp4_keys.bin"
    lmdb_path = DATA / "engram_exp4.lmdb"

    for path in (vector_path, key_path, lmdb_path):
        remove_path(path)

    hidden_size = model.config.hidden_size
    row_count = 30067

    with open(vector_path, "wb") as f:
        f.truncate(row_count * hidden_size * 2)
    with open(key_path, "wb") as f:
        f.truncate(row_count * hidden_size * 2)

    store_write = SSDEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=hidden_size,
        dtype="float16",
        window_size=12,
        map_size=512 * 1024 * 1024,
        mode="rw",
    )

    vectors = np.memmap(str(vector_path), mode="r+", dtype="float16", shape=(row_count, hidden_size))
    keys = np.memmap(str(key_path), mode="r+", dtype="float16", shape=(row_count, hidden_size))

    rng = np.random.default_rng(26072026)
    synthetic_count = 30000

    first = rng.standard_normal((synthetic_count, hidden_size), dtype=np.float32).astype("float16")
    second = rng.standard_normal((synthetic_count, hidden_size), dtype=np.float32).astype("float16")
    vectors[:synthetic_count, :] = first
    keys[:synthetic_count, :] = second
    vectors.flush()
    keys.flush()

    del first, second

    lmdb_map = store_write._env
    with lmdb_map.begin(write=True) as txn:
        for i in range(synthetic_count):
            key = SSDEngramStore.key_for_token_ids([i])
            txn.put(key, np.asarray(i, dtype="<i8").tobytes(), overwrite=True)

    store_write._vectors = vectors
    store_write._keys = keys
    store_write._count = row_count

    builder = OfflineExp2Builder(model, tokenizer, store_write, device)
    with torch.no_grad():
        real_rows = builder.build_gated(facts)

    store_write.close()

    vector_size = vector_path.stat().st_size
    key_size = key_path.stat().st_size
    lmdb_size = sum(p.stat().st_size for p in lmdb_path.rglob("*") if p.is_file())
    total_mb = (vector_size + key_size + lmdb_size) / (1024 ** 2)

    print(f"Cartucho Exp4 creado: vector={vector_size/(1024**2):.2f} MiB, clave={key_size/(1024**2):.2f} MiB, LMDB={lmdb_size/(1024**2):.2f} MiB, total={total_mb:.2f} MiB")

    base_ms = []
    base_rss = []
    for record in facts:
        text, mspt = generate(model, tokenizer, device, record["prompt"])
        base_ms.append(mspt)
        base_rss.append(psutil.Process(os.getpid()).memory_info().rss / (1024 ** 2))

    sync_store = SSDEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=hidden_size,
        dtype="float16",
        window_size=12,
        mode="r",
    )

    sync_hits = 0
    sync_acks = 0
    sync_ms = []
    sync_rss = []

    for record in facts:
        prompt = record["prompt"]
        expected = record["expected"]
        hook = SyncSSDEngramHook(model, sync_store, tokenizer, alpha=1.0)
        hook.reset()
        try:
            text, mspt = generate(model, tokenizer, device, prompt)
            sync_hits += hook.hits
        finally:
            hook.remove()
        sync_acks += int(expected.strip() in text[len(prompt):])
        sync_ms.append(mspt)
        sync_rss.append(psutil.Process(os.getpid()).memory_info().rss / (1024 ** 2))

    sync_store.close()

    async_store = AsyncTieredEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=hidden_size,
        dtype="float16",
        window_size=12,
        map_size=512 * 1024 * 1024,
        mode="r",
        max_ram_items=256,
        max_workers=2,
    )

    early_hits = 0
    early_acks = 0
    early_ms = []
    early_rss = []

    for record in facts:
        prompt = record["prompt"]
        expected = record["expected"]
        hook = EarlyExitEngramHook(
            model,
            async_store,
            r=6,
            top_k=4,
            tau=0.85,
            smoothness=12.0,
            alpha=1.0,
        )
        hook.reset()
        try:
            text, mspt = generate(model, tokenizer, device, prompt)
            early_hits += hook.hits
        finally:
            hook.remove()
        early_acks += int(expected.strip() in text[len(prompt):])
        early_ms.append(mspt)
        early_rss.append(psutil.Process(os.getpid()).memory_info().rss / (1024 ** 2))

    cache_hits = async_store.cache_hits
    cache_misses = async_store.cache_misses
    cache_rate = async_store.cache_hit_rate

    async_store.close()

    avg_base_ms = sum(base_ms) / len(base_ms)
    avg_sync_ms = sum(sync_ms) / len(sync_ms)
    avg_early_ms = sum(early_ms) / len(early_ms)
    avg_base_rss = sum(base_rss) / len(base_rss)
    avg_sync_rss = sum(sync_rss) / len(sync_rss)
    avg_early_rss = sum(early_rss) / len(early_rss)

    print("Tabla comparativa de TF-Engram Exp4")
    print("Configuración | Aciertos | ms/token | Process_RSS_MiB | Caché")
    print(f"Modelo base | - | {avg_base_ms:.3f} | {avg_base_rss:.2f} | -")
    print(f"Síncrono SSD | {sync_acks}/10 | {avg_sync_ms:.3f} | {avg_sync_rss:.2f} | hits={sync_hits}")
    print(f"Early-Exit + Async | {early_acks}/10 | {avg_early_ms:.3f} | {avg_early_rss:.2f} | hits={cache_hits}, misses={cache_misses}, hit_rate={cache_rate:.2f}%")

    print(f"Filas reales construidas={real_rows}")
    print(f"RAM máxima Early-Exit (RSS promedio)={avg_early_rss:.2f} MiB")

    remove_path(vector_path)
    remove_path(key_path)
    remove_path(lmdb_path)

    print("Cartucho sintético pesado eliminado al finalizar")

    rss_delta = avg_early_rss - avg_base_rss
    print(f"Incremento RSS Early-Exit sobre baseline={rss_delta:.2f} MiB")

    assert early_acks >= 9
    assert cache_rate > 50.0
    assert rss_delta < 64.0
