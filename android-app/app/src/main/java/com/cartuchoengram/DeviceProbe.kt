package com.cartuchoengram

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

enum class RamFitStatus {
    FITS,
    TIGHT,
    TOO_LARGE,
}

data class ModelRamAssessment(
    val status: RamFitStatus,
    val estimatedRamMb: Long,
    val availableRamMb: Long,
    val totalRamMb: Long,
    val shortBadge: String,
    val warningMessage: String,
)

data class DeviceCapabilities(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val cpuCores: Int,
) {
    val recommendedTier: String
        get() = when {
            totalRamMb >= 7000 -> "Óptimo (modelos 4B Q4_K_M + n_ctx 1024–2048)"
            totalRamMb >= 3500 -> "Medio (Qwen3.5-2B o 0.8B Q4_K_M + n_ctx 1024)"
            else -> "Ligero (Qwen2.5-0.5B o Qwen3.5-0.8B Q4_K_M + n_ctx 512)"
        }

    fun estimateRamMb(sizeMb: Int): Long = (sizeMb * 1.25).toLong() + 260L

    fun assessModelRam(sizeMb: Int): ModelRamAssessment {
        val neededRamMb = estimateRamMb(sizeMb)
        val hardLimitMb = (totalRamMb * 0.82).toLong()
        val status = when {
            neededRamMb > hardLimitMb || neededRamMb > (availableRamMb * 1.35).toLong() -> RamFitStatus.TOO_LARGE
            neededRamMb > (availableRamMb * 0.92).toLong() -> RamFitStatus.TIGHT
            else -> RamFitStatus.FITS
        }
        val shortBadge = when (status) {
            RamFitStatus.FITS -> "Cabe en tu RAM"
            RamFitStatus.TIGHT -> "Justo de RAM"
            RamFitStatus.TOO_LARGE -> "No cabe en tu RAM"
        }
        val warningMessage = when (status) {
            RamFitStatus.FITS -> "Compatible · ~${neededRamMb} MB RAM estimados (${availableRamMb} MB libres)"
            RamFitStatus.TIGHT -> "Justo de RAM (~${neededRamMb} MB req. · ${availableRamMb} MB libres). Cierra apps en segundo plano."
            RamFitStatus.TOO_LARGE -> "Advertencia: requiere ~${neededRamMb} MB de RAM y solo tienes ${availableRamMb} MB libres (${totalRamMb} MB totales). Puede cerrarse al cargar."
        }
        return ModelRamAssessment(
            status = status,
            estimatedRamMb = neededRamMb,
            availableRamMb = availableRamMb,
            totalRamMb = totalRamMb,
            shortBadge = shortBadge,
            warningMessage = warningMessage,
        )
    }

    fun canFitModel(sizeMb: Int): Boolean {
        val neededDiskMb = sizeMb.toLong() + 250L
        return assessModelRam(sizeMb).status != RamFitStatus.TOO_LARGE && freeStorageMb >= neededDiskMb
    }
}

object DeviceProbe {
    fun inspect(context: Context): DeviceCapabilities {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)

        val stat = StatFs(context.filesDir.absolutePath)
        val freeBytes = stat.availableBytes

        return DeviceCapabilities(
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            availableRamMb = memInfo.availMem / (1024L * 1024L),
            freeStorageMb = freeBytes / (1024L * 1024L),
            cpuCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
        )
    }
}
