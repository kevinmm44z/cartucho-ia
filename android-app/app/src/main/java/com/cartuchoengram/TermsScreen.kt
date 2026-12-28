package com.cartuchoengram

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Obsidian = Color(0xFF111111)
private val CardSurface = Color(0xFF1B1B1D)
private val Border = Color(0xFF2C2C30)
private val Cyan = Color(0xFFF5F5F7)
private val Emerald = Color(0xFF34D399)
private val TextMain = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFFA1A1AA)

@Composable
fun TermsScreen(onAccept: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Cartucho IA · v1.6.1 · Android 7–16",
            color = Cyan,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
        Text(
            text = "IA local + memoria externa portátil",
            style = MaterialTheme.typography.headlineSmall,
            color = TextMain,
            fontWeight = FontWeight.Bold,
        )

        // Intro explaining Kyberos Manual
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.4f)),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "¿Qué es el cartucho «Kyberos Manual»?",
                    color = Cyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Text(
                    text = "Kyberos Manual es un documento técnico ficticio sobre un dispositivo inventado " +
                        "(el Núcleo Kyberos MK-IV: 312 W, 48 V, 731.45 MHz) que viene precompilado como cartucho .engram.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMain,
                    lineHeight = 21.sp,
                )
                Text(
                    text = "Sirve para demostrar que una IA pequeña puede consultar conocimiento externo en disco " +
                        "sin copiar el manual en el prompt y sin reentrenar sus pesos. Puedes activar o desactivar " +
                        "el switch del cartucho (ON/OFF) en el Chat o compilar tus propios PDF/MD en Forja.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    lineHeight = 19.sp,
                )
            }
        }

        // Privacy & Terms
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Términos y privacidad 100% local",
                    color = TextMain,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                )
                Text(
                    text = "Los modelos GGUF se ejecutan localmente en tu teléfono mediante llama.cpp. " +
                        "Ningún texto ni documento sale del dispositivo.\n\n" +
                        "• Usa los modelos de forma responsable y legal.\n" +
                        "• Verifica siempre datos críticos: los modelos locales pueden cometer errores.\n" +
                        "• Puedes descargar Qwen3.5-0.8B (razonamiento) o Qwen2.5-0.5B desde Biblioteca, o importar tus propios .gguf.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextMuted,
                    lineHeight = 19.sp,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = !submitted) { accepted = !accepted }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = accepted,
                onCheckedChange = { if (!submitted) accepted = it },
                colors = CheckboxDefaults.colors(
                    uncheckedColor = Border,
                    checkedColor = Cyan,
                    checkmarkColor = Obsidian,
                ),
            )
            Text(
                text = "Acepto los términos y normas de uso",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMain,
            )
        }

        Button(
            onClick = {
                if (accepted && !submitted) {
                    submitted = true
                    onAccept()
                }
            },
            enabled = accepted && !submitted,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Emerald,
                contentColor = Obsidian,
                disabledContainerColor = Border,
                disabledContentColor = TextMuted,
            ),
        ) {
            Text(if (submitted) "Preparando..." else "Entendido y continuar", fontWeight = FontWeight.Bold)
        }
    }
}
