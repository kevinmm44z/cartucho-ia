package com.cartuchoengram

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object CartridgeSharer {
    fun zipCartridgeToCache(context: Context, cartridgeDirPath: String, displayName: String): File {
        val srcDir = File(cartridgeDirPath)
        require(srcDir.exists() && srcDir.isDirectory) { "Directorio de cartucho no encontrado" }

        val sharedDir = File(context.cacheDir, "shared").apply { mkdirs() }
        val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outZip = File(sharedDir, "$safeName.engram.zip")
        if (outZip.exists()) outZip.delete()

        ZipOutputStream(FileOutputStream(outZip)).use { zos ->
            srcDir.listFiles()?.forEach { child ->
                if (child.isFile) {
                    FileInputStream(child).use { fis ->
                        zos.putNextEntry(ZipEntry("${srcDir.name}/${child.name}"))
                        fis.copyTo(zos)
                        zos.closeEntry()
                    }
                }
            }
        }
        return outZip
    }

    fun shareZip(context: Context, zipFile: File, title: String) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            zipFile,
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Cartucho .engram: $title")
            putExtra(
                Intent.EXTRA_TEXT,
                "Cartucho de memoria externa .engram «$title» para Cartucho IA (100% offline).",
            )
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir cartucho .engram"))
    }
}
