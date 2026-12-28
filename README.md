# CARTUCHO-ENGRAM (Cartucho IA)

![Banner de CARTUCHO-ENGRAM](assets/hero_banner.png)

[![Release](https://img.shields.io/badge/Android%20APK-v3.10.0-00E676?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v3.10.0)
[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/)
[![PyTorch](https://img.shields.io/badge/PyTorch-2.x-EE4C2C?logo=pytorch&logoColor=white)](https://pytorch.org/)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-arXiv%3A2607.07388-00E5FF)](https://arxiv.org/abs/2607.07388)
[![Formato](https://img.shields.io/badge/Formato-.engram%20SQLite%20%2B%20float16-FFD740)](docs/TECHNICAL_REPORT.md)

**Cartucho IA** es una plataforma de inteligencia artificial **100% offline** para Android (teléfonos y tablets desde **3.7–4 GB de RAM**) y un repositorio de investigación reproducible sobre memoria externa **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).

### Lo que la hace diferente
- **Inferencia 100% real en local (sin simulaciones ni nube):** `llama.cpp` nativo C++ (`arm64-v8a` + `armeabi-v7a`) corriendo **`Qwen3.5-0.8B-Q4_K_M` (`507 MB`)** y **`Qwen3.5-2B-Q4_K_M` (`1.19 GB`)**.
- **Cadena de pensamiento real en vivo (`<think>…</think>`):** botón rápido **`Pensar / Pensar ON`** en la barra del Chat con bloque desplegable **`Razonamiento en vivo…`**, spinner y botón rojo **`Detener`**.
- **Agente Local Real (bucle de herramientas de 2 pasos):** cuando el LLM decide llamar `<device_info/>`, `<run_cmd>…</run_cmd>` o `<calc>…</calc>`, la app muestra la tarjeta separada **`Ejecutando herramienta…` / `Herramienta ejecutada`**, ejecuta la herramienta real en Android y devuelve el resultado real al LLM para que redacte su respuesta final.
- **Desarrollo web HTML/CSS/JS offline integrado:** genera páginas con aviso previo **`"Generando código HTML offline…"`**, visor **`Vista previa` ↔ `Código`** directamente dentro de la burbuja del Chat (sin popups ni cambiar de pantalla), botón **`Guardar`** (`Documents/CartuchoWeb/`) y **`Copiar`**.
- **Texto seleccionable (`SelectionContainer`):** selecciona y copia cualquier fragmento de mensajes, razonamiento, herramientas y código.
- **Memoria externa `.engram` (TF-Engram / Flash-Engram):** búsqueda local en microsegundos y pista experimental de inyección residual `h'_t = h_t + g_t · m_t`.

---

## Descarga directa (Android 7.0 – 16)

[![Descargar APK v3.10.0](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v3.10.0-D97757?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v3.10.0/app-debug.apk)

- **Enlace directo:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v3.10.0/app-debug.apk>
- **Release:** [Cartucho IA v3.10.0 — Cadena de Pensamiento Real + Agente Tool-Use + Visor HTML Inline](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v3.10.0)
- **Página web de descarga:** <https://kevinmm44z.github.io/cartucho-ia/> (`docs/index.html`)
- **Compatibilidad:** Android 7.0 – 16 (`arm64-v8a` + `armeabi-v7a`, edge-to-edge y páginas de 16 KB).
- **Experimento Android 4.x (API 14–20):** [`legacy-android4/README.md`](legacy-android4/README.md).
- *Nota:* El APK está firmado con la clave de depuración; Android pedirá permiso para **"Instalar apps desconocidas"**.

---

## Capturas reales y guía paso a paso (Android 15 físico, `TCL 9185W`, `3.75 GB` RAM)

### 1. Elegir modelo local (Texto o Imagen)
Toca el nombre del modelo arriba o el botón **`+`** para cambiar entre **`Qwen3.5-0.8B-Q4_K_M` (`507 MB`)**, **`Qwen3.5-2B-Q4_K_M` (`1.19 GB`)** y **`Stable Diffusion 1.5 (Q4_0)`** (`1.46 GB`).

| Selector unificado de modelos | Chat limpio con `Qwen3.5-0.8B-Q4_K_M` |
| :---: | :---: |
| <img src="docs/screenshots/01_selector_modelos.png" width="280" alt="Selector unificado de modelos" /> | <img src="docs/screenshots/02_chat_inicio.png" width="280" alt="Chat inicial con Qwen3.5-0.8B" /> |

### 2. Activar la cadena de pensamiento real en vivo (`Pensar ON`)
Pulsa **`Pensar`** en la esquina superior derecha del Chat para activar el razonamiento nativo `<think>…</think>` de `Qwen3.5` (corregido en C++ con `llama_token_to_piece(..., special = true)`). Verás el pensamiento real del modelo token por token antes de su respuesta final.

| Razonamiento `<think>` en tiempo real | Resultado limpio con `ThinkingGuard` + Unicode (`F = m · a`) |
| :---: | :---: |
| <img src="docs/screenshots/08_pensar_en_vivo.png" width="280" alt="Razonamiento en vivo Qwen3.5-0.8B" /> | <img src="docs/screenshots/13_v394_THINKING_GUARD_CLEAN.png" width="280" alt="Razonamiento finalizado y fórmula Unicode limpia" /> |

### 3. Agente Local Real: herramientas Android, diagnóstico, notas y calculadora
En el modo Agente, el LLM tiene acceso real a herramientas locales seguras dentro de un sandbox Android (sin root y sin internet). Cada ejecución se separa visualmente en la tarjeta **`Ejecutando herramienta…` / `Herramienta ejecutada`** para nunca confundirla con la respuesta final del modelo.

| Diagnóstico real del dispositivo y RAM | Comando Android (`df -h` · `106 ms`) |
| :---: | :---: |
| <img src="docs/screenshots/03_diagnostico_dispositivo.png" width="280" alt="Diagnóstico real del dispositivo" /> | <img src="docs/screenshots/05_comando_df.png" width="280" alt="Salida real de df -h" /> |

| Notas locales persistentes offline | Catálogo de comandos (`help`) |
| :---: | :---: |
| <img src="docs/screenshots/04_calculadora_notas.png" width="280" alt="Notas locales persistentes" /> | <img src="docs/screenshots/06_comandos_help.png" width="280" alt="Catálogo completo de comandos" /> |

### 4. Creación de páginas web HTML/CSS/JS con visor offline integrado
Pide *"crea una página web html con tema oscuro y un botón"*. El bloque `HTML` incluye **`Vista previa`** (toggle inline **`Vista previa` ↔ `Código`** dentro de la misma burbuja), **`Guardar`** (exporta a `Documents/CartuchoWeb/`) y **`Copiar`**.

| Código HTML generado en local | Vista previa offline (`WebView` aislado) |
| :---: | :---: |
| <img src="docs/screenshots/10_html_codigo.png" width="280" alt="Código HTML generado offline" /> | <img src="docs/screenshots/11_html_vista_previa.png" width="280" alt="Vista previa offline HTML" /> |

---

## Catálogo completo de herramientas y comandos Android (`AndroidAgentTools.kt`)

El backend de ejecución corre **sin root** y protegido contra inyección de shell (`;`, `&&`, `||`, `|`, `` ` ``, `$(`, `>`, `<`, `su`, `sudo`, `chmod`, `chown`), *path traversal* (`..`) y escritura fuera de `agent_workspace/` (timeout `4 s`, salida truncada a `3,500 chars`).

| Herramienta / Comando | Alias | Función real |
|---|---|---|
| `device` | `dispositivo`, `info` | Modelo, Android/API, CPU, ABI, pantalla, batería, temperatura, RAM, disco y archivos |
| `storage` | `almacenamiento`, `disco` | Espacio usado/libre, RAM, lista de modelos LLM/imagen, cartuchos `.engram` y webs |
| `sysinfo` | `sistema` | Compilación Android, parche de seguridad, hardware, board, ABI y tiempo encendido |
| `network` | `red` | Estado de conectividad offline (`Wi-Fi`, datos móviles o sin conexión) |
| `ram` / `battery` / `time` | `memoria`, `bateria`, `fecha` | RAM libre en MB, nivel/temperatura de batería y fecha/hora local |
| `models` / `cartridges` / `web` | `modelos`, `cartuchos`, `paginas` | Inventario local de `.gguf`, `.engram` y páginas `.html` guardadas |
| `calc <expr>` | — | Calculadora exacta recursiva (`+`, `-`, `*`, `/`, `%`, `^`, `()`, `sqrt`, `sin`, `cos`, `tan`, `abs`, `pi`) |
| `nota <texto>` / `notas` | `note`, `notes`, `borrar notas` | Notas rápidas persistentes en `agent_workspace/notas.txt` |
| `help` | `ayuda`, `comandos` | Muestra la guía completa de comandos |

**Comandos Android / Linux permitidos en el sandbox:**
- **Sistema:** `uname`, `getprop`, `id`, `whoami`, `date`, `uptime`, `arch`, `nproc`, `printenv`, `env`
- **Memoria, disco y procesos:** `df`, `free`, `ps`, `cat /proc/meminfo`, `cat /proc/cpuinfo`, `cat /proc/version`
- **Archivos (`agent_workspace/`):** `pwd`, `ls`, `du`, `stat`, `cat`, `head`, `tail`, `wc`, `grep`, `find`, `mkdir`, `touch`, `echo`, `cp`, `mv`, `rm`

**Etiquetas del bucle real de 2 pasos (`AgentRouter.kt`):**
- `<device_info/>` → obtiene telemetría real del dispositivo y la devuelve al LLM.
- `<run_cmd>comando</run_cmd>` → ejecuta un comando permitido y devuelve la salida real al LLM.
- `<calc>expresión</calc>` → evalúa matemáticas exactas (ignora placeholders sin dígitos) y devuelve el resultado real al LLM.
- `<generate_image>prompt</generate_image>` → ejecuta generación local de imagen con `libsd_cli.so`.

---

## Comparación real en dispositivo: `Qwen3.5-0.8B` vs `Qwen3.5-2B` (+ limitaciones honestas)

Pruebas reales ejecutadas en la misma tablet Android 15 (`TCL 9185W`, `3.75 GB` RAM, `Pensar ON` + `ThinkingGuard` + cartucho **TF-Engram STEM**):

| Prueba real | `Qwen3.5-0.8B-Q4_K_M` (`507 MB`) | `Qwen3.5-2B-Q4_K_M` (`1.19 GB`) |
|---|---|---|
| **Segunda Ley de Newton** | Correcta (`F = m · a`, `Razonamiento 563 chars`) | Correcta y más precisa en redacción |
| **Balanceo químico (`C₃H₈ + O₂ → CO₂ + H₂O`)** | **Exacta:** `C₃H₈ + 5O₂ → 3CO₂ + 4H₂O` (contó `C=3, H=8` en `<think>`) | Exacta y más rápida en español |
| **Integral (`∫ (3x² + 2x) dx`)** | Resultado **`x³ + x²`** correcto (olvidó `+ C` y copió un ejemplo `<calc>` literal del prompt) | Razona en español limpio e identifica pasos correctamente |
| **Ecuación cuadrática (`x² - 5x + 6 = 0`)** | Tiende a dudar en `<think>` si no usa `<solve>` | **Excelente:** factorizó `(x-3)(x-2) = 0 → x=3, x=2` directo en español dentro de `<think>` |
| **Idioma de `<think>`** | Frecuentemente piensa en inglés y traduce | Piensa directamente en español |
| **Riesgo de bucles / alucinaciones** | Mayor en problemas de varios pasos (mitigado por `ThinkingGuard`) | Mucho menor; elige la herramienta correcta (`<solve>`) |
| **Velocidad / RAM** | Muy rápido y ligero (`~730 MB` PSS) | Más lento en CPU (`~1.35 GB` PSS, cabe bien en `3.75 GB` RAM) |

### ¿Qué aporta exactamente el cartucho TF-Engram (y qué NO hace)?
- **Qué SÍ hace:** almacena **conocimiento y fórmulas exactas** (Matemáticas, Física, Química, Cálculo, Integrales, Balanceo químico, comandos Android) fuera de los pesos del modelo (`0` pesos reentrenados). En la pista residual (`v1`), la memoria se inyecta con **0 tokens extra de texto documental** en el prompt (`h'_t = h_t + g_t · m_t`); en Android (`Flash-Engram`), recupera hechos verificados en microsegundos y los combina con herramientas exactas (`StemSolverEngine.kt`).
- **Qué NO hace:** un cartucho **no aumenta la capacidad de razonamiento ni el tamaño de parámetros** del modelo. Si un modelo `0.8B` no comprende un problema de varios pasos, el cartucho le entrega la fórmula correcta y las herramientas exactas (`<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<calc>`), pero no sustituye el razonamiento de un modelo más grande (`2B+`).

| Balanceo químico exacto (`0.8B`) | Razonamiento en español (`2B`) |
| :---: | :---: |
| <img src="docs/screenshots/14_v3100_CHEM_BALANCE.png" width="280" alt="Balanceo químico exacto C3H8 + 5O2 -> 3CO2 + 4H2O" /> | <img src="docs/screenshots/16_v3100_QUADRATIC_2B.png" width="280" alt="Razonamiento cuadrático en español con Qwen3.5-2B" /> |

---

## Qué es TF-Engram y arquitectura modular `cartucho/` (v2.0)

CARTUCHO-ENGRAM replica y extiende **TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)):

- **Flash-Engram (búsqueda rápida en microsegundos):** recupera conocimiento estructurado desde `facts.txt` en el cartucho `.engram` sin depender de internet.
- **Inyección residual (línea experimental original):** $h'_t = h_t + g_t \cdot m_t$, con compuerta coseno $g_t = \sigma(s(\mathrm{sim}(h_t, k_t) - \tau))$.

```text
manual.engram/
├── manifest.json     # metadatos, versión, modelo y dimensión
├── index.sqlite      # índice de prefijos/registros
├── vectors.bin       # vectores planos float16/int8 para mmap
├── keys.bin          # llaves normalizadas para similitud coseno
└── facts.txt         # conocimiento textual estructurado para Flash-Engram
```

### Quickstart Python y Benchmarks (`Apple M1, CPU`)

```bash
python3 -m venv venv && source venv/bin/activate
python -m pip install -e .
PYTHONPATH=. pytest -v
PYTHONPATH=. python benchmarks/run_full_benchmarks.py
```

| Experimento | Resultado medido |
|---|---|
| **Compuerta residual (seguridad)** | Hechos guardados: `9/10` aciertos (`g_t = 0.858`); preguntas normales: `g_t = 0.000` (`0%` degradación); colisión forzada: `0` fugas. |
| **Exp 1 & 4 — Lector Neural Multi-Rama (`d=512, 896, 1024`)** | `0` reconstrucciones del cartucho; `64k–107k` params; MSE reducido en las 3 arquitecturas (`76–854 ms`). |
| **Exp 2 — RAG léxico vs. CARTUCHO Híbrido (505 registros)** | `lexical` Recall@3 = `0.75`; `hybrid` Recall@3 = **`1.0`**, MRR = **`0.875`**, P50 = `2.39 ms`, P95 = `2.52 ms`. |
| **Exp 3 — Escalado SSD (`2k float16` vs `10k int8`)** | Ingesta batch hasta **`4,369 reg/s`**; `10k int8` en `22.24 MB`, lookup **P50 = `0.001 ms` / P95 = `0.007 ms`**. |
| **Exp 5 — Memoria Dinámica** | **`10/10`** actualizaciones correctas, **`0`** fugas de borrados, **`25/25`** retención, `integrity_ok=True`. |

---

## Compilar la app Android desde código fuente

```bash
cd android-app
./gradlew testDebugUnitTest assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Archivos principales
- `android-app/app/src/main/cpp/llama_engine.cpp` — Motor nativo `llama.cpp` con decodificación de tokens especiales `<think>` / `</think>`.
- `android-app/app/src/main/java/com/cartuchoengram/MainActivity.kt` — Chat, botón rápido `Pensar ON`, bucle agéntico de 2 pasos y tarjetas separadas (`Razonamiento` / `Herramienta ejecutada` / respuesta final).
- `android-app/app/src/main/java/com/cartuchoengram/AndroidAgentTools.kt` — Diagnóstico Android, sandbox seguro, calculadora recursiva, notas persistentes y guardado de webs `.html`.
- `android-app/app/src/main/java/com/cartuchoengram/AgentRouter.kt` — Detección y parseo de etiquetas `<device_info/>`, `<run_cmd>`, `<calc>` y `<generate_image>`.
- `android-app/app/src/main/java/com/cartuchoengram/MarkdownText.kt` — Renderizado Markdown, `SelectionContainer` y visor HTML/SVG inline sin internet.
- `android-app/app/src/main/java/com/cartuchoengram/PromptBuilder.kt` — ChatML compacto para contexto móvil de 1024 tokens y apertura explícita de `<think>\n`.
- `android-app/app/src/main/assets/cartridges/kyberos_manual.engram/facts.txt` — Cartucho precargado con la guía completa del Agente y comandos.

---

## Informe técnico y licencia

- 📄 [Informe científico completo](docs/TECHNICAL_REPORT.md)
- 📄 [Especificación TF-Engram](SPEC_TF_ENGRAM.md)
- 📄 [Licencia MIT](LICENSE)

*Honestidad científica:* todas las capturas y cifras provienen de ejecuciones reales en Apple M1 y en la tablet física Android 15 (`TCL 9185W`). El rendimiento y la calidad de razonamiento dependen del modelo, cuantización y hardware.
