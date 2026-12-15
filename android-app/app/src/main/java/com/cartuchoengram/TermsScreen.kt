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

private val Obsidian = Color(0xFF090B10)
private val CardSurface = Color(0xFF12161F)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)

@Composable
fun TermsScreen(onAccept: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Cartucho IA",
            color = Cyan,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
        Text(
            text = "Términos y privacidad local",
            style = MaterialTheme.typography.headlineSmall,
            color = TextMain,
            fontWeight = FontWeight.Bold,
        )

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = "Cartucho IA ejecuta modelos GGUF 100% en tu dispositivo mediante llama.cpp. " +
                        "Tus conversaciones y cartuchos .engram nunca salen del teléfono.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMain,
                    lineHeight = 22.sp,
                )
                Text(
                    text = "Al continuar aceptas:\n" +
                        "• Usar los modelos locales de forma responsable y legal.\n" +
                        "• Verificar siempre información crítica, ya que los modelos pequeños pueden cometer errores.\n" +
                        "• Descargar modelos open-source desde Hugging Face o importar tus propios archivos .gguf.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextMuted,
                    lineHeight = 22.sp,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { accepted = !accepted }
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = accepted,
                onCheckedChange = { accepted = it },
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
            onClick = { if (accepted) onAccept() },
            enabled = accepted,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Cyan,
                contentColor = Obsidian,
                disabledContainerColor = Border,
                disabledContentColor = TextMuted,
            ),
        ) {
            Text("Entendido y continuar", fontWeight = FontWeight.Bold)
        }
    }
}
