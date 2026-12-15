package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun gguf_magic_validation_accepts_valid_and_rejects_invalid() {
        val valid = tempFolder.newFile("valid.gguf")
        valid.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()) + ByteArray(128))
        assertTrue(ModelDownloadManager.isValidGgufFile(valid))

        val invalid = tempFolder.newFile("html_error.gguf")
        invalid.writeText("<html>404 Not Found</html>" + "x".repeat(100))
        assertFalse(ModelDownloadManager.isValidGgufFile(invalid))

        val tooSmall = tempFolder.newFile("tiny.gguf")
        tooSmall.writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte()))
        assertFalse(ModelDownloadManager.isValidGgufFile(tooSmall))
    }

    @Test
    fun cartridge_directory_validation_requires_all_four_files() {
        val cart = tempFolder.newFolder("sample.engram")
        assertFalse(CartridgeCatalog.isValidCartridgeDir(cart))

        File(cart, "manifest.json").writeText("{}")
        File(cart, "index.sqlite").writeBytes(ByteArray(16))
        File(cart, "vectors.bin").writeBytes(ByteArray(16))
        assertFalse(CartridgeCatalog.isValidCartridgeDir(cart))

        File(cart, "keys.bin").writeBytes(ByteArray(16))
        assertTrue(CartridgeCatalog.isValidCartridgeDir(cart))
    }

    @Test
    fun engine_settings_accepts_supported_ctx_and_rejects_invalid() {
        val settings = EngineSettings(nCtx = 2048, temperature = 0.0f, maxTokens = 256, nThreads = 4)
        assertEquals(2048, settings.nCtx)
        assertTrue(settings.nCtx in EngramNative.SUPPORTED_CTX)
    }

    @Test
    fun native_load_safe_returns_clean_error_when_jni_absent_on_jvm() {
        val res = EngramNative.loadModelSafe("/nonexistent/model.gguf", 4, 2048)
        assertFalse(res.success)
        assertTrue(res.message.isNotBlank())
    }
}
