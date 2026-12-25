package com.cartuchoengram

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.coroutines.coroutineContext

data class RecommendedModel(
    val name: String,
    val fileName: String,
    val url: String,
    val sizeMb: Int,
    val hiddenSize: Int,
    val recommended: Boolean = false,
    val supportsThinking: Boolean = false,
)

data class GgufHeaderInfo(
    val version: Int,
    val tensorCount: Long,
    val kvCount: Long,
)

data class LocalModelEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val isValidGguf: Boolean,
    val ggufVersion: Int = 0,
    val tensorCount: Long = 0L,
)

class ModelDownloadManager(private val context: Context) {
    val catalog = listOf(
        RecommendedModel(
            name = "Qwen3.5-0.8B-Q4_K_M",
            fileName = "Qwen3.5-0.8B-Q4_K_M.gguf",
            url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
            sizeMb = 508,
            hiddenSize = 1024,
            recommended = true,
            supportsThinking = true,
        ),
        RecommendedModel(
            name = "Qwen2.5-0.5B-Instruct (Kyberos d=896)",
            fileName = "qwen2.5-0.5b-instruct-q4_k_m.gguf",
            url = "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
            sizeMb = 469,
            hiddenSize = 896,
        ),
        RecommendedModel(
            name = "SmolLM2-360M-Instruct",
            fileName = "SmolLM2-360M-Instruct-Q8_0.gguf",
            url = "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q8_0.gguf",
            sizeMb = 369,
            hiddenSize = 960,
        ),
        RecommendedModel(
            name = "Llama-3.2-1B-Instruct",
            fileName = "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            url = "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
            sizeMb = 770,
            hiddenSize = 2048,
        ),
    )

    private val downloadJobs = mutableMapOf<String, Job>()
    private val progress = mutableMapOf<String, MutableStateFlow<ModelDownloadState>>()

    fun modelsDir(): File = File(context.filesDir, "models").apply { mkdirs() }

    fun cleanupOrphanPartFiles(): Int {
        var removed = 0
        modelsDir().listFiles()?.forEach { file ->
            if (file.isFile && file.name.endsWith(".part") && file.name !in downloadJobs.keys.map { "$it.part" }) {
                if (file.delete()) removed++
            }
        }
        return removed
    }

    fun listLocalModels(): List<LocalModelEntry> {
        return modelsDir().listFiles()
            ?.filter { it.isFile && it.name.lowercase().endsWith(".gguf") && it.length() > 64L }
            ?.sortedByDescending { it.lastModified() }
            ?.map { file ->
                val header = readGgufHeader(file)
                LocalModelEntry(
                    name = file.nameWithoutExtension,
                    path = file.absolutePath,
                    sizeBytes = file.length(),
                    isValidGguf = header != null,
                    ggufVersion = header?.version ?: 0,
                    tensorCount = header?.tensorCount ?: 0L,
                )
            }
            .orEmpty()
    }

    fun state(model: RecommendedModel): StateFlow<ModelDownloadState> {
        val finalFile = File(modelsDir(), model.fileName)
        val initial = if (finalFile.exists() && isValidGgufFile(finalFile)) {
            ModelDownloadState.Downloaded(finalFile.absolutePath)
        } else {
            ModelDownloadState.NotDownloaded
        }
        return progress.getOrPut(model.fileName) { MutableStateFlow(initial) }
    }

    fun markActiveModel(activePath: String?) {
        for (model in catalog) {
            val flow = state(model) as MutableStateFlow<ModelDownloadState>
            if (flow.value is ModelDownloadState.Downloading) continue
            val finalFile = File(modelsDir(), model.fileName)
            flow.value = when {
                activePath != null && finalFile.absolutePath == activePath && finalFile.exists() ->
                    ModelDownloadState.Loaded(finalFile.absolutePath)
                finalFile.exists() && isValidGgufFile(finalFile) ->
                    ModelDownloadState.Downloaded(finalFile.absolutePath)
                else ->
                    ModelDownloadState.NotDownloaded
            }
        }
    }

    private fun openFollowingRedirects(startUrl: String, maxRedirects: Int = 8): HttpURLConnection {
        var currentUrl = startUrl
        repeat(maxRedirects) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 45_000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "CartuchoIA-Android/0.5.0")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) {
                    throw IllegalStateException("Redirección HTTP sin cabecera Location ($code)")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
            } else if (code in 200..299) {
                return conn
            } else {
                conn.disconnect()
                throw IllegalStateException("Error HTTP $code al descargar el modelo")
            }
        }
        throw IllegalStateException("Demasiadas redirecciones al descargar el modelo")
    }

    /**
     * Downloads the model GGUF file and verifies its magic bytes ("GGUF").
     * Returns the absolute file path on success, or null on failure/cancellation.
     */
    suspend fun download(model: RecommendedModel): String? = withContext(Dispatchers.IO) {
        val dir = modelsDir()
        val finalFile = File(dir, model.fileName)
        val partFile = File(dir, model.fileName + ".part")
        val stateFlow = progress.getOrPut(model.fileName) { MutableStateFlow(ModelDownloadState.NotDownloaded) }

        val job = coroutineContext[Job.Key]
        if (job != null) {
            downloadJobs[model.fileName] = job
        }

        var conn: HttpURLConnection? = null
        try {
            stateFlow.value = ModelDownloadState.Downloading(0, 0L, model.sizeMb * 1024L * 1024L)
            conn = openFollowingRedirects(model.url)
            val total = conn.contentLengthLong.takeIf { it > 0 } ?: (model.sizeMb * 1024L * 1024L)

            conn.inputStream.use { source ->
                FileOutputStream(partFile).use { target ->
                    val buffer = ByteArray(256 * 1024)
                    var downloaded = 0L
                    var lastEmit = 0L
                    while (true) {
                        coroutineContext.ensureActive()
                        val count = source.read(buffer)
                        if (count == -1) break
                        target.write(buffer, 0, count)
                        downloaded += count
                        val now = System.currentTimeMillis()
                        if (now - lastEmit >= 150L || downloaded >= total) {
                            lastEmit = now
                            val percent = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 99) else 0
                            stateFlow.value = ModelDownloadState.Downloading(percent, downloaded, total)
                        }
                    }
                    target.flush()
                }
            }

            if (!isValidGgufFile(partFile)) {
                partFile.delete()
                stateFlow.value = ModelDownloadState.Error("El archivo descargado no es un GGUF válido")
                return@withContext null
            }

            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            stateFlow.value = ModelDownloadState.Downloaded(finalFile.absolutePath)
            finalFile.absolutePath
        } catch (_: CancellationException) {
            partFile.delete()
            stateFlow.value = ModelDownloadState.NotDownloaded
            null
        } catch (e: Exception) {
            partFile.delete()
            stateFlow.value = ModelDownloadState.Error(e.message ?: "Descarga fallida")
            null
        } finally {
            conn?.disconnect()
            downloadJobs.remove(model.fileName)
        }
    }

    fun cancel(model: RecommendedModel) {
        downloadJobs.remove(model.fileName)?.cancel()
    }

    fun delete(model: RecommendedModel) {
        val dir = modelsDir()
        File(dir, model.fileName).delete()
        File(dir, model.fileName + ".part").delete()
        progress.getOrPut(model.fileName) { MutableStateFlow(ModelDownloadState.NotDownloaded) }.value =
            ModelDownloadState.NotDownloaded
    }

    fun deleteByPath(path: String): Boolean {
        val file = File(path)
        val deleted = file.delete()
        File(path + ".part").delete()
        catalog.find { File(modelsDir(), it.fileName).absolutePath == path }?.let { model ->
            progress.getOrPut(model.fileName) { MutableStateFlow(ModelDownloadState.NotDownloaded) }.value =
                ModelDownloadState.NotDownloaded
        }
        return deleted
    }

    companion object {
        fun readGgufHeader(file: File): GgufHeaderInfo? {
            if (!file.exists() || !file.isFile || file.length() < 24L) return null
            return try {
                FileInputStream(file).use { fis ->
                    val hdr = ByteArray(24)
                    if (fis.read(hdr) != 24) return null
                    if (hdr[0] != 'G'.code.toByte() || hdr[1] != 'G'.code.toByte() ||
                        hdr[2] != 'U'.code.toByte() || hdr[3] != 'F'.code.toByte()
                    ) {
                        return null
                    }
                    fun u32le(off: Int): Int =
                        (hdr[off].toInt() and 0xFF) or
                            ((hdr[off + 1].toInt() and 0xFF) shl 8) or
                            ((hdr[off + 2].toInt() and 0xFF) shl 16) or
                            ((hdr[off + 3].toInt() and 0xFF) shl 24)
                    fun i64le(off: Int): Long {
                        var v = 0L
                        for (i in 0..7) {
                            v = v or ((hdr[off + i].toLong() and 0xFFL) shl (i * 8))
                        }
                        return v
                    }
                    val version = u32le(4)
                    if (version !in 1..5) return null
                    GgufHeaderInfo(
                        version = version,
                        tensorCount = i64le(8),
                        kvCount = i64le(16),
                    )
                }
            } catch (_: Exception) {
                null
            }
        }

        fun isValidGgufFile(file: File): Boolean = readGgufHeader(file) != null
    }
}

sealed class ModelDownloadState {
    data object NotDownloaded : ModelDownloadState()
    data class Downloading(val percent: Int, val downloadedBytes: Long, val totalBytes: Long = 0L) : ModelDownloadState()
    data class Downloaded(val path: String) : ModelDownloadState()
    data class Loaded(val path: String) : ModelDownloadState()
    data class Error(val message: String) : ModelDownloadState()
}
