import os
import psutil
import torch
from transformers import AutoModelForCausalLM, AutoTokenizer


def get_device():
    if torch.cuda.is_available():
        return torch.device("cuda")
    if hasattr(torch.backends, "mps") and torch.backends.mps.is_available():
        return torch.device("mps")
    return torch.device("cpu")


def test_smoke_env():
    device = get_device()
    print(f"PyTorch={torch.__version__}")
    print(f"Device={device}")

    model_name = "Qwen/Qwen2.5-0.5B"
    tokenizer = AutoTokenizer.from_pretrained(model_name)
    model = AutoModelForCausalLM.from_pretrained(model_name)
    model.eval()
    model.to(device)

    inputs = tokenizer("Hola mundo", return_tensors="pt")
    inputs = {name: tensor.to(device) for name, tensor in inputs.items()}

    with torch.no_grad():
        outputs = model(**inputs)

    config = model.config
    print(f"L={getattr(config, 'num_hidden_layers', 'unknown')}")
    print(f"hidden_size={getattr(config, 'hidden_size', 'unknown')}")
    print(f"logits_shape={tuple(outputs.logits.shape)}")

    process = psutil.Process(os.getpid())
    rss_bytes = process.memory_info().rss
    print(f"Process_RSS_MiB={rss_bytes / (1024 ** 2):.2f}")

    assert outputs.logits.shape[0] == 1


if __name__ == "__main__":
    test_smoke_env()
