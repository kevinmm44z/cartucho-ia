import json
import sys
from pathlib import Path

import torch
from transformers import AutoModelForCausalLM, AutoTokenizer

ROOT = Path(__file__).resolve().parent
SRC = ROOT / "src"
DATA = ROOT / "data"
if str(SRC) not in sys.path:
    sys.path.insert(0, str(SRC))

from builder import OfflineExp2Builder
from hooks import GatedSSDEngramHook
from storage import SSDEngramStore


MODEL_NAME = "Qwen/Qwen2.5-0.5B"


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def generate(model, tokenizer, device, prompt):
    inputs = tokenizer(prompt, return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}
    with torch.no_grad():
        ids = model.generate(
            **inputs,
            do_sample=False,
            max_new_tokens=12,
            use_cache=True,
        )[0]
    return tokenizer.decode(ids, skip_special_tokens=True)


def build_demo_cartridge(model, tokenizer, device):
    vector_path = DATA / "engram_demo.bin"
    key_path = DATA / "engram_demo_keys.bin"
    lmdb_path = DATA / "engram_demo.lmdb"

    needs_build = not vector_path.exists() or not key_path.exists() or not lmdb_path.exists()

    if needs_build:
        for path in (vector_path, key_path):
            if path.exists():
                path.unlink()
        if lmdb_path.exists():
            for child in lmdb_path.iterdir():
                if child.is_file():
                    child.unlink()
            lmdb_path.rmdir()

        store = SSDEngramStore(
            vector_path=vector_path,
            key_vector_path=key_path,
            lmdb_path=lmdb_path,
            hidden_size=model.config.hidden_size,
            dtype="float16",
            window_size=12,
            map_size=64 * 1024 * 1024,
            mode="rw",
        )

        with open(DATA / "facts_exp2.json", "r", encoding="utf-8") as f:
            facts = json.load(f)

        builder = OfflineExp2Builder(model, tokenizer, store, device)
        with torch.no_grad():
            builder.build_gated(facts)
        store.close()

    return SSDEngramStore(
        vector_path=vector_path,
        key_vector_path=key_path,
        lmdb_path=lmdb_path,
        hidden_size=model.config.hidden_size,
        dtype="float16",
        window_size=12,
        mode="r",
    )


def main():
    print("TF-Engram interactive demo")
    print("Loading Qwen/Qwen2.5-0.5B...")

    device = get_device()
    tokenizer = AutoTokenizer.from_pretrained(MODEL_NAME)
    model = AutoModelForCausalLM.from_pretrained(MODEL_NAME)
    model.eval()
    model.to(device)

    store = build_demo_cartridge(model, tokenizer, device)

    examples = [
        "El código secreto del servidor Alpha es",
        "La llave maestra del laboratorio Noxium es",
        "La señal secreta de la estación Orbis es",
    ]

    print("\nBuilt-in examples:")
    for prompt in examples:
        base = generate(model, tokenizer, device, prompt)
        hook = GatedSSDEngramHook(model, store, tau=0.85, smoothness=12.0, alpha=1.0)
        hook.reset()
        try:
            eng = generate(model, tokenizer, device, prompt)
        finally:
            hook.remove()
        print(f"\nPrompt: {prompt}")
        print(f"Base:  {base}")
        print(f"TF:    {eng}")

    print("\nEnter a custom prompt (or press Enter to exit):")
    while True:
        prompt = input("> ").strip()
        if not prompt:
            break

        base = generate(model, tokenizer, device, prompt)
        hook = GatedSSDEngramHook(model, store, tau=0.85, smoothness=12.0, alpha=1.0)
        hook.reset()
        try:
            eng = generate(model, tokenizer, device, prompt)
        finally:
            hook.remove()

        print(f"Base: {base}")
        print(f"TF:   {eng}")

    store.close()


if __name__ == "__main__":
    main()
