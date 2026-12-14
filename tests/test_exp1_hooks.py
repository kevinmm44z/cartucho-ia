import sys
from pathlib import Path

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

ROOT = Path(__file__).resolve().parents[1]
SRC = ROOT / "src"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from hooks import ResidualInjectionHook


MODEL_NAME = "Qwen/Qwen2.5-0.5B"
PROMPT = "Explica qué es la memoria en una inteligencia artificial:"
MAX_NEW_TOKENS = 20


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def load_model_and_tokenizer():
    tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)
    model = AutoModelForCausalLM.from_pretrained(MODEL_NAME)
    model.eval()
    device = get_device()
    model.to(device)
    return model, tokenizer, device


def generate(model, tokenizer, device):
    inputs = tokenizer(PROMPT, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}

    with torch.no_grad():
        outputs = model.generate(
            **inputs,
            max_new_tokens=MAX_NEW_TOKENS,
            do_sample=False,
            use_cache=True,
            return_dict_in_generate=True,
            output_scores=True,
        )

    ids = outputs.sequences[0]
    text = tokenizer.decode(ids, skip_special_tokens=True)

    logits = None
    if getattr(outputs, "scores", None):
        logits = outputs.scores[-1].detach().float().cpu().clone()

    return ids.detach().cpu().clone(), logits, text


def make_delta_for_last_token(model, device, dtype, batch=1, sequence_length=1, scale=0.25):
    hidden_size = model.config.hidden_size
    generator = torch.Generator(device="cpu")
    generator.manual_seed(26072026)
    noise = torch.randn((batch, sequence_length, hidden_size), generator=generator)
    noise = noise / (noise.norm(dim=-1, keepdim=True).clamp_min(1e-12))
    return (noise.to(device=device, dtype=dtype) * scale)


def test_prueba_a_identidad_exacta():
    model, tokenizer, device = load_model_and_tokenizer()

    ids_base, logits_base, text_base = generate(model, tokenizer, device)

    hook = ResidualInjectionHook(model)
    hook.activate(torch.zeros((1, 1, model.config.hidden_size), device=device, dtype=model.dtype))
    try:
        ids_zero, logits_zero, text_zero = generate(model, tokenizer, device)
    finally:
        hook.remove()

    assert torch.equal(ids_base, ids_zero)
    assert logits_base is not None and logits_zero is not None
    assert torch.equal(logits_base, logits_zero), "Los logits finales difieren con delta cero"

    print("Prueba A - modelo base:", text_base)
    print("Prueba A - delta cero:", text_zero)
    print("Prueba A - IDs iguales:", torch.equal(ids_base, ids_zero))
    print("Prueba A - logits finales exactos:", torch.equal(logits_base, logits_zero))


def test_prueba_b_intervencion_real():
    model, tokenizer, device = load_model_and_tokenizer()

    ids_base, logits_base, text_base = generate(model, tokenizer, device)

    delta = make_delta_for_last_token(model, device, model.dtype, scale=8.0)
    hook = ResidualInjectionHook(model)
    hook.activate(delta)
    try:
        ids_noise, logits_noise, text_noise = generate(model, tokenizer, device)
    finally:
        hook.remove()

    assert not torch.equal(ids_base, ids_noise), "El ruido no cambió los IDs generados"
    assert logits_base is not None and logits_noise is not None

    print("Prueba B - modelo base:", text_base)
    print("Prueba B - con ruido:", text_noise)
    print("Prueba B - IDs iguales:", torch.equal(ids_base, ids_noise))
    print("Prueba B - logits máximos iguales:", torch.equal(logits_base.argmax(dim=-1), logits_noise.argmax(dim=-1)))


def test_prueba_c_limpieza():
    model, tokenizer, device = load_model_and_tokenizer()

    ids_before, logits_before, text_before = generate(model, tokenizer, device)

    hook = ResidualInjectionHook(model)
    hook.activate(torch.zeros((1, 1, model.config.hidden_size), device=device, dtype=model.dtype))
    hook.remove()

    ids_after, logits_after, text_after = generate(model, tokenizer, device)

    assert torch.equal(ids_before, ids_after)
    assert torch.equal(logits_before, logits_after)

    print("Prueba C - antes:", text_before)
    print("Prueba C - después de remove():", text_after)
    print("Prueba C - restauración exacta:", torch.equal(ids_before, ids_after) and torch.equal(logits_before, logits_after))
