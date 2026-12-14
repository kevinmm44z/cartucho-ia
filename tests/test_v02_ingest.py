import json
import math
import shutil
import sys
from pathlib import Path

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "src"
DATA = ROOT / "data"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from cartridge import PortableEngramCartridge
from ingest import TrainFreeDocumentIngestor, discover_documents
from hooks import GatedSSDEngramHook


MODEL_NAME = "Qwen/Qwen2.5-0.5B"


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def perplexity(model, tokenizer, device, text):
    ids = tokenizer(text, return_tensors="pt", truncation=True, max_length=256)["input_ids"].to(device)
    with torch.no_grad():
        logits = model(input_ids=ids, use_cache=False).logits
    shift_logits = logits[:, :-1, :].float()
    shift_labels = ids[:, 1:].long()
    loss = torch.nn.functional.cross_entropy(
        shift_logits.reshape(-1, shift_logits.shape[-1]),
        shift_labels.reshape(-1),
    )
    return math.exp(loss.item())


def generate(model, tokenizer, device, prompt):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    with torch.no_grad():
        ids = model.generate(**inputs, do_sample=False, max_new_tokens=12, use_cache=True)[0]
    return tokenizer.decode(ids, skip_special_tokens=True)


def test_v02_ingest():
    device = get_device()
    tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)
    model = AutoModelForCausalLM.from_pretrained(MODEL_NAME)
    model.eval()
    model.to(device)

    cartridge_path = DATA / "sample_manual.engram"
    if cartridge_path.exists():
        shutil.rmtree(cartridge_path)

    cartridge = PortableEngramCartridge(
        cartridge_path,
        model_id=MODEL_NAME,
        hidden_size=model.config.hidden_size,
        window_size=12,
        mode="rw",
    )

    documents = discover_documents(DATA / "sample_manual.md")
    ingestor = TrainFreeDocumentIngestor(model, tokenizer, cartridge, device)
    candidates, selected, source_count = ingestor.ingest(documents)

    cartridge.write_manifest([str(p) for p in documents], num_vectors=selected)
    cartridge.close()

    cartridge = PortableEngramCartridge(
        cartridge_path,
        model_id=MODEL_NAME,
        hidden_size=model.config.hidden_size,
        window_size=12,
        mode="r",
    )

    manual_text = (DATA / "sample_manual.md").read_text(encoding="utf-8")
    fragment = "La unidad Kyberos MK-IV consume 312 vatios y usa una fuente nominal de 48 voltios."

    ppl_base = perplexity(model, tokenizer, device, fragment)

    alpha_results = []
    for alpha in (0.25, 0.5, 0.75, 1.0):
        hook = GatedSSDEngramHook(
            model,
            cartridge,
            tau=0.88,
            smoothness=20.0,
            alpha=alpha,
            inject_all_positions=True,
        )
        hook.reset()
        try:
            ppl_value = perplexity(model, tokenizer, device, fragment)
            ppl_hits = hook.hits
            sim_avg = sum(hook.similarity_values) / max(1, len(hook.similarity_values))
            gate_avg = sum(hook.gate_values) / max(1, len(hook.gate_values))
        finally:
            hook.remove()
        alpha_results.append((alpha, ppl_value, ppl_hits, sim_avg, gate_avg))

    alpha, ppl_tf, ppl_hits, sim_avg, gate_avg = min(alpha_results, key=lambda row: row[1])

    questions = [
        "El consumo nominal del Núcleo Kyberos MK-IV es",
        "El PIN de mantenimiento del Núcleo Kyberos MK-IV es",
        "La frecuencia principal del Núcleo Kyberos MK-IV es",
    ]

    print("PPL sobre fragmento del manual")
    print(f"Modelo base PPL={ppl_base:.3f}")
    print("Barrido de alpha sobre PPL")
    print("alpha | PPL | hits | sim_promedio | g_t_promedio")
    for alpha_row, ppl_row, hits_row, sim_row, gate_row in alpha_results:
        print(f"{alpha_row:.2f} | {ppl_row:.3f} | {hits_row} | {sim_row:.4f} | {gate_row:.4f}")
    print(f"Modelo + cartucho PPL final={ppl_tf:.3f} (alpha={alpha:.2f})")
    print(f"Hits durante PPL={ppl_hits}")
    print(f"sim_promedio={sim_avg:.4f}, g_t_promedio={gate_avg:.4f}")

    total_bytes = sum(p.stat().st_size for p in cartridge_path.rglob("*") if p.is_file())
    filtered_pct = 100.0 * (1.0 - selected / candidates) if candidates else 0.0

    print(f"Tamaño cartucho={total_bytes/(1024**2):.3f} MiB")
    print(f"Candidatos={candidates}, guardados={selected}, filtrados={filtered_pct:.2f}%")

    print("Preguntas sobre el manual")
    for prompt in questions:
        base = generate(model, tokenizer, device, prompt)
        hook = GatedSSDEngramHook(model, cartridge, tau=0.88, smoothness=20.0, alpha=alpha)
        hook.reset()
        try:
            tf = generate(model, tokenizer, device, prompt)
            question_hits = hook.hits
        finally:
            hook.remove()
        print(f"Hits={question_hits}")
        print(f"Prompt: {prompt}")
        print(f"Base: {base}")
        print(f"TF:   {tf}")

    manifest = cartridge.read_manifest()
    print(f"manifest={json.dumps(manifest, ensure_ascii=False)}")

    cartridge.close()

    assert ppl_tf < ppl_base, f"PPL no mejora: base={ppl_base:.3f}, eng={ppl_tf:.3f}"
    assert candidates > 0
    assert selected > 0
    assert manifest["dtype"] == "float16"
