import json
import os
import sys
from pathlib import Path

import psutil
import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "src"
DATA = ROOT / "data"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from builder import OfflineExp2Builder
from hooks import SyncSSDEngramHook
from storage import SSDEngramStore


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


def generate(model, tokenizer, device, prompt: str, max_new_tokens=MAX_NEW_TOKENS):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    with torch.no_grad():
        ids = model.generate(
            **inputs,
            do_sample=False,
            max_new_tokens=max_new_tokens,
            use_cache=True,
        )[0]
    return tokenizer.decode(ids, skip_special_tokens=True)


def test_exp2_ssd_cartridge():
    model, tokenizer, device = load_model()

    with open(DATA / "facts_exp2.json", "r", encoding="utf-8") as f:
        facts = json.load(f)

    vector_path = DATA / "engram_exp2.bin"
    lmdb_path = DATA / "engram_exp2.lmdb"

    for path in (lmdb_path / "data.mdb", lmdb_path / "lock.mdb"):
        if path.exists():
            path.unlink()
    if lmdb_path.exists():
        lmdb_path.rmdir()
    if vector_path.exists():
        vector_path.unlink()

    store = SSDEngramStore(
        vector_path=vector_path,
        lmdb_path=lmdb_path,
        hidden_size=model.config.hidden_size,
        dtype="float16",
        window_size=12,
        map_size=256 * 1024 * 1024,
        mode="rw",
    )

    builder = OfflineExp2Builder(model, tokenizer, store, device)
    with torch.no_grad():
        row_count = builder.build(facts)

    store.close()

    store_read = SSDEngramStore(
        vector_path=vector_path,
        lmdb_path=lmdb_path,
        hidden_size=model.config.hidden_size,
        dtype="float16",
        window_size=12,
        mode="r",
    )

    base_hits = 0
    tf_hits = 0
    injection_hits = 0

    print("Prompt | Esperado | Salida Modelo Base | Salida con TF-Engram SSD | Coincidencia")

    for record in facts:
        prompt = record["prompt"]
        expected = record["expected"]

        base_text = generate(model, tokenizer, device, prompt)

        hook = SyncSSDEngramHook(model, store_read, tokenizer, alpha=1.0)
        hook.reset()
        try:
            tf_text = generate(model, tokenizer, device, prompt)
            injection_hits += hook.hits
        finally:
            hook.remove()

        base_match = expected.strip() in base_text[len(prompt):]
        tf_match = expected.strip() in tf_text[len(prompt):]

        base_hits += int(base_match)
        tf_hits += int(tf_match)

        print(f"{prompt} | {expected.strip()} | {base_text[len(prompt):].strip()} | {tf_text[len(prompt):].strip()} | {'Sí' if tf_match else 'No'}")

    store_read.close()

    vector_size = vector_path.stat().st_size
    lmdb_size = sum(p.stat().st_size for p in lmdb_path.rglob("*") if p.is_file())
    total_bytes = vector_size + lmdb_size

    rss_mib = psutil.Process(os.getpid()).memory_info().rss / (1024 ** 2)

    print(f"Filas residuales construidas={row_count}")
    print(f"Aciertos modelo base={base_hits}/{len(facts)}")
    print(f"Aciertos con TF-Engram SSD={tf_hits}/{len(facts)}")
    print(f"Inyecciones SSD disparadas (hits)= {injection_hits}")
    print(f"Cartucho binario={vector_size / 1024:.2f} KiB")
    print(f"Cartucho LMDB={lmdb_size / 1024:.2f} KiB")
    print(f"Tamaño total cartucho={total_bytes / (1024 ** 2):.2f} MiB")
    print(f"Process_RSS_MiB={rss_mib:.2f}")

    assert base_hits <= 1, f"El modelo base acertó demasiado: {base_hits}/{len(facts)}"
    assert tf_hits >= 8, f"El cartucho SSD solo acertó {tf_hits}/{len(facts)}"
