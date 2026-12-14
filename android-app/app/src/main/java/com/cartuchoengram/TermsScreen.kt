package com.cartuchoengram

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cartuchoengram.nativebridge.EngramNative

private val Obsidian = Color(0xFF090B10)
private val Surface = Color(0xFF12161F)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)

@Composable
fun TermsScreen(onAccept: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }
    var scrolled by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Términos y Normas de Uso",
            style = MaterialTheme.typography.titleLarge,
            color = TextMain,
            fontWeight = FontWeight.Bold
        )

        Text(
            text = """
            Cartucho IA es una app 100% local. Los modelos .gguf se descargan desde Hugging Face
            (repositorios open-source) y se ejecutan completamente en tu dispositivo; ningún texto
            sale del teléfono. Tú eres responsable del uso que le des a las respuestas generadas.
            """.trimIndent(),
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            lineHeight = 20.sp
        )

        Text(
            text = """
            Al continuar aceptas:
            • Usar los modelos de forma responsable y legal.
            • No compartir contenido generado que infrinja derechos de terceros.
            • Entender que la IA puede cometer errores; verifica información crítica.
            """.trimIndent(),
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            lineHeight = 20.sp
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = accepted,
                onCheckedChange = { accepted = it },
                colors = CheckboxDefaults.colors(uncheckedColor = Border, checkedColor = Cyan)
            )
            Text(
                text = "Acepto los términos y normas de uso",
                style = MaterialTheme.typography.bodyMedium,
                color = TextMain
            )
        }

        Button(
            onClick = { if (accepted) onAccept() },
            enabled = accepted,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (accepted) Cyan else Border,
                contentColor = if (accepted) Obsidian else TextMuted
            )
        ) {
            Text("Entendido y continuar")
        }
    }
}