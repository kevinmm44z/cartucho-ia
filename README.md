# Engram IA — IA Local Offline + Agente Puro + TF-Engram

**Idioma:** **Español** | [English](README.en.md)

[![Release](https://img.shields.io/badge/Android%20APK-v5.0.0-D97757?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v5.0.0)
[![Tests](https://img.shields.io/badge/Unit%20Tests-94%20passed%20%7C%200%20failed-00E5FF)](#pruebas-automatizadas-reales-94-tests)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)

<p align="center">
  <img src="docs/screenshots/eval_v5/demo_preview.gif" width="680" alt="Demostración de Cartucho IA: problema del system prompt gigante, 3/3 STEM autónomo y 10 idiomas" />
</p>

> **10 idiomas integrados (cambio instantáneo sin reiniciar):** Español · English · Português · Français · Deutsch · Italiano · 中文 · 日本語 · العربية · हिन्दी

> Documentación extra: [**Benchmarks reales**](BENCHMARKS.md) · [**Roadmap**](ROADMAP.md) · [**Cómo contribuir**](CONTRIBUTING.md)

**Cartucho IA** es un proyecto abierto que investiga **cómo darle más conocimiento y capacidad a una IA pequeña que corre 100% en local en un teléfono** (sin internet ni servidores), mediante **cartuchos de memoria externa (`.engram`)** y herramientas exactas que el propio modelo aprende a invocar en modo agente.

> **Ya viene incluido el cartucho STEM predeterminado (`kyberos_manual.engram`)** con conocimientos verificados de **Matemáticas, Cálculo, Física, Química, Biología, Historia, Geografía, Informática y comandos Android** — listo para usarse apenas descargas o importas tu modelo `.gguf`.

## ¿Por qué usar cartuchos en lugar de un *system prompt* gigante?

Un modelo móvil pequeño (por ejemplo `Qwen3.5-0.8B`, `508 MB`) tiene una ventana de contexto corta (`1024` tokens) y poca capacidad en sus pesos. Meter toda la documentación, fórmulas y reglas en un *system prompt* estático tiene problemas graves:
- **Desperdicia tokens y hace más lenta la inferencia** en cada pregunta.
- **Satura la atención** del modelo pequeño y hace que olvide instrucciones o alucine.
- **No escala** cuando quieres guardar manuales completos o múltiples áreas (Matemáticas, Física, Química, Biología, comandos Android).

### Cómo lo logra Cartucho IA (`.engram` / TF-Engram)
1. **Conocimiento fuera de los pesos del modelo:** el archivo `.engram` vive en almacenamiento interno del teléfono (SSD/flash) y se actualiza sin reentrenar la red neuronal.
2. **Recuperación selectiva en microsegundos (`Flash-Engram`):** solo inyecta los fragmentos relevantes para la pregunta actual, manteniendo el contexto limpio y rápido.
3. **Pista experimental de inyección residual (`TF-Engram`, [arXiv:2607.07388](https://arxiv.org/abs/2607.07388)):** suma vectores residuales $m_t = h_{ctx}[t] - h_{base}[t]$ controlados por una compuerta coseno ($h'_t = h_t + g_t \cdot m_t$), añadiendo memoria con **0 tokens extra de texto documental** dentro del prompt.
4. **Agente puro con herramientas exactas:** con demostraciones breves *few-shot* en ChatML, incluso un modelo de `0.8B` aprende a delegar cuentas y consultas reales a `<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>` y `<run_cmd>` en lugar de equivocarse en aritmética mental.

---

> **100% honestidad científica:** todas las capturas y cifras de este README fueron obtenidas en vivo en una tablet física **Android 15 (`TCL 9185W / Diana_TMO`, `3.75 GB` RAM, 8 núcleos `arm64-v8a`)**. Se retiraron las capturas anteriores y solo se conservan las capturas nuevas verificadas de esta corrida.

---

## Descarga directa (Android 7.0 – 16)

[![Descargar APK v5.0.0](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v5.0.0-D97757?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v5.0.0/app-debug.apk)

- **Release:** [Engram IA v5.0.0 — Nuevo Logo D (Capas `.engram`) + Onboarding minimalista + Modo Retro `34 s` en Android 7.1.1](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v5.0.0)
- **Enlace directo APK:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v5.0.0/app-debug.apk>
- **Página de descarga:** <https://kevinmm44z.github.io/cartucho-ia/>
- **Videos reales grabados en tablet Android 15 (sin modelos precargados):**
  - [**▶ VIDEO COMPLETO (`5m 27s`, `2.5 MB`): Splash → Términos STEM → Descarga real Heretic → Paso 3 Imágenes Beta (`Omitir` arriba) → Cargando motor → Chat en vivo**](docs/screenshots/eval_v5/cartucho_ia_flujo_completo_v481.mp4)
  - [**▶ Descarga real Heretic Parte 1 (`0% → 31%`, `11 MB`)**](docs/screenshots/eval_v5/heretic_full_real_0_to_100.mp4)
  - [**▶ Descarga real Heretic Parte 2 (`90% → 100% → Paso 3 Imágenes Beta`, `3.5 MB`)**](docs/screenshots/eval_v5/heretic_finish_to_paso3.mp4)

---

## Guía paso a paso desde el primer arranque (`v4.8.1`, video + capturas reales)

### Paso 1 → Paso 2 (descarga real 0%→100%) → Paso 3 (Imágenes Beta + `Omitir` arriba + `Comenzar`)

| 1. Bienvenida y cartucho STEM | 2. Descarga real Heretic (`0%→100%`) | 3. Imágenes Beta + `Omitir` arriba |
| :---: | :---: | :---: |
| <img src="docs/screenshots/eval_v5/v500_step1_engram_ia.png" width="240" alt="Engram IA v5.0.0 bienvenida minimalista con Logo D" /> | <img src="docs/screenshots/eval_v5/step2b_descargando_modelo.png" width="240" alt="Paso 2: Tarjeta dedicada de descarga en progreso" /> | <img src="docs/screenshots/eval_v5/step3_omitir_visible.png" width="240" alt="Paso 3: Imágenes Beta con botón Omitir arriba a la derecha" /> |

| 2a. Elige tu modelo (Normal / Sin censura) | Video real grabado en tablet (`27 s`, `1.5 MB`) |
| :---: | :---: |
| <img src="docs/screenshots/eval_v5/step2_elegir_modelo.png" width="240" alt="Paso 2a: Selección inicial de modelos" /> | [**▶ Ver `onboarding_v480.mp4`**](docs/screenshots/eval_v5/onboarding_v480.mp4)<br/>*(Splash → Paso 1 → Paso 2 → LLM detectado → Paso 3 Imágenes Beta → Descarga live SD-Turbo)* |

### Buscador real de modelos GGUF en Hugging Face + niveles de razonamiento

| 4. Botón `+` expandido + **Logo Hugging Face** | 5. Búsqueda en vivo en Hugging Face | 6. Archivos `.gguf` listos para bajar |
| :---: | :---: | :---: |
| <img src="docs/screenshots/eval_v5/09_plus_selector_sheet.png" width="240" alt="Selector de modelos con logo de Hugging Face y niveles de razonamiento" /> | <img src="docs/screenshots/eval_v5/10_hf_search_repos.png" width="240" alt="Resultados en vivo de Hugging Face GGUF" /> | <img src="docs/screenshots/eval_v5/11_hf_search_files.png" width="240" alt="Lista de archivos GGUF descargables con tamaño en MB" /> |

### 3/3 STEM autónomo en una misma conversación (`Qwen3.5-0.8B-Q4_K_M`, `508 MB`, sin atajos)

| Matemáticas: `<solve>x^2-5x+6=0</solve>` → `3, 2` | Física: `<calc>0.5*10*4^2</calc>` → `80` | Química: `<balance>` → `C₃H₈ + 5 O₂ → 3 CO₂ + 4 H₂O` |
| :---: | :---: | :---: |
| <img src="docs/screenshots/eval_v5/08_08b_mate_quad.png" width="240" alt="Qwen3.5-0.8B resolviendo ecuación cuadrática completa con solve" /> | <img src="docs/screenshots/eval_v5/06_08b_fisica_ec.png" width="240" alt="Qwen3.5-0.8B calculando energía cinética completa con calc" /> | <img src="docs/screenshots/eval_v5/07_08b_quimica_bal.png" width="240" alt="Qwen3.5-0.8B balanceando propano completo con balance" /> |

### Aritmética natural y modelos sin censura probados

| `0.8B` llamando `<calc>sqrt(169)</calc>` (`13` exacto) | `Dolphin3.0-Llama3.2-1B` sin censura (`1,071 MB` PSS) | `Qwen3.5-2B-Heretic` sin censura (español coherente) |
| :---: | :---: | :---: |
| <img src="docs/screenshots/eval_v5/05_08b_fewshot_rais.png" width="240" alt="Qwen3.5-0.8B llamando calc sqrt(169) sin teclado" /> | <img src="docs/screenshots/eval_v5/03_dolphin30_smoke.png" width="240" alt="Prueba Dolphin3.0 en español" /> | <img src="docs/screenshots/eval_v5/smoke_heretic.png" width="240" alt="Prueba Qwen3.5-2B-Heretic en español" /> |

---

## Resultados reales de modelos probados en hardware físico

| Modelo GGUF | Tamaño | RAM real (`PSS`) | Español | Hallazgo honesto en tablet |
|---|---:|---:|---|---|
| **`Qwen3.5-2B-Q4_K_M`** (`unsloth`) | `1,221 MB` | `1,538 MB` | Excelente | Mejor opción general: razona en español en `<think>` y resuelve ecuaciones/biología/química con mayor consistencia. |
| **`Qwen3.5-2B-Heretic.i1-Q4_K_M`** | `1,227 MB` | `~1,520 MB` | **Muy bueno** | Sin censura y coherente (técnica *Heretic*). En `Pensar OFF` tiende a calcular mentalmente (~50–59 s/turno) sin llamar `<calc>`. |
| **`Dolphin3.0-Llama3.2-1B-Q4_K_M`** | `770 MB` | **`1,071 MB`** | **Bueno** | Entrenado sin censura (sin *abliteration* rota), rápido y ligero en 4 GB RAM. |
| **`Qwen3.5-0.8B-Q4_K_M`** | `508 MB` | `~730 MB` | Bueno | Con *few-shot* ChatML (`v4.6.0`), **invoca autónomamente `<calc>`, `<balance>` y `<solve>` en la misma conversación**: `x²-5x+6=0 → x₁=3, x₂=2`; energía cinética `10 kg, 4 m/s → 80 J`; propano `C₃H₈ + 5 O₂ → 3 CO₂ + 4 H₂O`; `3 por 12 menos 7 → 29`; `raiz de 169 → 13`. |
| **`Huihui-Qwen3.5-2B-abliterated`** *(descartado)* | `1,212 MB` | `1,526 MB` | **Roto** | Generó tokens incoherentes multilingües dentro de `<think>` con `llama.cpp`; reemplazado por **Heretic** y **Dolphin 3.0**. |

---

## Arquitectura modular (`Intelligence` · `Memory` · `Storage`)

```mermaid
flowchart LR
    U["Usuario (Android 7–16 · 100% Offline)"] --> I["Intelligence Engine\nllama.cpp (Qwen3.5 / Heretic / Dolphin)"]
    I <--> A["Agente Local Puro\n<calc> · <balance> · <solve> · <device_info/> · <run_cmd>"]
    I <--> M["Memory Engine (.engram)\nFlash-Engram + TF-Engram residual"]
    M <--> S["Storage Engine\nRAM (LRU Cache) ↔ Flash/SSD (mmap)"]
    I -.-> SD["Imágenes Offline (Beta)\nstable-diffusion.cpp (sd-cli)"]
```

---

## Cambios técnicos reales implementados (`v4.5 – v4.8.1`)

1. **Tutorial guiado de 3 pasos + descarga real (`TermsScreen.kt`, `ImageBetaSetupScreen.kt`, `MainActivity.kt`):** bienvenida STEM actualizada, selector inicial (**Normal / Sin censura / Razona**), tarjeta dedicada de descarga con barra de progreso en vivo, detección automática de LLM, pantalla dedicada **Imágenes Beta**, botón **`Omitir` siempre visible arriba a la derecha** y botón cálido **`Comenzar`**.
2. **Buscador de modelos GGUF en Hugging Face (`HuggingFaceSearchDialog.kt`, `HuggingFaceLogo.kt`, `ModelDownloadManager.kt`):** integrado al botón **`+`** y a la biblioteca de modelos (estilo PocketPal AI). Busca repos reales (`huggingface.co/api/models`), lista archivos `.gguf` con tamaño exacto en MB (destacando `Q4_K_M`/`Q4_K_S`), descarga con barra de progreso, verifica cabecera `GGUF` e importa automáticamente.
3. **Niveles de razonamiento y etiquetas claras (`ModelsSelectorSheet.kt`, `MainActivity.kt`):** cada modelo muestra si es **Normal**, **Sin censura** (`Heretic`, `Dolphin 3.0`) o **Rápido**, y su nivel de **Razonamiento (`Alto / Medio / Básico`)**.
4. **Respuestas completas sin recortes (`EngineSettings.kt`, `MainActivity.kt`, `FirstRunManager.kt`):** `maxTokens = 512` por defecto y `temperature = 0.1f` en el seguimiento tras herramientas para respuestas exactas y sin cortes.
5. **Respuesta garantizada después de herramientas (`MainActivity.kt`):** si tras ejecutar `<calc>` u otra herramienta el LLM devuelve vacío o repite la etiqueta, la app añade el resultado real exacto para no dejar nunca solo la tarjeta `Herramienta ejecutada`.
6. **Compactación automática de contexto (`PromptBuilder.kt`):** elimina `<think>` y `<tool_trace>` viejos y aplica ventana deslizante (`maxHistoryChars = 900`) para soportar **20+ preguntas seguidas en la misma conversación** sin reiniciar ni desbordar `ctx=1024`.
7. **Eliminación de fugas `/no_think`:** el motor ya cierra `<think>\n\n</think>\n\n` internamente sin contaminar el mensaje del usuario ni las etiquetas `<calc>`.
8. **Soporte natural dentro de `evalMath()` (`AndroidAgentTools.kt`):** normaliza porcentajes (`15% de 240`), raíces (`raiz cuadrada de 169`), operadores Unicode (`×`, `÷`, `−`, `²`, `³`) y funciones científicas (`ln`, `log`, `sqrt`, `sin`, `cos`, `tan`, `abs`, `round`, `pi`).
9. **Cadena de pensamiento real (`llama_engine.cpp`) + `ThinkingGuard.kt`:** `llama_token_to_piece(..., special = true)` expone `<think>`/`</think>` en vivo; `ThinkingGuard` detiene bucles de duda/alucinación y exceso de longitud.
10. **Visor HTML/SVG inline + `SelectionContainer` + LaTeX→Unicode (`MarkdownText.kt`):** vista previa offline dentro de la misma burbuja, texto seleccionable y limpieza de símbolos `$$`, `\div`, `\times`, `\,`.

---

## Pruebas automatizadas reales (`94` unit tests, `0` fallos)

Ejecutadas con `./gradlew testDebugUnitTest assembleDebug --no-daemon`:

| Suite | Tests | Fallos |
|---|---:|---:|
| `StemSolverEngineTest` (balanceo Gauss-Jordan, ecuaciones, derivadas, integrales) | **32** | 0 |
| `AndroidAgentToolsTest` (calculadora Unicode/científica, porcentajes, errores) | **26** | 0 |
| `AgentRouterTest` (etiquetas `<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`) | **15** | 0 |
| `ChatViewModelTest` (ChatML, compactación, validación `.engram`) | **8** | 0 |
| `ThinkingGuardTest` (anti-bucles y anti-alucinación en `<think>`) | **8** | 0 |
| `CodePatchEngineTest` | **3** | 0 |
| `EngramManifestTest` | **2** | 0 |
| **TOTAL** | **94** | **0** |

---

## Compilar desde código fuente

```bash
git clone https://github.com/kevinmm44z/cartucho-ia.git
cd cartucho-ia/android-app
./gradlew testDebugUnitTest assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Créditos, papers y proyectos open-source

**Cartucho IA** nace apoyándose y dando crédito explícito a investigaciones y proyectos abiertos de la comunidad:

| Trabajo / Proyecto | Enlace | Aporte aprovechado / referencia |
|---|---|---|
| **TF-Engram** *(paper base)* | [arXiv:2607.07388](https://arxiv.org/abs/2607.07388) | Memoria semántica externa, jerarquía GPU–DRAM–SSD y dirección experimental de inyección residual `h'_t = h_t + g_t · m_t`. |
| **XMemTransfer** | [OLAResearch/XMemTransfer](https://github.com/OLAResearch/XMemTransfer) · [Web](https://www.olaresearch.org/XMemTransfer/) | Transferencia de memoria externa entre modelos distintos (*target-side readers* independientes del tokenizador). |
| **DeepSeek Engram** | [deepseek-ai/Engram](https://github.com/deepseek-ai/Engram) | Memoria condicional y mecanismos de *lookup* escalable fuera de los pesos. |
| **llama.cpp** | [ggml-org/llama.cpp](https://github.com/ggml-org/llama.cpp) | Motor nativo C++ de inferencia local cuantizada (`GGUF`, `mmap`, NEON/arm64). |
| **stable-diffusion.cpp** | [leejet/stable-diffusion.cpp](https://github.com/leejet/stable-diffusion.cpp) | Binario local `sd-cli` para generación de imágenes offline (Beta). |
| **Modelos abiertos** | [Qwen3.5 (Unsloth/Qwen)](https://huggingface.co/unsloth) · [Heretic (mradermacher)](https://huggingface.co/mradermacher/Qwen3.5-2B-Uncensored-Heretic-Peymandc-i1-GGUF) · [Dolphin 3.0 (bartowski)](https://huggingface.co/bartowski/Dolphin3.0-Llama3.2-1B-GGUF) | Pesos GGUF locales verificados en hardware real (Android 15, 3.75 GB RAM). |
| **Hugging Face Hub API** | [huggingface.co](https://huggingface.co/models?library=gguf) | Búsqueda y descarga directa de modelos GGUF desde la app. |

> **Nota de honestidad científica:** TF-Engram, XMemTransfer y DeepSeek Engram son líneas de investigación distintas; Cartucho IA cita cada una por separado y no presenta como propio trabajo previo de terceros ni afirma resultados que no estén medidos en dispositivo real.

## Cómo citar

```bibtex
@software{cartucho_ia_2026,
  author  = {kevinmm44z},
  title   = {Cartucho IA: Offline Local AI with Portable External .engram Memory},
  year    = {2026},
  url     = {https://github.com/kevinmm44z/cartucho-ia},
  version = {4.8.1}
}
```

## Licencia
[MIT](LICENSE) · Paper base: **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).
