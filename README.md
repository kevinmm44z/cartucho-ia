# CARTUCHO-ENGRAM (Cartucho IA)

![Banner de CARTUCHO-ENGRAM](assets/hero_banner.png)

[![Release](https://img.shields.io/badge/Android%20APK-v3.7.0-00E676?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v3.7.0)
[![Python](https://img.shields.io/badge/Python-3.10%2B-3776AB?logo=python&logoColor=white)](https://www.python.org/)
[![PyTorch](https://img.shields.io/badge/PyTorch-2.x-EE4C2C?logo=pytorch&logoColor=white)](https://pytorch.org/)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-arXiv%3A2607.07388-00E5FF)](https://arxiv.org/abs/2607.07388)
[![Formato](https://img.shields.io/badge/Formato-.engram%20SQLite%20%2B%20float16-FFD740)](docs/TECHNICAL_REPORT.md)

**Cartucho IA** es una plataforma de inteligencia artificial **100% offline** para Android (teléfonos y tablets desde **3.7–4 GB de RAM**) y un repositorio de investigación reproducible sobre memoria externa **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).

Combina:
- **Modelos LLM locales en GGUF** (`Qwen3.5-0.8B-Q4_K_M` y `Qwen3.5-2B-Q4_K_M` vía `llama.cpp` nativo).
- **Memoria externa `.engram` (Flash-Engram / TF-Engram)** con lectura ultrarrápida y compuerta residual sin reentrenar el modelo.
- **Agente Local Offline (estilo Codex / Antigravity en el teléfono)**: crea páginas web HTML/CSS/JS con vista previa offline, inspecciona almacenamiento/RAM/batería/hardware, ejecuta comandos seguros permitidos por Android y genera imágenes en local con Stable Diffusion.

---

## Descarga directa (Android 7.0 – 16)

[![Descargar APK v3.7.0](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v3.7.0-D97757?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v3.7.0/app-debug.apk)

- **Enlace directo:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v3.7.0/app-debug.apk>
- **Release:** [Cartucho IA v3.7.0 — Agente Local Offline (Web + Diagnóstico + Comandos Android)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v3.7.0)
- **Página web de descarga:** <https://kevinmm44z.github.io/cartucho-ia/> (`docs/index.html`)
- **Compatibilidad:** Android 7.0 – 16 (`arm64-v8a` + `armeabi-v7a`, edge-to-edge y páginas de 16 KB).
- **Experimento Android 4.x (API 14–20):** [`legacy-android4/README.md`](legacy-android4/README.md).
- *Nota:* El APK está firmado con la clave de depuración; Android pedirá permiso para **"Instalar apps desconocidas"**.

---

## Guía paso a paso: cómo usar la app

### Paso 1 — Instalar y elegir modelo local
1. Descarga e instala `app-debug.apk` en tu teléfono o tablet Android.
2. En el **Chat**, toca el nombre del modelo arriba o el botón **`+`** para descargar o importar un modelo `.gguf`:
   - **`Qwen3.5-0.8B-Q4_K_M` (~508 MB):** rápido y ligero, ideal para cualquier teléfono.
   - **`Qwen3.5-2B-Q4_K_M` (~1.22 GB):** recomendado para el **Agente Local** (programación web, respuestas detalladas y razonamiento) en dispositivos con 4 GB RAM o más.
   - **Stable Diffusion 1.5 GGUF (`Q4_0`):** opcional para generación de imágenes 100% offline.

### Paso 2 — Inspeccionar tu dispositivo y almacenamiento
Escribe en lenguaje natural dentro del Chat:
- *"revisa mi almacenamiento y ram"*
- *"estado de la batería"*
- *"muestra info del dispositivo"*

O usa comandos directos: `device`, `storage`, `ram`, `battery`, `models`, `cartridges`.

La app consulta las APIs nativas de Android **en tiempo real y sin internet** (modelo, versión Android/API, núcleos CPU, ABI, pantalla, temperatura y carga de batería, RAM usada/libre, espacio interno y tamaño de todos los modelos, cartuchos y webs guardadas).

### Paso 3 — Ejecutar comandos seguros permitidos por Android
Puedes ejecutar comandos directamente desde el Chat usando:
- `$ <comando>` (ejemplo: `$ df -h`)
- `ejecuta <comando>` (ejemplo: `ejecuta uname -a`)
- `/cmd <comando>` (ejemplo: `/cmd ls -la`)
- O escribir **`help`** para ver la lista completa.

Todos los resultados se presentan en un bloque Markdown monoespaciado con botón **`Copiar`**.

### Paso 4 — Crear páginas web offline (HTML + CSS + JS)
Pide en el Chat:
> *"crea una página web html con tema oscuro y un botón contador"*

El Agente Local genera un archivo único dentro de un bloque `HTML` con tres acciones en un toque:
- **`Vista previa`:** abre la página en vivo en un `WebView` aislado **sin internet** (`blockNetworkLoads = true`).
- **`Guardar`:** exporta el archivo `.html` o `.svg` a `Documents/CartuchoWeb/` para abrirlo en cualquier navegador o compartirlo.
- **`Copiar`:** copia el código fuente completo al portapapeles.

### Paso 5 — Generar imágenes offline en el mismo Chat
Con un modelo de imagen instalado (`stable-diffusion-v1-5-pruned-emaonly-Q4_0.gguf`), pide directamente:
> *"genera una imagen de un paisaje futurista minimalista"*

El Agente ejecuta `libsd_cli.so` en local, muestra el **progreso real paso a paso** con vista previa en vivo y permite cancelar al instante con el botón rojo **`Detener`**.

### Paso 6 — Usar y crear cartuchos TF-Engram (`.engram`)
- En **Ajustes → Forma de responder**, elige:
  - **`Directo`:** modelo base puro.
  - **`Cartucho`:** recupera hechos del archivo `.engram` activo con **Flash-Engram** en microsegundos (incluye el cartucho precargado con la guía completa del Agente y catálogo de comandos).
  - **`Prompt`:** instrucciones personalizadas.
- El control de razonamiento inicia en **`No razonar`** para respuestas rápidas; actívalo cuando quieras ver el bloque `<think>` en tiempo real.

---

## Agente Local Offline: catálogo completo de comandos

El sandbox está diseñado para funcionar **sin root**, respetando los permisos de una app normal en Android 7–16 y operando únicamente dentro de `agent_workspace/` con timeout de **4 segundos**.

### Comandos rápidos integrados (APIs nativas Android)

| Comando | Alias | Función |
|---|---|---|
| `help` | `ayuda`, `comandos` | Muestra la guía completa de comandos |
| `device` | `dispositivo`, `info` | Modelo, Android/API, CPU, ABI, pantalla, batería, RAM, disco y archivos |
| `storage` | `almacenamiento`, `disco` | Espacio libre/total, RAM, modelos, cartuchos y webs guardadas |
| `ram` | `memoria` | Uso actual de RAM en MB |
| `battery` | `bateria` | Nivel, estado de carga y temperatura en °C |
| `models` | `modelos` | Lista de modelos `.gguf` de texto e imagen con tamaño |
| `cartridges` | `cartuchos` | Lista de cartuchos `.engram` instalados y tamaño |
| `web` | `webs`, `paginas` | Lista de archivos `.html` / `.svg` guardados por el agente |

### Comandos Android / Linux permitidos en el sandbox

| Categoría | Comandos permitidos |
|---|---|
| **Sistema e identidad** | `uname`, `getprop`, `id`, `whoami`, `date`, `uptime`, `arch`, `nproc`, `printenv`, `env` |
| **Memoria, disco y procesos** | `df`, `free`, `ps`, `cat /proc/meminfo`, `cat /proc/cpuinfo`, `cat /proc/version` |
| **Archivos (`agent_workspace/`)** | `pwd`, `ls`, `du`, `stat`, `cat`, `head`, `tail`, `wc`, `grep`, `find`, `mkdir`, `touch`, `echo`, `cp`, `mv`, `rm` |

**Protecciones de seguridad del sandbox:**
- Bloqueo de encadenamiento/inyección de shell (`;`, `&&`, `||`, `|`, `` ` ``, `$(`, `>`, `<`, `su`, `sudo`, `chmod`, `chown`).
- Bloqueo de *path traversal* (`..`) y escritura fuera de `agent_workspace/`.
- Truncado de salida a `3,500` caracteres y timeout estricto de `4 s`.

### Etiquetas de herramienta para el LLM

Cuando el modelo decide invocar una herramienta por sí mismo desde el Chat, el enrutador (`AgentRouter.kt`) interpreta:
- `<device_info/>` → inserta el reporte real del dispositivo y almacenamiento.
- `<run_cmd>comando</run_cmd>` → ejecuta un comando permitido del sandbox y formatea la salida en Markdown.
- `<generate_image>prompt visual</generate_image>` → ejecuta generación local de imagen en `libsd_cli.so`.

---

## Pruebas reales verificadas en dispositivo físico

Todas las pruebas fueron ejecutadas directamente en una **tablet física Android 15** (`TCL 9185W / Diana_TMO`, `800×1280`, **3.75 GB RAM**, 8 núcleos `arm64-v8a`, sin internet) con **`Qwen3.5-2B-Q4_K_M` (`1.19 GB`)**:

| Prueba | Entrada real | Resultado verificado |
|---|---|---|
| **Diagnóstico de dispositivo y RAM** | `revisa mi almacenamiento y ram` | Instantáneo (<1 s). Reportó: `TCL 9185W`, `Android 15 (API 35)`, `8 núcleos`, `Batería 100% (18.0 °C)`, `RAM 1789/3663 MB (1874 MB libres)`, `Disco 30.96/44.98 GB (14.02 GB libres)`, 2 LLMs y 1 modelo de imagen. |
| **Comando Android real** | `df -h` | **`OK · 106 ms`**. Listó particiones y puntos de montaje reales (`/`, `/dev`, `/vendor`, `/product`, `/apex`) en bloque `SH` con botón `Copiar`. |
| **Creación web HTML/CSS/JS offline** | `crea una pagina web html con tema oscuro y un boton contador` | Generado por `Qwen3.5-2B-Q4_K_M` en local. Guardado real en `/sdcard/Documents/CartuchoWeb/` (`cartucho_web_20261228_141213.html`, `557 B`) y renderizado en vivo en el diálogo **`Vista previa offline · HTML`** con `WebView` aislado. |
| **Estabilidad y tests unitarios** | `./gradlew testDebugUnitTest assembleDebug` | **PASSED** (`AgentRouterTest`, `CodePatchEngineTest`, compilación limpia `arm64-v8a` + `armeabi-v7a`). |

---

## Qué es TF-Engram y cómo funciona la memoria `.engram`

CARTUCHO-ENGRAM es una réplica abierta del sistema descrito en **TF-Engram: A Train-Free Engram with SSD-Backed Memory for Large Language Models** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).

Convierte documentos reales (PDF, Markdown o texto plano) en un **cartucho de memoria portable** `.engram` con dos caminos complementarios:
1. **Flash-Engram (búsqueda rápida en microsegundos):** recupera secciones relevantes del cartucho (por ejemplo, el catálogo de comandos Android o guías de HTML offline) sin depender de internet.
2. **Inyección residual (línea experimental original):** calcula residuos $m_t = h_{ctx}[t] - h_{base}[t]$ y los suma mediante una compuerta coseno suave:

$$
h'_t = h_t + g_t \cdot m_t, \qquad g_t = \sigma\bigl(s(\mathrm{sim}(h_t, k_t) - \tau)\bigr)
$$

### Anatomía del formato `.engram`

```text
manual.engram/
├── manifest.json     # metadatos, versión, modelo y dimensión
├── index.sqlite      # índice de prefijos/registros (nativo en Android/iOS)
├── vectors.bin       # vectores planos float16/int8 para mmap
├── keys.bin          # llaves normalizadas para similitud coseno
└── facts.txt         # conocimiento textual estructurado para Flash-Engram
```

### Arquitectura modular `cartucho/` (Python v2.0)

El paquete `cartucho/` desacopla la memoria de cualquier modelo concreto:
1. **`cartucho/core.py`:** API `Cartucho.open`, `add`, `add_many`, `search`, `retrieve`, `update`, `delete`, `save`, `compact`, `verify_integrity`.
2. **`cartucho/format.py`:** formato `.engram` v2.0.0 con checksums SHA-256 y compatibilidad hacia atrás con v1.
3. **`cartucho/readers.py`:** 5 lectores intercambiables (`text`, `semantic`, `structured`, `neural` multi-rama inspirado en XMemTransfer, `residual`).
4. **`cartucho/storage.py`:** jerarquía **L1 (Pinned) → L2 (LRU) → L3 (SSD `mmap` + SQLite WAL/FTS5)** con soporte `float16` / `int8`.
5. **`cartucho/evolution.py`:** actualizaciones incrementales transaccionales, deduplicación y resolución de contradicciones.

```bash
# Quickstart Python
python3 -m venv venv && source venv/bin/activate
python -m pip install -e .
PYTHONPATH=. pytest -v
PYTHONPATH=. python benchmarks/run_full_benchmarks.py
```

### Benchmarks reproducibles (Apple M1, CPU)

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

Archivos clave del Agente Local y la app:
- `android-app/app/src/main/java/com/cartuchoengram/AndroidAgentTools.kt` — Diagnóstico de dispositivo/almacenamiento, sandbox de comandos Android y guardado de webs `.html`.
- `android-app/app/src/main/java/com/cartuchoengram/AgentRouter.kt` — Enrutador offline de comandos, diagnóstico, páginas web e imágenes.
- `android-app/app/src/main/java/com/cartuchoengram/MarkdownText.kt` — Renderizado Markdown con botones **`Vista previa`**, **`Guardar`** y **`Copiar`** (WebView offline aislado).
- `android-app/app/src/main/java/com/cartuchoengram/PromptBuilder.kt` — Prompts compactos optimizados para contexto móvil de 1024 tokens.
- `android-app/app/src/main/assets/cartridges/kyberos_manual.engram/facts.txt` — Cartucho precargado con la guía y catálogo completo de comandos Android.

---

## Informe técnico y licencia

- 📄 [Informe científico completo](docs/TECHNICAL_REPORT.md)
- 📄 [Especificación TF-Engram](SPEC_TF_ENGRAM.md)
- 📄 [Licencia MIT](LICENSE)

*Honestidad científica:* todas las cifras mostradas provienen de mediciones reales reproducibles en Apple M1 y en la tablet física Android 15 (`TCL 9185W`). El rendimiento puede variar según hardware, modelo, cuantización y tamaño de contexto.
