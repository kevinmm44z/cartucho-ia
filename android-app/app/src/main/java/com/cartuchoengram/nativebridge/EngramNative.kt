package com.cartuchoengram.nativebridge

object EngramNative {
    init {
        try {
            System.loadLibrary("cartucho_engram")
        } catch (_: UnsatisfiedLinkError) {
            // The native library is unavailable only until Gradle CMake builds it.
        }
    }

    // Supported context sizes for llama.cpp models
    val SUPPORTED_CTX = listOf(1024, 2048, 4096)

    external fun nativeLoadModel(path: String, threads: Int, ctx: Int): ModelLoadResult
    external fun nativeUnloadModel()
    external fun nativeLoadCartridge(directory: String): Boolean
    external fun nativeUnloadCartridge()
    external fun nativeSetCartridgeEnabled(enabled: Boolean)
    external fun nativeBuildCartridge(text: String, directory: String, modelName: String, hiddenSize: Int, vocabSize: Int): Boolean
    fun interface NativeGenerationCallback {
        fun onToken(piece: String)
    }

    external fun nativeGenerateStream(prompt: String, temperature: Float, maxTokens: Int, nThreads: Int, callback: NativeGenerationCallback): String
    external fun nativeGetModelInfo(): String
    external fun nativeGetTelemetry(): String
}

data class ModelLoadResult(val success: Boolean, val message: String)
