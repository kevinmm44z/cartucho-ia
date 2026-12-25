package com.cartuchoengram

import android.app.ActivityManager
import android.content.Context
import android.os.StatFs

data class DeviceCapabilities(
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val cpuCores: Int,
) {
    val recommendedTier: String
        get() = when {
            totalRamMb >= 7000 -> "Óptimo (Qwen3.5-0.8B Q4_K_M + n_ctx 1024–2048)"
            totalRamMb >= 4500 -> "Medio (Qwen3.5-0.8B Q4_K_M + n_ctx 1024)"
            else -> "Ligero (SmolLM2-360M o n_ctx 512)"
        }

    fun canFitModel(sizeMb: Int): Boolean {
        val neededRamMb = (sizeMb * 1.45).toLong() + 300L
        val neededDiskMb = sizeMb.toLong() + 250L
        return availableRamMb >= neededRamMb * 0.65 && freeStorageMb >= neededDiskMb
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
