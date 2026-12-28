package com.cartuchoengram

import com.cartuchoengram.nativebridge.EngramNative
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class ChatViewModelTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun gguf_header_reader_parses_v3_and_rejects_invalid() {
        val valid = tempFolder.newFile("valid_v3.gguf")
        val buf = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('G'.code.toByte()).put('G'.code.toByte()).put('U'.code.toByte()).put('F'.code.toByte())
        buf.putInt(3)      // GGUF v3
        buf.putLong(312L)  // tensor count
        buf.putLong(42L)   // kv count
        valid.writeBytes(buf.array())

        val info = ModelDownloadManager.readGgufHeader(valid)
        assertNotNull(info)
        assertEquals(3, info!!.version)
        assertEquals(312L, info.tensorCount)
        assertEquals(42L, info.kvCount)
        assertTrue(ModelDownloadManager.isValidGgufFile(valid))

        val invalid = tempFolder.newFile("html_error.gguf")
        invalid.writeText("<html>404 Not Found</html>" + "x".repeat(100))
        assertNull(ModelDownloadManager.readGgufHeader(invalid))
        assertFalse(ModelDownloadManager.isValidGgufFile(invalid))
    }

    @Test
    fun prompt_builder_formats_multiturn_and_strips_old_thinking() {
        val history = listOf(
            ChatMessage("user", "Hola, me llamo Kevin", 1L),
            ChatMessage("assistant", "<think>Pensando...</think>¡Hola Kevin!", 2L),
        )
        val noThinkPrompt = PromptBuilder.buildConversationPrompt(history, "¿Cómo me llamo?", enableThinking = false)
        assertTrue(noThinkPrompt.contains("Hola, me llamo Kevin"))
        assertTrue(noThinkPrompt.contains("¡Hola Kevin!"))
        assertFalse(noThinkPrompt.contains("Pensando..."))
        assertTrue(noThinkPrompt.endsWith("<think>\n\n</think>\n\n"))

        val thinkPrompt = PromptBuilder.buildConversationPrompt(history, "¿Cómo me llamo?", enableThinking = true)
        assertFalse(thinkPrompt.contains("/no_think"))
        assertTrue(thinkPrompt.endsWith("<|im_start|>assistant\n"))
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
    fun engine_settings_defaults_to_no_think_and_1024_ctx() {
        val settings = EngineSettings()
        assertEquals(1024, settings.nCtx)
        assertFalse(settings.enableThinking)
        assertEquals(SystemEngramProfile.DIRECTO.id, settings.systemProfile)
        assertTrue(settings.nCtx in EngramNative.SUPPORTED_CTX)
    }

    @Test
    fun system_engram_profile_injects_role_and_cartridge_tag() {
        val p = PromptBuilder.buildConversationPrompt(
            history = emptyList(),
            latestUserPrompt = "¿Qué hacer ante una quemadura leve?",
            enableThinking = false,
            systemProfile = SystemEngramProfile.CARTUCHO.id,
            activeCartridgeName = "Guía práctica",
            flashContext = "Enfría la zona con agua corriente limpia durante 10 a 20 minutos.",
        )
        assertTrue(p.contains("Guía práctica"))
        assertTrue(p.contains("10 a 20 minutos"))

        val custom = PromptBuilder.buildConversationPrompt(
            history = emptyList(),
            latestUserPrompt = "Hola",
            enableThinking = false,
            systemProfile = SystemEngramProfile.PROMPT.id,
            customPrompt = "Responde siempre en verso.",
        )
        assertTrue(custom.contains("Responde siempre en verso."))

        val fallback = SystemEngramProfile.fromId("unknown_id")
        assertEquals(SystemEngramProfile.DIRECTO, fallback)
    }

    @Test
    fun flash_engram_facts_writes_retrieves_and_runs_swap_benchmark() {
        val cartDir = tempFolder.newFolder("kyberos_test.engram")
        val doc = """
            # Manual de Prueba
            El consumo nominal del Núcleo Kyberos MK-IV es de 312 vatios a 48 voltios.
            La frecuencia principal de comunicaciones es 731.45 MHz con latencia de 27 milisegundos.
            El código de error W88 indica presión criogénica alta.
        """.trimIndent()
        val count = FlashEngramFacts.writeFacts(cartDir.absolutePath, doc)
        assertEquals(3, count)

        val hit = FlashEngramFacts.retrieve(cartDir.absolutePath, "¿Cuál es el consumo nominal de Kyberos MK-IV?")
        assertTrue(hit.matchedCount >= 1)
        assertTrue(hit.combinedText.contains("312 vatios"))

        val prompt = PromptBuilder.buildConversationPrompt(
            history = emptyList(),
            latestUserPrompt = "¿Cuál es el consumo nominal?",
            enableThinking = false,
            systemProfile = SystemEngramProfile.CARTUCHO.id,
            activeCartridgeName = "Kyberos Manual",
            flashContext = hit.combinedText,
        )
        assertTrue(prompt.contains("[Datos del cartucho]"))
        assertTrue(prompt.contains("312 vatios"))

        val benchDir = tempFolder.newFolder("bench_cache")
        val report = FlashEngramFacts.runOnDeviceSwapBenchmark(benchDir)
        assertEquals(16, report.slabMb)
        assertEquals(1, report.ramCacheMb)
        assertTrue(report.hitRatePct > 30.0)
        assertTrue(report.p50Us >= 0.0)
    }

    @Test
    fun image_gen_manager_builds_valid_sd_cli_command_and_catalog() {
        assertTrue(ImageGenManager.CATALOG.isNotEmpty())
        assertTrue(ImageGenManager.CATALOG.all { it.url.startsWith("https://huggingface.co/") && it.url.endsWith(".gguf") })

        val cmd = ImageGenManager.buildCommand(
            binaryPath = "/data/user/0/com.cartuchoengram/files/bin/sd-cli",
            modelPath = "/tmp/sd15.gguf",
            prompt = "a minimalist microchip on obsidian desk",
            outputPath = "/tmp/out.png",
            width = 512,
            height = 512,
            steps = 4,
            cfgScale = 1.0f,
            threads = 4,
        )
        assertEquals("/data/user/0/com.cartuchoengram/files/bin/sd-cli", cmd[0])
        assertTrue(cmd.contains("-m"))
        assertTrue(cmd.contains("--steps"))
        assertTrue(cmd.contains("4"))
        assertTrue(cmd.contains("-o"))
    }

    @Test
    fun native_load_safe_returns_clean_error_when_jni_absent_on_jvm() {
        val res = EngramNative.loadModelSafe("/nonexistent/model.gguf", 4, 1024)
        assertFalse(res.success)
        assertTrue(res.message.isNotBlank())
    }
}
