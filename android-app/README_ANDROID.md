# Android application — build status

## Current status

The Android project structure and Kotlin/Compose UI are present. Native source and tests are present.

The actual llama.cpp inference binding is not yet usable until the llama.cpp source is fetched and the native evaluation callbacks are connected to real GGUF tensors. The native CMake file uses FetchContent for llama.cpp and must be run inside Android Studio or a Linux/Android SDK environment.

## Verified environment on this Mac

- JDK: unavailable
- Gradle: unavailable
- Android SDK: `ANDROID_HOME`/`ANDROID_SDK_ROOT` unset
- Android NDK: unavailable
- CMake: unavailable
- `clang++`: present, but Xcode toolchain license is not accepted
- `sqlite3`: available

Because the license is not accepted, the Mac cannot execute `clang++`, Xcode tools, Gradle, or brew-based SDK setup as currently configured.

## Required Android Studio setup

1. Install Android Studio.
2. Install JDK 17.
3. Install Android SDK 36.
4. Install Android NDK and CMake.
5. Open `android-app/` in Android Studio.
6. Sync Gradle.
7. Build on a physical arm64-v8a device or compatible emulator.

## Gradle commands

```bash
cd android-app
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

## Native requirement

The CMake target uses:

```text
-Wl,-z,max-page-size=16384
```

and requests `arm64-v8a` plus `armeabi-v7a`.

The complete GGUF binding must implement:

- llama.cpp model load/unload.
- Real `n_embd` and `vocab_size` metadata.
- Tokenizer callback for 60–120 token chunks.
- Last-layer hidden-state callbacks for `H_base` and `H_ctx`.
- Residual application immediately before LM head logits.
