package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative

/**
 * Simple 3-way response mode:
 * - [DIRECTO]: Pure LLM with no extra instructions or cartridge injection.
 * - [CARTUCHO]: Uses whichever `.engram` cartridge the user currently has selected.
 * - [PROMPT]: Uses custom instructions written by the user.
 */
enum class SystemEngramProfile(
    val id: String,
    val label: String,
    val shortHint: String,
) {
    DIRECTO(
        id = "directo",
        label = "Directo",
        shortHint = "Modelo puro, sin cartucho ni instrucciones extra.",
    ),
    CARTUCHO(
        id = "cartucho",
        label = "Cartucho",
        shortHint = "Responde usando el cartucho .engram seleccionado.",
    ),
    PROMPT(
        id = "prompt",
        label = "Prompt",
        shortHint = "Usa las instrucciones que tú escribas abajo.",
    );

    companion object {
        fun fromId(id: String?): SystemEngramProfile = when (id) {
            "directo", "conciso" -> DIRECTO
            "cartucho", "kyberos" -> CARTUCHO
            "prompt" -> PROMPT
            else -> DIRECTO
        }
    }
}

/**
 * Runtime parameters sent to llama.cpp.
 * - [nCtx] defaults to 1024 for reliable mobile RAM usage.
 * - [enableThinking] defaults to false ("No razonar").
 * - [systemProfile] is one of: "directo", "cartucho", or "prompt".
 * - [customPrompt] holds the user's own system prompt when [systemProfile] == "prompt".
 */
data class EngineSettings(
    val nCtx: Int = 1024,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 256,
    val nThreads: Int = defaultThreads(),
    val enableThinking: Boolean = false,
    val systemProfile: String = SystemEngramProfile.DIRECTO.id,
    val customPrompt: String = "",
) {
    init {
        require(nCtx in EngramNative.SUPPORTED_CTX) { "n_ctx no soportado: $nCtx" }
    }

    companion object {
        fun maxThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        fun defaultThreads(): Int = maxThreads().coerceAtMost(4)
    }
}
