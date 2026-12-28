# Cartucho IA — IA Local Offline + Agente Puro + TF-Engram

[![Release](https://img.shields.io/badge/Android%20APK-v4.4.0-00E676?logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.4.0)
[![Tests](https://img.shields.io/badge/Unit%20Tests-94%20passed%20%7C%200%20failed-00E5FF)](#pruebas-automatizadas-reales-94-tests)
[![Licencia](https://img.shields.io/badge/Licencia-MIT-00E676)](LICENSE)

**Cartucho IA** es una aplicación Android **100% offline** para ejecutar modelos locales GGUF (`llama.cpp` nativo C++, `arm64-v8a` + `armeabi-v7a`), modelos sin censura (*Heretic* y *Dolphin 3.0*), generación local de imágenes (`stable-diffusion.cpp`) y cartuchos de conocimiento **TF-Engram** (`.engram`), junto con un **Agente Local Puro** (sin diccionarios ni atajos pregrabados): el propio LLM interpreta español coloquial y decide si invocar `<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>`, `<run_cmd>` o `<generate_image>`.

> **100% honestidad científica:** todas las capturas y cifras de este README fueron obtenidas en vivo en una tablet física **Android 15 (`TCL 9185W / Diana_TMO`, `3.75 GB` RAM, 8 núcleos `arm64-v8a`)**. Se retiraron las capturas anteriores y solo se conservan las capturas nuevas verificadas de esta corrida.

---

## Descarga directa (Android 7.0 – 16)

[![Descargar APK v4.4.0](https://img.shields.io/badge/%E2%AC%87%20Descargar%20APK-v4.4.0-D97757?style=for-the-badge&logo=android&logoColor=white)](https://github.com/kevinmm44z/cartucho-ia/releases/download/v4.4.0/app-debug.apk)

- **Release:** [Cartucho IA v4.4.0 — Agente Puro + Modelos Heretic / Dolphin 3.0 + Compactación 20+ turnos](https://github.com/kevinmm44z/cartucho-ia/releases/tag/v4.4.0)
- **Enlace directo APK:** <https://github.com/kevinmm44z/cartucho-ia/releases/download/v4.4.0/app-debug.apk>
- **Página de descarga:** <https://kevinmm44z.github.io/cartucho-ia/>

---

## Capturas frescas verificadas en tablet Android 15 (`v4.4.0`)

| Chat listo (`Qwen3.5-0.8B-Q4_K_M`) | Prueba real `3 por 12 menos 7` (`0.8B`) |
| :---: | :---: |
| <img src="docs/screenshots/eval_v5/00_08b_ready.png" width="280" alt="Chat listo Qwen3.5-0.8B" /> | <img src="docs/screenshots/eval_v5/01_08b_mul_sub.png" width="280" alt="Prueba 3 por 12 menos 7" /> |

| `Dolphin3.0-Llama3.2-1B` sin censura (`1,071 MB` PSS) | `Qwen3.5-2B-Heretic` sin censura (español coherente) |
| :---: | :---: |
| <img src="docs/screenshots/eval_v5/03_dolphin30_smoke.png" width="280" alt="Prueba Dolphin3.0 en español" /> | <img src="docs/screenshots/eval_v5/smoke_heretic.png" width="280" alt="Prueba Qwen3.5-2B-Heretic en español" /> |

---

## Resultados reales de modelos probados en hardware físico

| Modelo GGUF | Tamaño | RAM real (`PSS`) | Español | Hallazgo honesto en tablet |
|---|---:|---:|---|---|
| **`Qwen3.5-2B-Q4_K_M`** (`unsloth`) | `1,221 MB` | `1,538 MB` | Excelente | Mejor opción general: razona en español en `<think>` y resuelve ecuaciones/biología/química con mayor consistencia. |
| **`Qwen3.5-2B-Heretic.i1-Q4_K_M`** | `1,227 MB` | `~1,520 MB` | **Muy bueno** | Sin censura y coherente (técnica *Heretic*). En `Pensar OFF` tiende a calcular mentalmente (~50–59 s/turno) sin llamar `<calc>`. |
| **`Dolphin3.0-Llama3.2-1B-Q4_K_M`** | `770 MB` | **`1,071 MB`** | **Bueno** | Entrenado sin censura (sin *abliteration* rota), rápido y ligero en 4 GB RAM. |
| **`Qwen3.5-0.8B-Q4_K_M`** | `508 MB` | `~730 MB` | Bueno | Muy rápido; acierta raíces/faltas simples (`vcual es la raiz de 169 → 13`), pero falla aritmética mental si no llama `<calc>` (`3×12-7`: escribió `36-7=29` y aun así concluyó `"1."`). |
| **`Huihui-Qwen3.5-2B-abliterated`** *(descartado)* | `1,212 MB` | `1,526 MB` | **Roto** | Generó tokens incoherentes multilingües dentro de `<think>` con `llama.cpp`; reemplazado por **Heretic** y **Dolphin 3.0**. |

---

## Cambios técnicos reales implementados en `v4.4.0`

1. **Agente 100% puro (sin diccionario ni atajos):** se eliminó `NaturalStemPrecompute.kt`; ahora el LLM interpreta por sí mismo lenguaje natural y faltas de ortografía y decide qué etiqueta de herramienta emitir (`<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>`, `<run_cmd>`, `<generate_image>`).
2. **Respuesta garantizada después de herramientas (`MainActivity.kt`):** si tras ejecutar `<calc>` u otra herramienta el LLM devuelve vacío o repite la etiqueta, la app añade el resultado real exacto para no dejar nunca solo la tarjeta `Herramienta ejecutada`.
3. **Compactación automática de contexto (`PromptBuilder.kt`):** elimina `<think>` y `<tool_trace>` viejos y aplica ventana deslizante (`maxHistoryChars = 900`) para soportar **20+ preguntas seguidas en la misma conversación** sin reiniciar ni desbordar `ctx=1024`.
4. **Eliminación de fugas `/no_think`:** el motor ya cierra `<think>\n\n</think>\n\n` internamente sin contaminar el mensaje del usuario ni las etiquetas `<calc>`.
5. **Soporte natural dentro de `evalMath()` (`AndroidAgentTools.kt`):** normaliza porcentajes (`15% de 240`), raíces (`raiz cuadrada de 169`), operadores Unicode (`×`, `÷`, `−`, `²`, `³`) y funciones científicas (`ln`, `log`, `sqrt`, `sin`, `cos`, `tan`, `abs`, `round`, `pi`).
6. **Cadena de pensamiento real (`llama_engine.cpp`) + `ThinkingGuard.kt`:** `llama_token_to_piece(..., special = true)` expone `<think>`/`</think>` en vivo; `ThinkingGuard` detiene bucles de duda/alucinación y exceso de longitud.
7. **Visor HTML/SVG inline + `SelectionContainer` + LaTeX→Unicode (`MarkdownText.kt`):** vista previa offline dentro de la misma burbuja, texto seleccionable y limpieza de símbolos `$$`, `\div`, `\times`, `\,`.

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

## Licencia
[MIT](LICENSE) · Paper base: **TF-Engram** ([arXiv:2607.07388](https://arxiv.org/abs/2607.07388)).
