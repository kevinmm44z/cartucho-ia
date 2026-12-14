# TF-Engram Replica

A clean, open-source, train-free experimental replica of **TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).

This repository demonstrates phrase-memory construction and hidden-state residual injection using PyTorch, LMDB, and `numpy.memmap`, with Apple Silicon MPS support.

> This is a research replica. It is not a claim that every numerical detail or internal table format in the paper is reproduced exactly.

## Quickstart

```bash
python3 -m venv venv
source venv/bin/activate
python -m pip install -e .

# Build a portable cartridge from text, Markdown, or PDF files
tf-engram build ./data --out ./data/manual.engram --model Qwen/Qwen2.5-0.5B

# Inspect the portable manifest
tf-engram inspect ./data/manual.engram

# Chat through the gated cartridge
tf-engram chat --cartridge ./data/manual.engram
```

## Architecture

```text
Input token IDs
      |
      v
embed_tokens Pre-Hook
      |
      v
Hidden states through Transformer layers
      |
      +-------------------- Early-Exit L-r (r=6, K=4) ----------------+
      |                                                                 |
      |  h_mid -> norm -> LM head -> Top-K                             |
      |       -> async LMDB/SSD prefetch                              |
      |                                                                 |
      v                                                                 |
Remaining layers 19 -> 23                                                |
      |                                                                 |
      v                                                                 |
Final hidden state h_t                                                  |
      |                                                                 |
      v                                                                 |
SSD / RAM tier lookup: (m_t, k_t)                                      |
      |                                                                 |
      v                                                                 |
Cosine similarity: sim(h_t, k_t)                                       |
      |                                                                 |
      v                                                                 |
g_t = sigmoid(smoothness * (sim - tau))
      |
      v
h'_t = h_t + g_t * m_t
```

Three storage tiers are available:

```text
GPU / MPS cache  ->  Host RAM LRU  ->  LMDB + numpy.memmap on SSD
```

## Real Apple M1 / MPS Benchmarks

Measured locally with `Qwen2.5-0.5B`, Apple M1, macOS, PyTorch MPS:

### Invented facts and gating

| Experiment | Result |
|---|---|
| Base model, invented facts | 0/10 |
| Synchronous SSD injection | 10/10 |
| Cosine-gated residual injection | 9/10 |
| Normal culture/math questions | 0% degradation; outputs identical to baseline |
| Forced false-positive collision | `sim=0.4634`, `g_t=0.0384`; invented code suppressed |

### Early-Exit and tiered cache

| Configuration | Acuracy | Latency | Process RSS |
|---|---:|---:|---:|
| Base model | — | 25.803 ms/token | 211.61 MiB |
| Synchronous SSD | 10/10 | 36.197 ms/token | 164.83 MiB |
| Early-Exit + async cache | 9/10 | 39.331 ms/token | 77.91 MiB |

The scaled benchmark used a 104.41 MiB synthetic cartridge. Predictive cache hit rate was 51.67% with 62 hits and 58 misses. The heavy synthetic files were removed after the benchmark.

### Real document ingestion

The two-pass ingestor compiled `data/sample_manual.md` in 8.07 seconds:

| Metric | Result |
|---|---|
| Cartridge size | 2.34 MiB |
| Base perplexity | 97.686 |
| TF-Engram perplexity | 34.808 |
| Improvement | -64.4% |
| Context tokens added | 0 |
| Ingestion vectors | 663 |

The result was measured with `alpha=1.0`, `tau=0.88`, `smoothness=20.0`, and all positions injected for PPL. On small M1 benchmarks the LM projection of Early-Exit can dominate SSD overlap. Scaling to larger multi-Gigabyte cartridges is a future system benchmark.

## Installation

Python 3.10 or newer is recommended.

```bash
python3 -m venv venv
source venv/bin/activate
python -m pip install -r requirements.txt
```

The requirements include PyTorch, Transformers, Accelerate, NumPy, LMDB, psutil, and pytest.

## Interactive Demo

```bash
python demo.py
```

The demo builds a small cartridge from `data/facts_exp2.json` if it does not exist, displays three baseline-vs-TF examples, and accepts custom prompts in the terminal.

## Tests

Run the full suite:

```bash
pytest -q
```

Run individual experiments:

```bash
pytest -q tests/test_env.py -s
pytest -q tests/test_exp1_hooks.py -s
pytest -q tests/test_exp2_ssd_cartridge.py -s
pytest -q tests/test_exp3_gating.py -s
pytest -q tests/test_exp4_early_exit.py -s
```

## Paper vs. Engineering Assumptions

See [SPEC_TF_ENGRAM.md](SPEC_TF_ENGRAM.md) for the complete traceability document.

Confirmed from the paper:

- Train-free offline phrase construction.
- External semantic encoder.
- SSD-backed precise phrase entries.
- Early exit at `L-r`.
- Top-K speculative candidate expansion.
- Residual hidden-state injection.
- Cosine gate and smooth sigmoid gate are engineering assumptions in this replica.

The exact gate projection, alpha normalization, mining thresholds, and universal Top-K/r values are not fully specified in the public paper. Those choices are clearly marked as engineering assumptions in the specification.

## Portable `.engram` Format

Each cartridge is a plain folder:

```text
<name>.engram/
├── manifest.json
├── index.sqlite
├── vectors.bin
└── keys.bin
```

- `manifest.json` contains model metadata, hidden size, dtype, window size, vector count, sources, and creation time.
- `index.sqlite` uses a simple `engram_index(prefix BLOB PRIMARY KEY, row_id INTEGER)` table and is readable with SQLite on Android/iOS.
- `vectors.bin` and `keys.bin` are raw contiguous `float16` arrays consumable through `mmap` or platform-native file APIs.
- No Python pickle format or proprietary serialization is used.

## Roadmap

- **v0.2**: real document ingestion, portable `.engram` format, CLI build/inspect/chat.
- **v0.3**: OpenAI-compatible local API and runtime cartridge hot-swap.
- **v0.4**: Android/iOS runtime integration using SQLite and `mmap`, including future `llama.cpp` bindings.

## Project Structure

```text
tf-engram-replica/
├── src/
│   ├── hooks.py
│   ├── storage.py
│   └── builder.py
├── data/
│   └── facts_exp2.json
├── tests/
├── demo.py
├── SPEC_TF_ENGRAM.md
├── requirements.txt
├── LICENSE
└── README.md
```

## License

MIT License. See [LICENSE](LICENSE).
