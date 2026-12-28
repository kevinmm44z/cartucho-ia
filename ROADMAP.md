# Roadmap — Cartucho IA

> Hoja de ruta realista basada en lo ya verificado en hardware Android 15.

## Completado (`v4.8.1`)
- [x] Motor nativo `llama.cpp` (`arm64-v8a` + `armeabi-v7a`, Android 7–16).
- [x] Tutorial guiado de 3 pasos con descarga real desde Hugging Face, detección de LLM, Imágenes Beta y botón **`Omitir`** siempre visible.
- [x] Buscador en vivo de repos y archivos `.gguf` en **Hugging Face** con logo vectorial e importación automática.
- [x] Niveles de razonamiento (`Alto / Medio / Básico`) y etiquetas claras (**Normal / Sin censura / Rápido**).
- [x] Agente local puro STEM (`<calc>`, `<balance>`, `<solve>`, `<derive>`, `<integrate>`, `<device_info/>`, `<run_cmd>`).
- [x] Compactación automática de contexto para 20+ turnos seguidos (`ctx=1024`).
- [x] `ThinkingGuard.kt` + exposición real de `<think>`/`</think>` + `maxTokens=512`.
- [x] `94/94` pruebas unitarias reales pasando.

## En progreso
- [ ] **Demostración en video del cartucho inventado/personalizado (`ON vs OFF`)** en modo avión.
- [ ] **Exportación/importación fácil de cartuchos comunitarios `.engram`** con manifest versionado y checksum SHA-256.
- [ ] **Más benchmarks en distintos teléfonos Android** (3 GB, 4 GB, 6 GB y 8 GB RAM).

## Próximas etapas de investigación
- [ ] **Lectores adaptables entre arquitecturas (inspirados en `XMemTransfer`)**: compartir un mismo `.engram` entre Qwen, Llama y Gemma sin reconstruir memoria.
- [ ] **Prefetching predictivo SSD ↔ RAM (inspirado en `TF-Engram`)**: precargar páginas de conocimiento antes de que el modelo las solicite.
- [ ] **Actualizaciones incrementales transaccionales** sin corrupción ante cortes de energía.
- [ ] **Optimización `sd-cli` (Stable Diffusion Beta)** para menor tiempo de inferencia en CPU móvil.
