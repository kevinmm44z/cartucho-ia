package com.cartuchoengram

import android.content.Context
import android.content.SharedPreferences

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
}
