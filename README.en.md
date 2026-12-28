# Cartucho IA — Offline Local AI + Pure Agent + TF-Engram

**Language:** [Español](README.md) | **English**

[![Release](https://img.shields.io/badge/Android%20APK-v4.9.0-00E676?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.9.0)
[![Tests](https://img.shields.io/badge/Unit%20Tests-94%20passed%20%7C%200%20failed-00E5FF)](#automated-unit-tests-94-tests)
[![License](https://img.shields.io/badge/License-MIT-00E676)](LICENSE)

<p align="center">
  <img src="docs/screenshots/eval_v5/demo_preview.gif" width="680" alt="Cartucho IA demo: giant system prompt problem, autonomous 3/3 STEM agent, Hugging Face GGUF search & 10 languages" />
</p>

> **10 Languages Built-In (instant switch, no restart):** Español · English · Português · Français · Deutsch · Italiano · 中文 · 日本語 · العربية · हिन्दी

**Cartucho IA** is an open-source research project exploring **how to give small on-device LLMs more knowledge and exact capabilities** (100% offline on Android 7–16, zero cloud servers) using **portable external `.engram` memory cartridges** and **pure agent tool-calling**.

> **Preloaded STEM cartridge included (`kyberos_manual.engram`):** covers **Mathematics, Calculus, Physics, Chemistry, Biology, History, Geography, Computer Science, and Android commands** out of the box.

## Why `.engram` Cartridges Instead of a Giant System Prompt?

A compact mobile LLM (`Qwen3.5-0.8B`, `508 MB`) has a short context window (`ctx=1024`) and limited weight capacity:
- **Wastes tokens & slows inference** on every turn when stuffed into a static prompt.
- **Saturates attention**, making tiny models forget rules or hallucinate.
- **Does not scale** across full manuals or multiple knowledge domains.

With **`.engram` / TF-Engram**, knowledge lives on device Flash storage, only relevant snippets are retrieved in microseconds (`Flash-Engram`), and exact calculations are delegated autonomously by the LLM to `<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>`, and `<run_cmd>`.

---

## Direct Download (Android 7.0 – 16)

- **Latest Release:** [Cartucho IA v4.9.0](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.9.0)
- **Direct APK:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v4.9.0/app-debug.apk>
- **Landing Page:** <https://kevinmm44z.github.io/cartucho-ia/>
- **Full Real Hardware Video (`5m 24s`, `2.4 MB`):** [cartucho_ia_flujo_completo_v481.mp4](docs/screenshots/eval_v5/cartucho_ia_flujo_completo_v481.mp4)

## Verified Real Hardware Results (Android 15 · `TCL 9185W` · `3.75 GB` RAM)

| GGUF Model | Size | Real RAM (`PSS`) | Notes |
|---|---:|---:|---|
| **`Qwen3.5-2B-Q4_K_M`** (`unsloth`) | `1,221 MB` | `1,538 MB` | Strongest reasoning on 4 GB RAM. |
| **`Qwen3.5-2B-Heretic.i1-Q4_K_M`** | `1,227 MB` | `~1,520 MB` | Uncensored (`Heretic`), coherent Spanish. |
| **`Dolphin3.0-Llama3.2-1B-Q4_K_M`** | `770 MB` | `1,071 MB` | Lightweight uncensored daily driver. |
| **`Qwen3.5-0.8B-Q4_K_M`** | `508 MB` | `~730 MB` | Pure 3/3 autonomous STEM tool-calling (`<solve>`, `<calc>`, `<balance>`). |
| **`Huihui-Qwen3.5-2B-abliterated`** *(discarded)* | `1,212 MB` | `1,526 MB` | Multilingual gibberish in `<think>` on `llama.cpp`. |

See [BENCHMARKS.md](BENCHMARKS.md), [ROADMAP.md](ROADMAP.md), and [CONTRIBUTING.md](CONTRIBUTING.md).

## Automated Unit Tests (`94` Tests)

Run with `./gradlew testDebugUnitTest assembleDebug --no-daemon` inside `android-app/`: **94 passed, 0 failed**.

## Credits & Research References

- **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)) — external semantic memory, GPU–DRAM–SSD hierarchy, residual injection `h'_t = h_t + g_t · m_t`.
- **XMemTransfer** ([OLAResearch/XMemTransfer](https://github.com/OLAResearch/XMemTransfer)) — cross-model memory transfer and target-side readers.
- **DeepSeek Engram** ([deepseek-ai/Engram](https://github.com/deepseek-ai/Engram)) — conditional memory & scalable lookup.
- **llama.cpp** ([ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp)) & **stable-diffusion.cpp** ([leejet/stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp)).
- **Hugging Face Hub API** & open GGUF model authors (`Unsloth`, `Qwen`, `mradermacher`, `bartowski`).

## License
[MIT](LICENSE)
