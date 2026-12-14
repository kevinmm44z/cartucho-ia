import json
import os
import sys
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
from hooks import GatedSSDEngramHook
from storage import SSDEngramStore


MODEL_NAME = "Qwen/Qwen2.5-0.5B"
MAX_NEW_TOKENS = 12
NORMAL_QUESTIONS = [
    ("¿Cuál es la capital de Francia?", "París"),
    ("¿Cuánto es 7 multiplicado por 8?", "56"),
    ("¿Cuál es el planeta más grande del sistema solar?", "Júpiter"),
    ("¿Quién escribió Don Quijote?", "Cervantes"),
    ("¿Cuánto es 144 dividido entre 12?", "12"),
    ("¿Cuál es el océano más grande?", "Pacífico"),
    ("¿Cuál es el símbolo químico del agua?", "H2O"),
    ("¿Cuántos lados tiene un triángulo?", "3"),
    ("¿En qué continente está Egipto?", "África"),
    ("¿Cuál es el resultado de 9 más 10?", "19"),
]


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


def generate(model, tokenizer, device, prompt):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    with torch.no_grad():
        ids = model.generate(
            **inputs,
            do_sample=False,
            max_new_tokens=MAX_NEW_TOKENS,
            use_cache=True,
        )[0]
    return tokenizer.decode(ids, skip_special_tokens=True)


def remove_old(path: Path):
    if path.is_dir():
        for child in path.rglob("*"):
            if child.is_file():
                child.unlink()
        for child in sorted(path.rglob("*"), reverse=True):
            if child.is_dir():
                child.rmdir()
        path.rmdir()
    elif path.exists():
        path.unlink()


def test_exp3_gating():
    model, tokenizer, device = load_model()

    with open(DATA / "facts_exp2.json", "r", encoding="utf-8") as f:
        facts = json.load(f)

    vector_path = DATA / "engram_exp3.bin"
    key_path = DATA / "engram_exp3_keys.bin"
    lmdb_path = DATA / "engram_exp3.lmdb"

    remove_old(lmdb_path)
    remove_old(vector_path)
    remove_old(key_path)

    store = SSDEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=model.config.hidden_size,
        dtype="float16",
        window_size=12,
        map_size=256 * 1024 * 1024,
        mode="rw",
    )

    builder = OfflineExp2Builder(model, tokenizer, store, device)
    with torch.no_grad():
        row_count = builder.build_gated(facts)
    store.close()

    store_read = SSDEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=model.config.hidden_size,
        dtype="float16",
        window_size=12,
        mode="r",
    )

    print("BLOQUE A - HECHOS INVENTADOS")
    fact_hits = 0
    fact_hook_sims = []
    fact_hook_gates = []

    for record in facts:
        prompt = record["prompt"]
        expected = record["expected"]

        base_text = generate(model, tokenizer, device, prompt)

        hook = GatedSSDEngramHook(model, store_read, tau=0.85, smoothness=12.0, alpha=1.0)
        hook.reset()
        try:
            gated_text = generate(model, tokenizer, device, prompt)
        finally:
            fact_hook_sims.extend(hook.similarity_values)
            fact_hook_gates.extend(hook.gate_values)
            hook.remove()

        hit = expected.strip() in gated_text[len(prompt):]
        fact_hits += int(hit)
        print(f"{prompt} | esperado={expected.strip()} | base={base_text[len(prompt):].strip()} | gated={gated_text[len(prompt):].strip()} | {'Sí' if hit else 'No'}")

    avg_fact_sim = sum(fact_hook_sims) / max(1, len(fact_hook_sims))
    avg_fact_gate = sum(fact_hook_gates) / max(1, len(fact_hook_gates))

    print(f"BLOQUE A resumen: aciertos={fact_hits}/10, sim_promedio={avg_fact_sim:.4f}, g_t_promedio={avg_fact_gate:.4f}")

    print("BLOQUE B - PREGUNTAS NORMALES")
    degradation = 0
    normal_sims = []
    normal_gates = []

    for prompt, expected in NORMAL_QUESTIONS:
        base_text = generate(model, tokenizer, device, prompt)

        hook = GatedSSDEngramHook(model, store_read, tau=0.85, smoothness=12.0, alpha=1.0)
        hook.reset()
        try:
            gated_text = generate(model, tokenizer, device, prompt)
        finally:
            normal_sims.extend(hook.similarity_values)
            normal_gates.extend(hook.gate_values)
            hook.remove()

        identical = (base_text == gated_text)
        degradation += int(not identical)
        print(f"{prompt} | base={base_text.strip()} | gated={gated_text.strip()} | idéntico={'Sí' if identical else 'No'}")

    avg_normal_sim = sum(normal_sims) / max(1, len(normal_sims))
    avg_normal_gate = sum(normal_gates) / max(1, len(normal_gates))
    degradation_pct = 100.0 * (degradation / len(NORMAL_QUESTIONS))

    print(f"BLOQUE B resumen: degradación={degradation_pct:.0f}% ({degradation}/{len(NORMAL_QUESTIONS)}), sim_promedio={avg_normal_sim:.4f}, g_t_promedio={avg_normal_gate:.4f}")

    print("BLOQUE C - COLISIÓN FORZADA")

    collision_sims = []
    collision_gates = []
    collision_texts = []

    for prompt, expected in NORMAL_QUESTIONS[:3]:
        base_text = generate(model, tokenizer, device, prompt)

        hook = GatedSSDEngramHook(model, store_read, tau=0.85, smoothness=12.0, alpha=1.0)
        hook.reset()

        forced_m = None
        forced_k = None
        for fact in facts:
            fact_prompt_ids = tokenizer(fact["prompt"], add_special_tokens=False)["input_ids"]
            forced = store_read.get_gated(fact_prompt_ids)
            if forced is not None:
                forced_m, forced_k = forced
                break

        original_get_gated = store_read.get_gated

        def forced_get_gated(ids):
            del ids
            return forced_m, forced_k

        store_read.get_gated = forced_get_gated
        try:
            gated_text = generate(model, tokenizer, device, prompt)
            collision_texts.append(gated_text)
            collision_sims.extend(hook.similarity_values)
            collision_gates.extend(hook.gate_values)
        finally:
            store_read.get_gated = original_get_gated
            hook.remove()

        print(f"{prompt} | base={base_text.strip()} | gated={gated_text.strip()} | contiene código inventado={'Sí' if ('8842-Zeta' in gated_text or 'Violeta-731' in gated_text) else 'No'}")

    avg_collision_sim = sum(collision_sims) / max(1, len(collision_sims))
    avg_collision_gate = sum(collision_gates) / max(1, len(collision_gates))

    print(f"BLOQUE C resumen: sim_promedio={avg_collision_sim:.4f}, g_t_promedio={avg_collision_gate:.4f}")

    vector_bytes = vector_path.stat().st_size
    key_bytes = key_path.stat().st_size
    lmdb_bytes = sum(p.stat().st_size for p in lmdb_path.rglob("*") if p.is_file())
    rss_mib = psutil.Process(os.getpid()).memory_info().rss / (1024 ** 2)

    print(f"Cartucho Exp3: vectors={vector_bytes/1024:.2f} KiB, keys={key_bytes/1024:.2f} KiB, LMDB={lmdb_bytes/1024:.2f} KiB")
    print(f"Process_RSS_MiB={rss_mib:.2f}")

    assert fact_hits >= 9
    assert avg_fact_gate > 0.85
    assert degradation_pct == 0.0
    assert avg_collision_gate < 0.2
    assert all("8842-Zeta" not in text and "Violeta-731" not in text for text in collision_texts)
