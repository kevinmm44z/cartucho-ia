# Experimento: IA Local en Android 4.x (API 14–20)

## ¿Por qué la app principal soporta desde Android 7.0 (API 24) y no Android 4.x?

- **Android 7.0 – 16 (API 24–36, `arm64-v8a` + `armeabi-v7a`):** soportado directamente por **Cartucho IA v1.1.0**.
- **Android 4.0 – 4.4 (API 14–20):** **ninguna** app moderna con Jetpack Compose, Material 3, TLS 1.3 ni Android NDK r27 puede compilar por debajo de `API 21`.

## Cómo correr IA real en un Android 4.x para tu experimento de canal

Usa un binario nativo en **C puro (`llama2.c`)** compilado estáticamente para `armv7-a` con un NDK antiguo (ej. **NDK r16b** o `arm-linux-gnueabihf-gcc -static`):

1. **Clona `llama2.c`:**
   ```bash
   git clone https://github.com/karpathy/llama2.c.git
   cd llama2.c
   ```
2. **Descarga el modelo ultra-ligero (`stories15M.bin`, ~60 MB, cabe en teléfonos de 512 MB RAM):**
   ```bash
   curl -L https://huggingface.co/karpathy/tinyllamas/resolve/main/stories15M.bin -o stories15M.bin
   ```
3. **Compila binario estático ARMv7:**
   ```bash
   arm-linux-gnueabihf-gcc -O3 -static -o run_armv7 run.c -lm
   ```
4. **Copia y ejecuta en el teléfono Android 4.x vía `adb`:**
   ```bash
   adb push run_armv7 stories15M.bin tokenizer.bin /data/local/tmp/
   adb shell "chmod +x /data/local/tmp/run_armv7 && /data/local/tmp/run_armv7 /data/local/tmp/stories15M.bin -z /data/local/tmp/tokenizer.bin -n 128 -i 'Once upon a time'"
   ```

Esto corre **sin Google Play Services, sin TLS moderno y sin Compose** incluso en un teléfono **Android 4.1–4.4 con 512 MB–1 GB de RAM**.
