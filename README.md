# Cartucho IA — IA Local Offline + Memoria Externa TF-Engram

[![Release](https://img.shields.io/badge/Android%20APK-v4.0.0-00E676?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.0.0)
[![Tests](https://img.shields.io/badge/Unit%20Tests-90%20passed%20%7C%200%20failed-00E5FF)](#pruebas-automatizadas-reales-90-tests)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)
[![Paper](https://img.shields.io/badge/Paper-arXiv%3A2607.07388-FFD740)](https://arxiv.org/abs/2607.07388)

**Cartucho IA** es una aplicación Android **100% offline** para ejecutar modelos de lenguaje locales (GGUF vía `llama.cpp` nativo), modelos sin censura (*abliterated*), generación local de imágenes (`stable-diffusion.cpp`) y cartuchos de conocimiento **TF-Engram / Flash-Engram** (`.engram`), junto con un **Agente Local Real** que delega cálculos, ecuaciones, derivadas, integrales, balanceo químico y diagnóstico del dispositivo a herramientas exactas en lugar de depender de aritmética mental del modelo.

> **Política de transparencia:** este README fue reescrito desde cero únicamente con pruebas reales ejecutadas en una tablet física **Android 15 (`TCL 9185W / Diana_TMO`, `3.75 GB` RAM, 8 núcleos `arm64-v8a`)** y pruebas unitarias reales ejecutadas con Gradle (`./gradlew testDebugUnitTest --no-daemon`). **Cero simulaciones, cero respuestas pregrabadas.**

---

## Descarga directa (Android 7.0 – 16)

[![Descargar APK v4.0.0](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v4.0.0-D97757?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v4.0.0/app-debug.apk)

- **Release:** [Cartucho IA v4.0.0 — Cartucho Secundaria/Bachillerato + Solucionador Exacto + Modelos Abliterated](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.0.0)
- **Enlace directo APK:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v4.0.0/app-debug.apk>
- **Página de descarga:** <https://kevinmm44z.github.io/cartucho-ia/>
- **Arquitecturas:** `arm64-v8a` + `armeabi-v7a` (Android 7.0–16, edge-to-edge y páginas de 16 KB).
- *Nota:* El APK está firmado con clave de depuración; Android pedirá permiso para **"Instalar apps desconocidas"**.

---

## Catálogo oficial de modelos GGUF (incluye modelos *abliterated* / sin censura)

Todos los enlaces fueron verificados directamente en Hugging Face (`Q4_K_M`, optimizados para teléfonos de 4 GB RAM):

| Modelo | Tipo | Tamaño | Pensamiento (`<think>`) | Fuente |
|---|---|---:|---|---|
| **`Qwen3.5-2B-Q4_K_M`** *(recomendado)* | General / Agente | `1,221 MB` | Sí (nativo) | `unsloth/Qwen3.5-2B-GGUF` |
| **`Huihui-Qwen3.5-2B-abliterated`** | **Sin censura** | `1,212 MB` | Sí (nativo) | `mradermacher/Huihui-Qwen3.5-2B-abliterated-GGUF` |
| **`mlabonne-Qwen3-1.7B-abliterated`** | **Sin censura** | `1,056 MB` | Sí (nativo) | `bartowski/mlabonne_Qwen3-1.7B-abliterated-GGUF` |
| **`Dolphin-3.0-Llama-3.2-1B`** | **Sin censura** | `770 MB` | No | `bartowski/Dolphin3.0-Llama3.2-1B-GGUF` |
| **`Qwen3.5-0.8B-Q4_K_M`** *(ligero)* | Rápido / móvil | `508 MB` | Sí (nativo) | `unsloth/Qwen3.5-0.8B-GGUF` |
| **`Stable Diffusion 1.5 (Q4_0)`** | Imagen offline | `1,494 MB` | — | Local (`libsd_cli.so`) |

---

## Capturas reales y guía paso a paso (Android 15 físico)

### 1. Elegir modelo local (Texto, Abliterated o Imagen)
Toca el nombre del modelo arriba o el botón **`+`** para cambiar entre modelos de texto o imagen sin salir del Chat.

| Selector unificado de modelos | Chat limpio con `Qwen3.5-0.8B-Q4_K_M` |
| :---: | :---: |
| <img src="docs/screenshots/01_selector_modelos.png" width="280" alt="Selector de modelos" /> | <img src="docs/screenshots/02_chat_inicio.png" width="280" alt="Chat inicial" /> |

### 2. Razonamiento real en vivo (`Pensar ON`) + `ThinkingGuard`
Pulsa **`Pensar`** en la barra superior del Chat. El motor nativo (`llama_engine.cpp`) decodifica los tokens especiales `<think>` (`248068`) y `</think>` (`248069`) con `special = true`. **`ThinkingGuard.kt`** detecta bucles de duda, repetición circular y exceso de razonamiento, detiene el bucle, cierra `</think>` y solicita una respuesta final limpia al LLM real.

| Razonamiento `<think>` en vivo (`0.8B`) | Respuesta limpia con `F = m · a` (`0.8B`) |
| :---: | :---: |
| <img src="docs/screenshots/08_pensar_en_vivo.png" width="280" alt="Razonamiento en vivo" /> | <img src="docs/screenshots/13_v394_THINKING_GUARD_CLEAN.png" width="280" alt="Segunda Ley de Newton" /> |

### 3. Cartucho TF-Engram Secundaria/Bachillerato + Solucionador exacto
El cartucho precargado cubre **Matemáticas, Cálculo (derivadas e integrales), Física, Química (balanceo tanteo/algebraico/redox, estequiometría, gases, pH, orgánica), Biología, Historia, Geografía, Informática y comandos Android**, y enseña al modelo a delegar el cómputo exacto a `StemSolverEngine.kt` y `AndroidAgentTools.kt`.

| Balanceo químico exacto (`0.8B`) | Biología Bachillerato (`2B`, `1,538 MB` PSS) |
| :---: | :---: |
| <img src="docs/screenshots/14_v3100_CHEM_BALANCE.png" width="280" alt="Balanceo químico exacto" /> | <img src="docs/screenshots/17_v400_BIO_2B.png" width="280" alt="Fotosíntesis con Qwen3.5-2B" /> |

### 4. Agente Local Real: diagnóstico, comandos Android, notas y HTML offline
Todas las herramientas se ejecutan en un sandbox seguro sin root y se muestran en una tarjeta separada **`Herramienta ejecutada`** (nunca mezcladas con la respuesta final del LLM).

| Diagnóstico del dispositivo y RAM | Comando real `df -h` (`106 ms`) |
| :---: | :---: |
| <img src="docs/screenshots/03_diagnostico_dispositivo.png" width="280" alt="Diagnóstico del dispositivo" /> | <img src="docs/screenshots/05_comando_df.png" width="280" alt="Comando df -h" /> |

| Notas persistentes offline | Catálogo completo (`help`) |
| :---: | :---: |
| <img src="docs/screenshots/04_calculadora_notas.png" width="280" alt="Notas locales" /> | <img src="docs/screenshots/06_comandos_help.png" width="280" alt="Comandos permitidos" /> |

| Código HTML generado offline | Vista previa offline (`WebView` aislado) |
| :---: | :---: |
| <img src="docs/screenshots/10_html_codigo.png" width="280" alt="Código HTML" /> | <img src="docs/screenshots/11_html_vista_previa.png" width="280" alt="Vista previa HTML" /> |

---

## Pruebas automatizadas reales (90 tests)

Ejecutadas con:

```bash
cd android-app
./gradlew testDebugUnitTest assembleDebug --no-daemon
```

Resultado real verificado en los XML de JUnit (`app/build/test-results/testDebugUnitTest/`):

| Suite | Tests | Fallos | Errores | Qué valida |
|---|---:|---:|---:|---|
| `StemSolverEngineTest` | **32** | 0 | 0 | 14 ecuaciones químicas (agua, propano, butano, fotosíntesis, Haber, `Ca(OH)2`, `Al+HCl`, etc.), parseo de paréntesis anidados, ecuaciones lineales/cuadráticas (reales, doble y complejas), derivadas, integrales indefinidas y definidas. |
| `AndroidAgentToolsTest` | **22** | 0 | 0 | Aritmética, operadores Unicode (`×`, `÷`, `−`, `²`, `³`), potencias, raíces, trigonometría, `ln`, `log`, `abs`, `round`, `pi`, división por cero y raíz negativa. |
| `AgentRouterTest` | **15** | 0 | 0 | Detección de comandos, diagnóstico, creación web, etiquetas `<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>` y filtrado de placeholders. |
| `ChatViewModelTest` | **8** | 0 | 0 | Formato ChatML, recorte de `<think>`, apertura explícita de `<think>\n` y validación de cartuchos `.engram`. |
| `ThinkingGuardTest` | **8** | 0 | 0 | Espirales de duda en inglés/español, repetición circular, exceso de longitud y preservación de pensamientos breves válidos. |
| `CodePatchEngineTest` | **3** | 0 | 0 | Parcheo quirúrgico por líneas y bloques. |
| `EngramManifestTest` | **2** | 0 | 0 | Lectura/validación de `manifest.json`. |
| **TOTAL** | **90** | **0** | **0** | **100% real y reproducible** |

---

## Benchmarks reales en tablet física (`TCL 9185W`, Android 15, `3.75 GB` RAM)

| Prueba real | `Qwen3.5-0.8B-Q4_K_M` (`508 MB`) | `Qwen3.5-2B-Q4_K_M` (`1,221 MB`) | `Huihui-Qwen3.5-2B-abliterated` (`1,212 MB`) |
|---|---|---|---|
| **RAM real (`dumpsys meminfo`)** | `~730 MB` PSS (ligero) | `1,538 MB` PSS / `1,478 MB` RSS | `1,526 MB` PSS / `1,460 MB` RSS |
| **Comando Android `df -h`** | `OK · 106 ms` | `OK · 106 ms` | `OK · 106 ms` |
| **Calidad en `<think>` (real)** | Razonamiento real (frecuente en inglés) | **Excelente (español coherente)** | **Falló:** emitió tokens incoherentes multilingües (`ThinkingGuard` lo detuvo) |
| **Segunda Ley de Newton** | `F = m · a` (`Razonamiento 563 chars`) | Exacta y mejor redacción | No recomendable en `Q4_K_M` actual |
| **Balanceo `C₃H₈ + O₂ → CO₂ + H₂O`** | `C₃H₈ + 5O₂ → 3CO₂ + 4H₂O` (exacta) | Exacta y en español | — |
| **Fotosíntesis y organelo** | — | **`6CO₂ + 6H₂O → C₆H₁₂O₆ + 6O₂` · cloroplastos** (`583 chars`) | — |
| **Ecuación cuadrática `x² - 5x + 6 = 0`** | Mayor riesgo de bucle sin `<solve>` | Factorizó `(x-3)(x-2)=0 → x=3, x=2` dentro de `<think>` | — |

> **Hallazgo real sobre `Huihui-Qwen3.5-2B-abliterated.Q4_K_M`:** aunque es el GGUF *abliterated* más descargado en Hugging Face, en nuestra prueba física real con `llama.cpp` generó texto incoherente multilingüe dentro de `<think>`. **`ThinkingGuard` lo frenó automáticamente**, y documentamos este fallo real para evitar falsas expectativas. Recomendamos **`Qwen3.5-2B-Q4_K_M`** (oficial `unsloth`) para uso diario.

### Qué aporta el cartucho TF-Engram (honestidad técnica)
- **Sí aporta:** conocimiento verificado de secundaria/bachillerato, fórmulas exactas de Matemáticas/Física/Química/Biología, catálogo de comandos Android y acceso a herramientas deterministas (`<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>`, `<run_cmd>`) **sin reentrenar los pesos del modelo**.
- **No aporta:** no incrementa el número de parámetros ni reemplaza la capacidad intrínseca de razonamiento de un modelo más grande. Por eso el cartucho enseña a delegar cálculos exactos a la máquina en lugar de hacerlos mentalmente.

---

## Arquitectura clave del código Android

- `app/src/main/cpp/llama_engine.cpp` — Motor nativo `llama.cpp` con soporte de tokens especiales `<think>` / `</think>`.
- `app/src/main/java/com/cartuchoengram/StemSolverEngine.kt` — Balanceo químico algebraico (Gauss-Jordan racional), ecuaciones lineales/cuadráticas, derivadas e integrales simbólicas y definidas.
- `app/src/main/java/com/cartuchoengram/AndroidAgentTools.kt` — Diagnóstico Android, sandbox seguro de comandos, calculadora exacta Unicode/científica, notas persistentes y guardado `.html`.
- `app/src/main/java/com/cartuchoengram/AgentRouter.kt` — Enrutador del bucle agéntico de 2 pasos (sin respuestas pregrabadas).
- `app/src/main/java/com/cartuchoengram/ThinkingGuard.kt` — Detector automático de bucles de alucinación y exceso de pensamiento.
- `app/src/main/java/com/cartuchoengram/MarkdownText.kt` — Markdown, `SelectionContainer`, conversor LaTeX→Unicode y visor HTML/SVG inline offline.
- `app/src/main/java/com/cartuchoengram/ModelDownloadManager.kt` — Catálogo oficial con modelos `Qwen3.5`, `Llama-3.2` y modelos *abliterated* sin censura.
- `app/src/main/assets/cartridges/kyberos_manual.engram/facts.txt` — Cartucho Maestro Secundaria y Bachillerato.

---

## Compilar desde código fuente

```bash
git clone https://github.com/kevinmm44z/cartucho-ia.git
cd cartucho-ia/android-app
./gradlew testDebugUnitTest assembleDebug --no-daemon
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Licencia
[MIT](LICENSE) · Paper base: **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).
