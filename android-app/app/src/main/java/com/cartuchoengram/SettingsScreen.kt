package com.cartuchoengram

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Obsidian = Color(0xFF090B10)
private val Surface = Color(0xFF12161F)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)

@Composable
fun SettingsScreen(
    engineSettings: EngineSettings,
    onSettingsChanged: (EngineSettings) -> Unit,
    vararg onClose: () -> Unit,
    showTokenMonitor: Boolean,
    onTokenMonitorChanged: (Boolean) -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(Obsidian).padding(16.dp)) {
        Text(
            text = "Ajustes del motor",
            style = MaterialTheme.typography.titleLarge,
            color = TextMain,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 16.dp)
        )

        val nCtxOptions = listOf(1024, 2048, 4096)

        // Temperatura
        var temperature by remember(engineSettings.temperature) { mutableStateOf(engineSettings.temperature) }
        Slider(
            value = temperature,
            onValueChange = { temperature = it },
            valueRange = 0.0f..1.5f,
            onValueChangeFinished = {
                onSettingsChanged(engineSettings.copy(temperature = temperature))
            },
            colors = SliderDefaults.colors(activeTrackColor = Cyan, inactiveTrackColor = Border, thumbColor = Cyan)
        )
        Text(text = "Temperatura: ${String.format("%.1f", temperature)}", color = TextMain)
        Text(text = "0 = greedy · mayor = más creativo/aleatorio", color = TextMuted, fontSize = 12.sp)
        Spacer(modifier = Modifier.height(16.dp))

        // Contexto n_ctx
        Text(text = "Contexto (n_ctx)", style = MaterialTheme.typography.bodyMedium, color = TextMain, modifier = Modifier.padding(bottom = 8.dp))
        var nCtx by remember(engineSettings.nCtx) { mutableStateOf(engineSettings.nCtx) }
        DropdownMenu(
            expanded = true,
            onDismissRequest = { },
            modifier = Modifier.fillMaxWidth()
        ) {
            nCtxOptions.forEach { ctx ->
                DropdownMenuItem(
                    text = { Text(text = "$ctx tokens", color = TextMain) },
                    onClick = {
                        nCtx = ctx
                        onSettingsChanged(engineSettings.copy(nCtx = ctx))
                    }
                )
            }
        }
        Spacer(modifier = Modifier.height(16.dp))

        // Tokens máximos
        var maxTokens by remember(engineSettings.maxTokens) { mutableStateOf(engineSettings.maxTokens) }
        Slider(
            value = maxTokens.toFloat(),
            onValueChange = { maxTokens = it.toInt() },
            valueRange = 128f..2048f,
            onValueChangeFinished = {
                onSettingsChanged(engineSettings.copy(maxTokens = maxTokens))
            },
            colors = SliderDefaults.colors(activeTrackColor = Cyan, inactiveTrackColor = Border, thumbColor = Cyan)
        )
        Text(text = "Tokens máximos: $maxTokens", color = TextMain)
        Spacer(modifier = Modifier.height(16.dp))

        // Hilos CPU
        val maxThreads = Runtime.getRuntime().availableProcessors()
        var nThreads by remember(engineSettings.nThreads) { mutableStateOf(engineSettings.nThreads) }
        Slider(
            value = nThreads.toFloat(),
            onValueChange = { nThreads = it.toInt() },
            valueRange = 1f..maxThreads.toFloat(),
            onValueChangeFinished = {
                onSettingsChanged(engineSettings.copy(nThreads = nThreads))
            },
            colors = SliderDefaults.colors(activeTrackColor = Cyan, inactiveTrackColor = Border, thumbColor = Cyan)
        )
        Text(text = "Hilos CPU: $nThreads / $maxThreads", color = TextMain)
        Spacer(modifier = Modifier.height(24.dp))

        // Mostrar monitor de tokens (desactivado por defecto)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Switch(
                checked = showTokenMonitor,
                onCheckedChange = { onTokenMonitorChanged(it) },
                colors = SwitchDefaults.colors(uncheckedThumbColor = Border, checkedThumbColor = Cyan)
            )
            Column {
                Text(text = "Mostrar monitor de tokens", style = MaterialTheme.typography.bodyMedium, color = TextMain)
                Text(text = "Desactivado por defecto · telemetría oculta en el chat", style = MaterialTheme.typography.bodySmall, color = TextMuted)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        Button(
            onClick = { onClose.firstOrNull()?.invoke() },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
        ) {
            Text("Aplicar y cerrar")
        }
    }
}