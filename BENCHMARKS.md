# Benchmarks Reales — Cartucho IA

> **Honestidad científica:** todas las mediciones de esta página provienen de hardware físico real (**Android 15 · `TCL 9185W / Diana_TMO` · `8` núcleos `arm64-v8a` · `3.75 GB` RAM**). No se incluyen simulaciones ni resultados sintéticos.

## 1. Consumo de RAM y comportamiento por modelo GGUF

| Modelo GGUF | Tamaño disco | RAM real (`PSS`) | Español | Razonamiento (`<think>`) | Estado |
|---|---:|---:|---|---|---|
| **`Qwen3.5-2B-Q4_K_M`** (`unsloth`) | `1,221 MB` | `1,538 MB` | Excelente | Alto | Recomendado |
| **`Qwen3.5-2B-Heretic.i1-Q4_K_M`** | `1,227 MB` | `~1,520 MB` | Muy bueno | Alto (sin censura) | Recomendado |
| **`Dolphin3.0-Llama3.2-1B-Q4_K_M`** | `770 MB` | **`1,071 MB`** | Bueno | Medio (sin censura) | Recomendado |
| **`Qwen3.5-0.8B-Q4_K_M`** | **`508 MB`** | **`~730 MB`** | Bueno | Medio + Agente STEM | Modelo base |
| **`Huihui-Qwen3.5-2B-abliterated`** | `1,212 MB` | `1,526 MB` | Roto | Alucinación multilingüe | **Descartado** |

## 2. Agente Puro STEM en `Qwen3.5-0.8B-Q4_K_M` (`v4.6.1`, sin diccionarios ni atajos)

Todos ejecutados en **la misma conversación continua** (`ctx=1024`, `maxTokens=512`, `temperature=0.1` en el paso 2 tras herramienta):

| Materia | Prompt real | Herramienta invocada por el LLM | Salida exacta | Tiempo aprox. | Evidencia |
|---|---|---|---|---:|---|
| **Matemáticas** | `resuelve x^2-5x+6=0` | `<solve>x^2-5x+6=0</solve>` | `Δ = 1 · x₁ = 3, x₂ = 2` | `28 s` | [08_08b_mate_quad.png](docs/screenshots/eval_v5/08_08b_mate_quad.png) |
| **Física** | `energia cinetica de un carro de 10 kg a 4 m/s` | `<calc>0.5*10*4^2</calc>` | `80 J` | `24 s` | [06_08b_fisica_ec.png](docs/screenshots/eval_v5/06_08b_fisica_ec.png) |
| **Química** | `balancea C3H8 + O2 -> CO2 + H2O` | `<balance>C3H8 + O2 -> CO2 + H2O</balance>` | `C3H8 + 5 O2 → 3 CO2 + 4 H2O` | `24 s` | [07_08b_quimica_bal.png](docs/screenshots/eval_v5/07_08b_quimica_bal.png) |
| **Raíz** | `cual es la raiz de 169` | `<calc>sqrt(169)</calc>` | `13` | `16 s` | [05_08b_fewshot_rais.png](docs/screenshots/eval_v5/05_08b_fewshot_rais.png) |
| **Caso límite honesto** | `cuanto es 3 por 12 menos 7` | `<calc>3/12-7</calc>` *(confundió `por` con `/`)* | `-6.75` *(en una corrida previa dio `29`)* | `16 s` | [05_08b_fewshot_rais.png](docs/screenshots/eval_v5/05_08b_fewshot_rais.png) |

## 3. Descarga real desde Hugging Face (Wi-Fi 2.4 GHz en tablet)

- **`Qwen3.5-2B-Heretic.i1-Q4_K_M.gguf` (`1,227 MB`)**: descarga real **`0% → 100%`** verificada en video ([heretic_full_real_0_to_100.mp4](docs/screenshots/eval_v5/heretic_full_real_0_to_100.mp4), [heretic_finish_to_paso3.mp4](docs/screenshots/eval_v5/heretic_finish_to_paso3.mp4)).

## 4. Pruebas unitarias automatizadas (`94` tests, `0` fallos)

```bash
cd android-app
./gradlew testDebugUnitTest --no-daemon
```

| Suite | Tests | Estado |
|---|---:|---|
| `StemSolverEngineTest` | 32 | Pass |
| `AndroidAgentToolsTest` | 26 | Pass |
| `AgentRouterTest` | 15 | Pass |
| `ChatViewModelTest` | 8 | Pass |
| `ThinkingGuardTest` | 8 | Pass |
| `CodePatchEngineTest` | 3 | Pass |
| `EngramManifestTest` | 2 | Pass |
| **TOTAL** | **94** | **0 fallos** |
