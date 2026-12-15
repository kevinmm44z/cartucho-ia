package com.cartuchoengram

import android.content.Context
import org.json.JSONObject
import java.io.File

data class LocalCartridgeEntry(
    val name: String,
    val path: String,
    val hiddenSize: Int,
    val numVectors: Int,
    val sizeBytes: Long,
    val modelId: String,
    val isBuiltInKyberos: Boolean,
)

object CartridgeCatalog {
    fun engramRoot(context: Context): File = File(context.filesDir, "engram").apply { mkdirs() }

    fun listCartridges(context: Context): List<LocalCartridgeEntry> {
        val root = engramRoot(context)
        return root.listFiles()
            ?.filter { it.isDirectory && isValidCartridgeDir(it) }
            ?.sortedByDescending { it.lastModified() }
            ?.map { inspect(it) }
            .orEmpty()
    }

    fun isValidCartridgeDir(dir: File): Boolean {
        if (!dir.exists() || !dir.isDirectory) return false
        return File(dir, "manifest.json").exists() &&
            File(dir, "index.sqlite").exists() &&
            File(dir, "vectors.bin").exists() &&
            File(dir, "keys.bin").exists()
    }

    fun inspect(dir: File): LocalCartridgeEntry {
        var hiddenSize = 0
        var numVectors = 0
        var modelId = ""
        try {
            val json = JSONObject(File(dir, "manifest.json").readText())
            hiddenSize = json.optInt("hidden_size", 0)
            numVectors = json.optInt("num_vectors", 0)
            modelId = json.optString("model_id", "")
        } catch (_: Exception) {
            // Keep defaults if manifest is partial
        }

        val totalSize = dir.listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        val rawName = dir.name.removeSuffix(".engram")
        val isKyberos = rawName.contains("kyberos", ignoreCase = true)
        val displayName = if (isKyberos) "Kyberos Manual" else rawName.replace('_', ' ')

        return LocalCartridgeEntry(
            name = displayName,
            path = dir.absolutePath,
            hiddenSize = hiddenSize,
            numVectors = numVectors,
            sizeBytes = totalSize,
            modelId = modelId,
            isBuiltInKyberos = isKyberos,
        )
    }

    fun deleteCartridge(path: String): Boolean {
        val dir = File(path)
        return if (dir.exists()) dir.deleteRecursively() else false
    }
}
