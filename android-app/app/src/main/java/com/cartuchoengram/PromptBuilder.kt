package com.cartuchoengram

object PromptBuilder {
    /**
     * Formats recent conversation turns into a ChatML prompt using the active
     * [SystemEngramProfile] (instead of a hardcoded static system prompt) and
     * optionally tags the active `.engram` cartridge name.
     */
    fun buildConversationPrompt(
        history: List<ChatMessage>,
        latestUserPrompt: String,
        enableThinking: Boolean,
        maxTurns: Int = 6,
        systemProfile: String = SystemEngramProfile.DIRECTO.id,
        activeCartridgeName: String? = null,
        flashContext: String? = null,
        customPrompt: String? = null,
    ): String {
        val profile = SystemEngramProfile.fromId(systemProfile)
        val systemBuilder = StringBuilder()

        when (profile) {
            SystemEngramProfile.DIRECTO -> {
                systemBuilder.append("Responde de forma clara y útil en el idioma del usuario.")
            }
            SystemEngramProfile.CARTUCHO -> {
                systemBuilder.append("Prioriza los datos del cartucho de memoria seleccionado y sé exacto.")
                if (!activeCartridgeName.isNullOrBlank()) {
                    systemBuilder.append(" [Cartucho: ").append(activeCartridgeName).append("]")
                }
                if (!flashContext.isNullOrBlank()) {
                    systemBuilder.append("\n[Datos del cartucho]: ").append(flashContext)
                }
            }
            SystemEngramProfile.PROMPT -> {
                val userInstr = customPrompt?.trim().orEmpty()
                if (userInstr.isNotEmpty()) {
                    systemBuilder.append(userInstr)
                } else {
                    systemBuilder.append("Responde de forma clara y útil en el idioma del usuario.")
                }
            }
        }
        val systemText = systemBuilder.toString()

        val cleanHistory = history
            .filter { it.text.isNotBlank() && (it.role == "user" || it.role == "assistant") }
            .takeLast(maxTurns * 2)

        val sb = StringBuilder()
        sb.append("<|im_start|>system\n").append(systemText).append("<|im_end|>\n")

        for (msg in cleanHistory) {
            // Strip prior <think>...</think> blocks from assistant history to save mobile context
            val body = if (msg.role == "assistant") {
                stripThinking(msg.text)
            } else {
                msg.text.trim()
            }
            if (body.isNotEmpty()) {
                sb.append("<|im_start|>").append(msg.role).append("\n")
                sb.append(body).append("<|im_end|>\n")
            }
        }

        val userLine = if (enableThinking) latestUserPrompt.trim() else "${latestUserPrompt.trim()} /no_think"
        sb.append("<|im_start|>user\n").append(userLine).append("<|im_end|>\n")
        sb.append("<|im_start|>assistant\n")
        if (!enableThinking) {
            sb.append("<think>\n\n</think>\n\n")
        }
        return sb.toString()
    }

    fun stripThinking(raw: String): String {
        val start = raw.indexOf("<think>")
        if (start == -1) return raw.trim()
        val end = raw.indexOf("</think>", start + 7)
        return if (end == -1) {
            raw.substring(0, start).trim()
        } else {
            (raw.substring(0, start) + raw.substring(end + 8)).trim()
        }
    }
}
