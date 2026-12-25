package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative

/**
 * Swappable System-Engram profile that replaces a static text system prompt.
 * Controls how the assistant behaves and how strongly it anchors answers
 * to the active `.engram` cartridge.
 */
enum class SystemEngramProfile(
    val id: String,
    val label: String,
    val shortHint: String,
    val instruction: String,
) {
    CONCISO(
        id = "conciso",
        label = "Directo",
        shortHint = "Respuestas claras y breves en tu idioma.",
        instruction = "Eres un asistente útil, claro y conciso. Responde en el mismo idioma del usuario.",
    ),
    KYBEROS(
        id = "kyberos",
        label = "Memoria Engram",
        shortHint = "Prioriza hechos del cartucho activo; no inventa.",
        instruction = "Eres un asistente anclado a la memoria externa (.engram). Prioriza los hechos recuperados del cartucho activo, responde con precisión y admite claramente cuando un dato no esté presente.",
    ),
    TUTOR(
        id = "tutor",
        label = "Tutor",
        shortHint = "Explica paso a paso con ejemplos simples.",
        instruction = "Eres un tutor paciente y claro. Explica conceptos complejos paso a paso usando analogías y ejemplos breves en el mismo idioma del usuario.",
    ),
    INVESTIGADOR(
        id = "investigador",
        label = "Investigador",
        shortHint = "Separa hechos verificables de hipótesis.",
        instruction = "Eres un asistente de investigación riguroso. Estructura tus respuestas con claridad y distingue siempre entre hechos confirmados, inferencias e incertidumbre.",
    );

    companion object {
        fun fromId(id: String?): SystemEngramProfile =
            entries.firstOrNull { it.id == id } ?: CONCISO
    }
}

/**
 * Runtime parameters sent to llama.cpp.
 * - [nCtx] defaults to 1024 for reliable mobile RAM usage.
 * - [enableThinking] defaults to false ("No razonar") so models answer directly
 *   unless the user explicitly enables real-time reasoning.
 * - [systemProfile] selects the active System-Engram profile (default "conciso").
 */
data class EngineSettings(
    val nCtx: Int = 1024,
    val temperature: Float = 0.7f,
    val maxTokens: Int = 256,
    val nThreads: Int = defaultThreads(),
    val enableThinking: Boolean = false,
    val systemProfile: String = SystemEngramProfile.CONCISO.id,
) {
    init {
        require(nCtx in EngramNative.SUPPORTED_CTX) { "n_ctx no soportado: $nCtx" }
    }

    companion object {
        fun maxThreads(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        fun defaultThreads(): Int = maxThreads().coerceAtMost(4)
    }
}
