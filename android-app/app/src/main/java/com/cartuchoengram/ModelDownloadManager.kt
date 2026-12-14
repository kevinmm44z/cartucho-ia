package com.cartuchoengram

import android.content.Context
import android.net.Uri
import com.cartuchoengram.nativebridge.EngramNative
import com.cartuchoengram.nativebridge.ModelLoadResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File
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
)

class ModelDownloadManager(private val context: Context) {
    val catalog = listOf(
        RecommendedModel("Qwen2.5-0.5B-Instruct", "qwen2.5-0.5b-instruct-q4_k_m.gguf", "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf", 400, 896, true),
        RecommendedModel("SmolLM2-360M-Instruct", "SmolLM2-360M-Instruct-Q8_0.gguf", "https://huggingface.co/bartowski/SmolLM2-360M-Instruct-GGUF/resolve/main/SmolLM2-360M-Instruct-Q8_0.gguf", 386, 960),
        RecommendedModel("Llama-3.2-1B-Instruct", "Llama-3.2-1B-Instruct-Q4_K_M.gguf", "https://huggingface.co/bartowski/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf", 808, 2048),
    )

    private val downloadJobs = mutableMapOf<String, Job>()
    private val progress = mutableMapOf<String, MutableStateFlow<ModelDownloadState>>()

    fun state(model: RecommendedModel): StateFlow<ModelDownloadState> {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val finalFile = File(dir, model.fileName)
        val initial = if (finalFile.exists()) ModelDownloadState.Downloaded(finalFile.absolutePath) else ModelDownloadState.NotDownloaded
        return progress.getOrPut(model.fileName) { MutableStateFlow(initial) }
    }

    suspend fun download(model: RecommendedModel, onJob: (Job) -> Unit = {}) = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "models").apply { mkdirs() }
        val finalFile = File(dir, model.fileName)
        val partFile = File(dir, model.fileName + ".part")
        val state = progress.getOrPut(model.fileName) { MutableStateFlow(ModelDownloadState.NotDownloaded) }

        downloadJobs[model.fileName] = coroutineContext[Job.Key] as Job
        try {
            state.value = ModelDownloadState.Downloading(0, 0)
            val connection = URL(model.url).openConnection() as HttpURLConnection
            connection.connectTimeout = 20_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.connect()

            val total = connection.contentLengthLong
            val input = connection.inputStream
            val output = FileOutputStream(partFile)

            input.use { source ->
                output.use { target ->
                    val buffer = ByteArray(256 * 1024)
                    var downloaded = 0L
                    var count = 0
                    while (source.read(buffer).also { count = it } != -1) {
                        target.write(buffer, 0, count)
                        downloaded += count
                        val percent = if (total > 0) ((downloaded * 100) / total).toInt() else 0
                        state.value = ModelDownloadState.Downloading(percent, downloaded)
                    }
                    target.flush()
                }
            }

            if (partFile.renameTo(finalFile)) {
                val result: ModelLoadResult = EngramNative.nativeLoadModel(finalFile.absolutePath, 4, 2048)
                state.value = if (result.success) ModelDownloadState.Loaded(finalFile.absolutePath)
                    else ModelDownloadState.Error(result.message)
            } else {
                state.value = ModelDownloadState.Error("No se pudo finalizar el archivo")
            }
        } catch (e: Exception) {
            state.value = ModelDownloadState.Error(e.message ?: "Descarga fallida")
        }
    }

    fun cancel(model: RecommendedModel) {
        downloadJobs.remove(model.fileName)?.cancel()
    }

    fun delete(model: RecommendedModel) {
        val dir = File(context.filesDir, "models")
        File(dir, model.fileName).delete()
        File(dir, model.fileName + ".part").delete()
        progress.getOrPut(model.fileName) { MutableStateFlow(ModelDownloadState.NotDownloaded) }.value = ModelDownloadState.NotDownloaded
    }
}

sealed class ModelDownloadState {
    data object NotDownloaded : ModelDownloadState()
    data class Downloading(val percent: Int, val downloadedBytes: Long) : ModelDownloadState()
    data class Downloaded(val path: String) : ModelDownloadState()
    data class Loaded(val path: String) : ModelDownloadState()
    data class Error(val message: String) : ModelDownloadState()
}
