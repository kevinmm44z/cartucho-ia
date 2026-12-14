package com.cartuchoengram

import android.content.Context
import android.content.SharedPreferences
import java.io.File
import java.io.FileOutputStream

class AssetCartridgeInstaller(private val context: Context) {
    private val prefs: SharedPreferences by lazy {
        context.getSharedPreferences("cartucho_ia_prefs", Context.MODE_PRIVATE)
    }

    fun installIfNeeded(): List<File> {
        val outputRoot = File(context.filesDir, "engram").apply { mkdirs() }
        val assets = try { context.assets.list("cartridges")?.toList().orEmpty() } catch (_: Exception) { emptyList() }

        val installed = mutableListOf<File>()
        for (assetName in assets) {
            if (assetName.contains("Kyberos", ignoreCase = true) && prefs.getBoolean("kyberos_dismissed", false)) {
                continue
            }
            val targetDir = File(outputRoot, assetName.removeSuffix(".engram")+".engram")
            if (!targetDir.exists()) targetDir.mkdirs()

            val prefix = "cartridges/$assetName/"
            val children = try { context.assets.list("cartridges/$assetName")?.toList().orEmpty() } catch (_: Exception) { emptyList() }
            for (child in children) {
                val target = File(targetDir, child)
                if (target.exists()) continue
                context.assets.open(prefix + child).use { input ->
                    FileOutputStream(target).use { output -> input.copyTo(output) }
                }
            }
            if (targetDir.listFiles()?.isNotEmpty()==true) installed += targetDir
        }
        return installed
    }

    fun dismissKyberos() {
        prefs.edit().putBoolean("kyberos_dismissed", true).apply()
    }

    fun restoreKyberos() {
        prefs.edit().remove("kyberos_dismissed").apply()
    }

    fun isKyberosDismissed(): Boolean = prefs.getBoolean("kyberos_dismissed", false)
}
