package com.cartuchoengram

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class ImageModelSpec(
    val id: String,
    val name: String,
    val fileName: String,
    val url: String,
    val sizeMb: Int,
    val recommendedSteps: Int,
    val recommendedCfg: Float,
    val minRamGb: Float,
    val note: String,
)

data class ImageGenResult(
    val success: Boolean,
    val imageFile: File? = null,
    val elapsedMs: Long = 0L,
    val message: String = "",
)

/**
 * Real local image generation manager backed by `stable-diffusion.cpp` (`sd-cli`)
 * and quantized GGUF diffusion models stored on device Flash storage.
 *
 * Never simulates or fakes outputs: if the optional `sd-cli` native binary is not
 * present on the device, generation returns an honest actionable message.
 */
object ImageGenManager {
    val CATALOG = listOf(
        ImageModelSpec(
            id = "sd15_q4_0",
            name = "Stable Diffusion 1.5 (Q4_0)",
            fileName = "stable-diffusion-v1-5-pruned-emaonly-Q4_0.gguf",
            url = "https://huggingface.co/second-state/stable-diffusion-v1-5-GGUF/resolve/main/stable-diffusion-v1-5-pruned-emaonly-Q4_0.gguf",
            sizeMb = 1494,
            recommendedSteps = 12,
            recommendedCfg = 7.0f,
            minRamGb = 4.0f,
            note = "Más ligero (~1.49 GB). Ideal para probar SD 1.5 offline en 4–6 GB RAM.",
        ),
        ImageModelSpec(
            id = "sd_turbo_21_q4_0",
            name = "SD-Turbo 2.1 (Q4_0)",
            fileName = "stable-diffusion-v2-1-turbo-Q4_0.gguf",
            url = "https://huggingface.co/gpustack/stable-diffusion-v2-1-turbo-GGUF/resolve/main/stable-diffusion-v2-1-turbo-Q4_0.gguf",
            sizeMb = 2084,
            recommendedSteps = 4,
            recommendedCfg = 1.0f,
            minRamGb = 6.0f,
            note = "Destilado (solo 1–4 pasos, CFG=1.0). Requiere más RAM (~6 GB+ recomendado).",
        ),
    )

    fun modelsDir(context: Context): File = File(context.filesDir, "sd_models").apply { mkdirs() }
    fun outputsDir(context: Context): File = File(context.filesDir, "sd_outputs").apply { mkdirs() }

    /**
     * Locates an installed `stable-diffusion.cpp` executable (`libsd_cli.so` or `files/bin/sd-cli`).
     */
    fun findSdBinary(context: Context): File? {
        val candidates = listOf(
            File(context.applicationInfo.nativeLibraryDir, "libsd_cli.so"),
            File(context.filesDir, "bin/sd-cli"),
        )
        return candidates.firstOrNull { it.exists() && it.canExecute() }
    }

    fun listLocalModels(context: Context): List<File> =
        modelsDir(context).listFiles()
            ?.filter { it.isFile && it.name.lowercase().endsWith(".gguf") && ModelDownloadManager.isValidGgufFile(it) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun buildCommand(
        binaryPath: String,
        modelPath: String,
        prompt: String,
        outputPath: String,
        width: Int = 512,
        height: Int = 512,
        steps: Int = 4,
        cfgScale: Float = 1.0f,
        threads: Int = 4,
    ): List<String> {
        val safeW = width.coerceIn(256, 768)
        val safeH = height.coerceIn(256, 768)
        val safeSteps = steps.coerceIn(1, 30)
        val safeThreads = threads.coerceIn(1, 8)
        return listOf(
            binaryPath,
            "-m", modelPath,
            "-p", prompt.trim(),
            "--steps", safeSteps.toString(),
            "--cfg-scale", String.format(java.util.Locale.US, "%.1f", cfgScale.coerceIn(1.0f, 12.0f)),
            "-W", safeW.toString(),
            "-H", safeH.toString(),
            "-t", safeThreads.toString(),
            "-o", outputPath,
        )
    }

    suspend fun downloadModel(
        context: Context,
        spec: ImageModelSpec,
        onProgress: (percent: Int, downloadedMb: Long, totalMb: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dest = File(modelsDir(context), spec.fileName)
            val part = File(modelsDir(context), "${spec.fileName}.part")
            var currentUrl = spec.url
            var conn: HttpURLConnection? = null
            repeat(8) {
                val c = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20_000
                    readTimeout = 60_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", "CartuchoIA-Android/1.1.0")
                }
                val code = c.responseCode
                if (code in 300..399) {
                    val loc = c.getHeaderField("Location")
                    c.disconnect()
                    require(!loc.isNullOrBlank()) { "Redirección sin Location ($code)" }
                    currentUrl = URL(URL(currentUrl), loc).toString()
                } else if (code in 200..299) {
                    conn = c
                    return@repeat
                } else {
                    c.disconnect()
                    throw IllegalStateException("HTTP $code al descargar ${spec.name}")
                }
            }
            val activeConn = conn ?: throw IllegalStateException("Demasiadas redirecciones")
            try {
                val total = activeConn.contentLengthLong.coerceAtLeast(spec.sizeMb.toLong() * 1024L * 1024L)
                activeConn.inputStream.use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(256 * 1024)
                        var downloaded = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            downloaded += n
                            val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct, downloaded / (1024L * 1024L), total / (1024L * 1024L))
                            }
                        }
                        out.flush()
                    }
                }
                if (!ModelDownloadManager.isValidGgufFile(part)) {
                    part.delete()
                    throw IllegalStateException("El archivo descargado no tiene cabecera GGUF válida")
                }
                if (dest.exists()) dest.delete()
                part.renameTo(dest)
                dest
            } finally {
                activeConn.disconnect()
            }
        }
    }

    suspend fun generate(
        context: Context,
        modelFile: File,
        prompt: String,
        width: Int,
        height: Int,
        steps: Int,
        cfgScale: Float,
        threads: Int,
        onLog: (String) -> Unit,
    ): ImageGenResult = withContext(Dispatchers.IO) {
        val binary = findSdBinary(context)
            ?: return@withContext ImageGenResult(
                success = false,
                message = "Motor local stable-diffusion.cpp (sd-cli) no instalado todavía en este APK. " +
                    "Puedes descargar el modelo GGUF aquí mismo e instalar el binario sd-cli opcional en files/bin/sd-cli.",
            )
        if (!modelFile.exists() || !ModelDownloadManager.isValidGgufFile(modelFile)) {
            return@withContext ImageGenResult(
                success = false,
                message = "El modelo GGUF de imagen no es válido o no existe.",
            )
        }
        val outFile = File(outputsDir(context), "cartucho_img_${System.currentTimeMillis()}.png")
        val cmd = buildCommand(
            binaryPath = binary.absolutePath,
            modelPath = modelFile.absolutePath,
            prompt = prompt,
            outputPath = outFile.absolutePath,
            width = width,
            height = height,
            steps = steps,
            cfgScale = cfgScale,
            threads = threads,
        )
        val t0 = System.currentTimeMillis()
        try {
            val proc = ProcessBuilder(cmd)
                .redirectErrorStream(true)
                .start()
            proc.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    if (line.isNotBlank()) onLog(line.take(140))
                }
            }
            val code = proc.waitFor()
            val elapsed = System.currentTimeMillis() - t0
            if (code == 0 && outFile.exists() && outFile.length() > 128L) {
                ImageGenResult(true, outFile, elapsed, "Imagen generada en ${elapsed / 1000.0} s")
            } else {
                ImageGenResult(false, null, elapsed, "sd-cli terminó con código $code")
            }
        } catch (e: Exception) {
            ImageGenResult(false, null, System.currentTimeMillis() - t0, "Error ejecutando sd-cli: ${e.message}")
        }
    }
}
