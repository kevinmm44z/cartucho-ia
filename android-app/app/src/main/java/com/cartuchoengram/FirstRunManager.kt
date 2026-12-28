package com.cartuchoengram

import android.content.Context
import android.content.SharedPreferences
import com.cartuchoengram.nativebridge.EngramNative

class FirstRunManager(private val context: Context) {
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences("cartucho_ia_prefs", Context.MODE_PRIVATE)
    }

    fun acceptedTerms(): Boolean = prefs.getBoolean("terms_accepted", false)
    fun acceptTerms() {
        prefs.edit().putBoolean("terms_accepted", true).apply()
    }

    fun lastModelPath(): String? = prefs.getString("last_model_path", null)
    fun saveLastModelPath(path: String) {
        prefs.edit().putString("last_model_path", path).apply()
    }
    fun clearLastModelPath() {
        prefs.edit().remove("last_model_path").apply()
    }

    fun setPendingModelLoad(path: String) {
        prefs.edit().putString("pending_model_load", path).commit()
    }
    fun pendingModelLoad(): String? = prefs.getString("pending_model_load", null)
    fun clearPendingModelLoad() {
        prefs.edit().remove("pending_model_load").commit()
    }

    fun lastCartridgePath(): String? = prefs.getString("last_cartridge_path", null)
    fun saveLastCartridgePath(path: String) {
        prefs.edit().putString("last_cartridge_path", path).apply()
    }
    fun clearLastCartridgePath() {
        prefs.edit().remove("last_cartridge_path").apply()
    }

    fun cartridgeEnabled(): Boolean = prefs.getBoolean("cartridge_enabled", true)
    fun saveCartridgeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean("cartridge_enabled", enabled).apply()
    }

    fun loadEngineSettings(): EngineSettings {
        val rawCtx = prefs.getInt("engine_n_ctx", 1024)
        val safeCtx = if (rawCtx in EngramNative.SUPPORTED_CTX) rawCtx else 1024
        val maxThreads = EngineSettings.maxThreads()
        val rawThreads = prefs.getInt("engine_n_threads", EngineSettings.defaultThreads())
        return EngineSettings(
            nCtx = safeCtx,
            temperature = prefs.getFloat("engine_temperature", 0.7f).coerceIn(0f, 1.5f),
            maxTokens = prefs.getInt("engine_max_tokens", 256).coerceIn(64, 1024),
            nThreads = rawThreads.coerceIn(1, maxThreads),
            enableThinking = prefs.getBoolean("engine_enable_thinking", false),
            systemProfile = SystemEngramProfile.fromId(
                prefs.getString("engine_system_profile", SystemEngramProfile.DIRECTO.id)
            ).id,
            customPrompt = prefs.getString("engine_custom_prompt", "") ?: "",
        )
    }

    fun saveEngineSettings(settings: EngineSettings) {
        prefs.edit()
            .putInt("engine_n_ctx", settings.nCtx)
            .putFloat("engine_temperature", settings.temperature)
            .putInt("engine_max_tokens", settings.maxTokens)
            .putInt("engine_n_threads", settings.nThreads)
            .putBoolean("engine_enable_thinking", settings.enableThinking)
            .putString("engine_system_profile", settings.systemProfile)
            .putString("engine_custom_prompt", settings.customPrompt)
            .apply()
    }

    fun showTokenMonitor(): Boolean = prefs.getBoolean("show_token_monitor", true)
    fun saveShowTokenMonitor(show: Boolean) {
        prefs.edit().putBoolean("show_token_monitor", show).apply()
    }
}
