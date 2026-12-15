package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative

/**
 * Runtime parameters sent to llama.cpp.
 * - [nCtx] defaults to 1024 for reliable mobile RAM usage.
 * - [enableThinking] defaults to false ("No razonar") so models answer directly
 *   unless the user explicitly enables real-time reasoning.
 */
data class EngineSettings(
    val nCtx: Int = 1024,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 256,
    val nThreads: Int = defaultThreads(),
    val enableThinking: Boolean = false,
) {
    init {
        require(nCtx in EngramNative.SUPPORTED_CTX) { "n_ctx no soportado: $nCtx" }
    }

    companion object {
        fun maxThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        fun defaultThreads(): Int = maxThreads().coerceAtMost(4)
    }
}
