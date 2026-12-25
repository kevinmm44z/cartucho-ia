package com.cartuchoengram.nativebridge

import org.json.JSONObject

data class ModelLoadResult(val success: Boolean, val message: String)

data class ModelInfoSnapshot(
    val loaded: Boolean = false,
    val nEmbd: Int = 0,
    val vocabSize: Int = 0,
    val ctxSize: Int = 0,
)

data class TelemetrySnapshot(
    val hits: Long = 0L,
    val misses: Long = 0L,
    val cacheHits: Long = 0L,
    val cacheMisses: Long = 0L,
    val cacheEvictions: Long = 0L,
    val cacheBytes: Long = 0L,
    val lastSim: Double = 0.0,
    val lastGate: Double = 0.0,
    val lookupUs: Double = 0.0,
    val mappedBytes: Long = 0L,
    val tokensPerSec: Double = 0.0,
    val promptTokens: Long = 0L,
    val generatedTokens: Long = 0L,
    val ctxUsed: Long = 0L,
    val ctxMax: Long = 0L,
    val cartridgeLoaded: Boolean = false,
    val cartridgeEnabled: Boolean = false,
    val cartridgeCompatible: Boolean = false,
    val cartridgeHiddenSize: Int = 0,
    val cartridgeNumVectors: Int = 0,
    val modelNEmbd: Int = 0,
) {
    val cacheHitRatePct: Double
        get() {
            val total = cacheHits + cacheMisses
            return if (total > 0L) (100.0 * cacheHits) / total else 0.0
        }
}

object EngramNative {
    @Volatile
    var isLibraryLoaded: Boolean = false
        private set

    init {
        isLibraryLoaded = try {
            System.loadLibrary("cartucho_engram")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }

    val SUPPORTED_CTX = listOf(512, 1024, 2048, 4096)

    external fun nativeLoadModel(path: String, threads: Int, ctx: Int): ModelLoadResult
    external fun nativeUnloadModel()
    external fun nativeStopGeneration()
    external fun nativeLoadCartridge(directory: String): Boolean
    external fun nativeUnloadCartridge()
    external fun nativeSetCartridgeEnabled(enabled: Boolean)
    external fun nativeBuildCartridge(
        text: String,
        directory: String,
        modelName: String,
        hiddenSize: Int,
        vocabSize: Int,
    ): Boolean

    fun interface NativeGenerationCallback {
        fun onToken(piece: String)
    }

    external fun nativeGenerateStream(
        prompt: String,
        temperature: Float,
        maxTokens: Int,
        nThreads: Int,
        enableThinking: Boolean,
        callback: NativeGenerationCallback,
    ): String

    external fun nativeGetModelInfo(): String
    external fun nativeGetTelemetry(): String

    fun loadModelSafe(path: String, threads: Int, ctx: Int): ModelLoadResult {
        if (!isLibraryLoaded) {
            return ModelLoadResult(false, "Motor nativo llama.cpp no disponible en este dispositivo")
        }
        return try {
            nativeLoadModel(path, threads, ctx)
        } catch (t: Throwable) {
            ModelLoadResult(false, t.message ?: "Error nativo cargando modelo")
        }
    }

    fun getModelInfoSafe(): ModelInfoSnapshot {
        if (!isLibraryLoaded) return ModelInfoSnapshot()
        return try {
            val json = JSONObject(nativeGetModelInfo())
            ModelInfoSnapshot(
                loaded = json.optBoolean("loaded", false),
                nEmbd = json.optInt("n_embd", 0),
                vocabSize = json.optInt("vocab_size", 0),
                ctxSize = json.optInt("ctx_size", 0),
            )
        } catch (_: Throwable) {
            ModelInfoSnapshot()
        }
    }

    fun getTelemetrySafe(): TelemetrySnapshot {
        if (!isLibraryLoaded) return TelemetrySnapshot()
        return try {
            val json = JSONObject(nativeGetTelemetry())
            TelemetrySnapshot(
                hits = json.optLong("hits", 0L),
                misses = json.optLong("misses", 0L),
                cacheHits = json.optLong("cache_hits", 0L),
                cacheMisses = json.optLong("cache_misses", 0L),
                cacheEvictions = json.optLong("cache_evictions", 0L),
                cacheBytes = json.optLong("cache_bytes", 0L),
                lastSim = json.optDouble("last_sim", 0.0),
                lastGate = json.optDouble("last_gate", 0.0),
                lookupUs = json.optDouble("lookup_us", 0.0),
                mappedBytes = json.optLong("mapped_bytes", 0L),
                tokensPerSec = json.optDouble("tokens_per_sec", 0.0),
                promptTokens = json.optLong("prompt_tokens", 0L),
                generatedTokens = json.optLong("generated_tokens", 0L),
                ctxUsed = json.optLong("ctx_used", 0L),
                ctxMax = json.optLong("ctx_max", 0L),
                cartridgeLoaded = json.optBoolean("cartridge_loaded", false),
                cartridgeEnabled = json.optBoolean("cartridge_enabled", false),
                cartridgeCompatible = json.optBoolean("cartridge_compatible", false),
                cartridgeHiddenSize = json.optInt("cartridge_hidden_size", 0),
                cartridgeNumVectors = json.optInt("cartridge_num_vectors", 0),
                modelNEmbd = json.optInt("model_n_embd", 0),
            )
        } catch (_: Throwable) {
            TelemetrySnapshot()
        }
    }
}
