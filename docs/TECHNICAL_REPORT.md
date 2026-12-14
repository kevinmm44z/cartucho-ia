# TF-Engram Replica: Scientific and Engineering Report

![Cartucho-Engram Banner](../assets/hero_banner.png)

## Abstract & Problem Statement

Large language models store reusable knowledge in dense parameters. Fine-tuning is expensive and can reduce previously learned behavior. Retrieval-Augmented Generation (RAG) avoids parameter updates, but injects document text into the prompt and consumes context tokens. TF-Engram explores a third direction: keep static phrase knowledge outside the model, compile documents into portable memory entries, retrieve selected entries from flash or SSD storage, and add a residual memory signal to hidden states.

This repository implements a clean, train-free replica using `Qwen/Qwen2.5-0.5B`. The verified local experiments show that one small document cartridge can reduce perplexity on unseen manual text from 97.686 to 34.808 without extra prompt tokens.

![Architecture](../assets/architecture_flow.png)

## From arXiv:2607.07388 to Open Implementation

The public paper establishes the concept of TF-Engram, SSD-backed memory, early-exit prefetching, and gated residual injection. The public summary does not provide every implementation constant or exact gate projection. This replica therefore separates paper-level concepts from engineering decisions.

| Paper concept | Replica implementation |
|---|---|
| Train-free phrase memory | Offline residual extraction from document text |
| SSD-backed hierarchy | SQLite index + raw `float16` memmaps |
| Early-exit prefetch | Layer 18 for `r=6`, Top-K=4 experimental hook |
| Residual injection | $h'_t=h_t+g_t m_t$ |
| Gate | $g_t=\sigma(s(\mathrm{sim}(h_t,k_t)-\tau))$ |

### Doble Pasada (Self-Context)

A causal autoregressive model cannot use future tokens in the chunk while extracting a context residual in a normal forward pass. The implementation performs two passes:

1. Base pass: `H_base = final_hidden_states(chunk_ids)`.
2. Context pass: `double_ids = chunk_ids + sep_ids + chunk_ids`, then `H_ctx = H_double[-len(chunk_ids):]`.

The second copy attends to the first copy, allowing the representation to include document context while remaining compatible with a no-context inference prompt.

For an informative position:

$$
m_t = H_{ctx}[t] - H_{base}[t]
$$

$$
k_t = \frac{H_{base}[t]}{\|H_{base}[t]\|_2}
$$

The replica filtered positions with low target cross-entropy and discarded low-surprise positions. In the real manual, 969 candidate positions yielded 663 saved vectors; 31.58% was filtered as low information.

### 4-gram and 3-gram prefix deduplicación

Early versions indexed 2-grams and produced excessive collisions, including fragments such as “es de”. The replica indexes only 4-grams and 3-grams. One residual row is written once to `vectors.bin` and `keys.bin`, and both prefixes point to the same `row_id` in SQLite. This preserves the useful 4-gram preference while providing 3-gram backoff.

Lookup order is longest match: 4-token prefix, then 3-token prefix. The cosine gate decides whether to inject.

## Experimental Setup

| Component | Value |
|---|---|
| OS / architecture | macOS, Apple M1, arm64 |
| Accelerator | Apple MPS |
| Memory | 8 GB unified memory |
| Base model | `Qwen/Qwen2.5-0.5B` |
| Transformer depth | `L=24` |
| Hidden size | `d=896` |
| Generation | `do_sample=False` |
| Model mode | `eval()` and `torch.no_grad()` |

## Empirical Results

### Hook identity and intervention

The last Transformer decoder layer was intercepted. A zero residual produced exact token-ID and final-logit equality. A controlled residual changed the greedy continuation, and removing the hook restored identical output.

### Synchronous invented-fact cartridge

| Setting | Result |
|---|---|
| Base model | 0/10 invented facts |
| Sync SSD hook | 10/10 invented facts |
| Residual rows | 67 |
| Total cartridge | 253 KiB in the small experiment |

### Residual gate

$$
\mathrm{sim}_t = \cos(h_t,k_t)
$$

$$
g_t = \sigma(25(\mathrm{sim}_t-0.94))
$$

Experiment 3 used `tau=0.94` and `smoothness=25` in the original gate validation.

| Scenario | Mean cosine similarity | Mean gate | Result |
|---|---:|---:|---|
| Facts in SSD | 0.9999 | 0.8580 | 9/10 facts |
| Normal questions | 0.0000 | 0.0000 | 0% degradation |
| Forced collision | 0.4634 | 0.0384 | 0 invented-code leaks |

![Gating Validation](../assets/gating_validation.png)

The gate remains anisotropy-sensitive: final hidden states cluster at high cosine similarity for relevant content, but the sigmoid is strict enough to suppress low-similarity normal and colliding contexts.

### Early-Exit memory hierarchy

For the 104.41 MiB synthetic benchmark:

| Configuration | Accuracy | ms/token | Process RSS |
|---|---:|---:|---:|
| Base | — | 25.803 | 211.61 MiB |
| Sync SSD | 10/10 | 36.197 | 164.83 MiB |
| Early-Exit + Async | 9/10 | 39.331 | 77.91 MiB |

The Early-Exit configuration reached 51.67% cache hit rate (62 hits / 58 misses). The synthetic 104.41 MiB disk cartridge is not evidence of a Gigabyte-scale throughput crossing. At this scale, the added LM-head early-exit projection is significant relative to storage overlap.

![Memory Efficiency](../assets/memory_efficiency.png)

### Real document ingestion

A technical Markdown manual of 554 words was compiled in 8.07 seconds using only two forward passes per chunk. The fragment “La unidad Kyberos MK-IV consume 312 vatios...” changed from 97.686 to 34.808 PPL at `alpha=1.0`.

| Alpha | PPL | Hits | Mean cosine | Mean gate |
|---:|---:|---:|---:|---:|
| 0.25 | 65.695 | 11 | 0.9199 | 0.6698 |
| 0.50 | 47.043 | 11 | 0.9199 | 0.6698 |
| 0.75 | 38.331 | 11 | 0.9199 | 0.6698 |
| 1.00 | 34.808 | 11 | 0.9199 | 0.6698 |

This is a 64.4% relative PPL reduction:

$$
100(97.686-34.808)/97.686 = 64.4\%
$$

![PPL Alpha Curve](../assets/ppl_alpha_curve.png)

## Limitations

The residual rows are not language-modeling parameters and do not replace training for complex reasoning. They act as a context-like static specialization signal. Current MPS measurements include hook overhead and memory-mapped lookup overhead. The exact gate, ranking, and chunk strategy require backbone-specific calibration.

## Mobile Android Roadmap

A 4 GB Android target can use the portable cartridge without loading all vectors in Java memory:

1. Open `index.sqlite` with SQLite/Room or the Android SQLite NDK API.
2. Map `vectors.bin` and `keys.bin` directly with `mmap` or `FileChannel`.
3. Convert only indexed row slices to JNI/native floats.
4. Keep a bounded Kotlin/ C++ LRU cache near the inference runtime.
5. Run hidden-state gating in JNI/C++ or an ONNX/llama.cpp backend.

The portable format avoids Python serialization. It remains compatible with Kotlin, Swift, C++ and future llama.cpp adapters.
