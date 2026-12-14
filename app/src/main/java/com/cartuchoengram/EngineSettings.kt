package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative

/**
 * Runtime parameters sent to llama.cpp.
 * - [nCtx] is applied when the model is loaded (changing it requires reloading).
 * - [temperature], [maxTokens] and [nThreads] are applied on every generation.
 */
data class EngineSettings(
    val nCtx: Int = 2048,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 256,
    val nThreads: Int = defaultThreads(),
) {
    init {
        require(nCtx in EngramNative.SUPPORTED_CTX) { "n_ctx no soportado: $nCtx" }
    }

    companion object {
        fun maxThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        fun defaultThreads(): Int = maxThreads().coerceAtMost(4)
    }
}
