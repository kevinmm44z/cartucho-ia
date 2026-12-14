# CARTUCHO-ENGRAM (TF-Engram)

![Cartucho-Engram Banner](assets/hero_banner.png)

[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/)
[![PyTorch](https://img.shields.io/badge/PyTorch-2.x-EE4C2C?logo=pytorch&logoColor=white)](https://pytorch.org/)
[![License](https://img.shields.io/badge/License-MIT-00E676)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-arXiv%3A2607.07388-00E5FF)](https://arxiv.org/abs/2607.07388)
[![Format](https://img.shields.io/badge/Format-SQLite%20%2B%20float16-FFD740)](docs/TECHNICAL_REPORT.md)

## Por qué importa

Hoy existen dos formas habituales de enseñar conocimiento nuevo a una IA pequeña:

1. **Fine-tuning:** paga GPUs y electricidad, actualiza pesos y puede degradar conocimiento previamente aprendido.
2. **RAG:** inserta documentos en el prompt, consume cientos o miles de tokens extra y aumenta la latencia de atención.

**Cartucho-Engram** convierte documentos reales en memoria estática portable. Lee el conocimiento desde SSD o flash, selecciona el recuerdo relevante y modifica la última representación residual con una compuerta inteligente:

$$
h'_t=h_t+g_t\cdot m_t
$$

Sin entrenar pesos. Sin copiar texto al prompt. Sin consumir tokens adicionales.

## El problema que resuelve

Cualquier PDF, Markdown o texto puede convertirse en un cartucho `.engram`. Este formato se diseñó desde el inicio para ejecutar modelos pequeños de 0.5B–3B con conocimiento especializado en **PCs modestas y teléfonos Android**, manteniendo gigabytes de memoria fuera de la RAM cuando sea necesario.

## The Mobile Edge Vision

The portable design combines `SQLite` for prefix lookup and raw `float16` arrays for direct memory mapping. It is compatible with desktop Python and is intended for future Kotlin/Swift/C++ runtimes without Python pickle files or model-weight retraining.

> This is a research replica. It is not a claim that every numerical detail or internal table format in the paper is reproduced exactly.

## Comparación rápida

| Método | Costo de Entrenamiento | Tokens Extra en Prompt | RAM / VRAM | Actualización de Datos | Android / iOS |
|---|---:|---:|---:|---|---|
| Fine-tuning | Alto; modifica pesos | 0 | Alta durante entrenamiento y serving | Reentrenar o adaptar | Complejo |
| RAG tradicional | Bajo; no modifica pesos | Alto; agrega documentos o chunks | Depende del contexto y modelo | Actualizar índice | Posible |
| **Cartucho-Engram** | **Cero fine-tuning** | **0 tokens extra** | **Vectores fuera de la RAM; caché pequeña** | Compilar nuevo `.engram` | **Diseñado para SQLite + mmap** |

## Arquitectura del sistema

![Arquitectura Cartucho-Engram](assets/architecture_flow.png)

1. El CLI ingiere `.pdf`, `.md` y `.txt` y realiza una doble pasada que separa la representación base de la representación self-context.
2. Se filtran posiciones con baja sorpresa y se construyen prefijos 4-gram/3-gram deduplicados.
3. El cartucho portable almacena vectores residuales y anclas en SQLite + `float16` raw memmap.
4. Durante inferencia, el embed pre-hook rastrea IDs, el early-exit preconsulta memoria y la última capa aplica la compuerta residual.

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

## Resultados reales y benchmarks verificados

### Curva de Perplejidad

![Curva de Perplejidad](assets/benchmark_ppl.png)

En el fragmento técnico no visto, PPL bajó de **97.686** a **34.808** con `alpha=1.0`: una mejora relativa de **-64.4%**, sin añadir tokens al prompt.

### Seguridad de compuerta y desacoplamiento de memoria

![Validación de Compuerta y Memoria](assets/benchmark_gating_and_ram.png)

- Exp. 2: 10/10 hechos inventados con inyección síncrona.
- Exp. 3: 9/10 hechos con compuerta, 0% degradación en preguntas normales y colisión bloqueada con `g_t=0.0384`.
- Exp. 4: cartucho de 104.41 MiB en disco; 77.91 MiB RSS en Early-Exit, frente a 211.61 MiB base, con 51.67% cache hit rate.

> Honestidad científica: en cartuchos de ~100 MiB, la proyección `lm_head` del Early-Exit puede dominar la latencia frente al beneficio real de solapar SSD. La ganancia debe medirse en tablas mucho mayores, donde el cruce de caché del sistema operativo y el movimiento de memoria pueden ser dominantes.

📄 [Leer el Informe Científico y Técnico Completo](docs/TECHNICAL_REPORT.md)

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

| Configuration | Accuracy | Latency | Process RSS |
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

## Anatomy of the Portable `.engram` Format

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
- Native Android/iOS/C++ applications can open SQLite directly and use `mmap` for zero-conversion reads of raw `float16` arrays.

## Roadmap

- **v0.2.0** — Current: CLI compiler, double-pass real-document ingestion, portable `.engram` cartridge.
- **v0.3.0** — OpenAI-compatible local API and runtime cartridge hot-swap.
- **v0.4.0** — Native Android app with C++/JNI and `llama.cpp`, reading `.engram` with SQLite and `mmap`.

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
