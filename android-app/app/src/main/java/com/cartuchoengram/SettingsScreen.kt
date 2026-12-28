package com.cartuchoengram

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cartuchoengram.nativebridge.EngramNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Obsidian = Color(0xFF111111)
private val CardSurface = Color(0xFF1B1B1D)
private val Border = Color(0xFF2C2C30)
private val Accent = Color(0xFFF5F5F7)
private val TextMain = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFFA1A1AA)

@Composable
fun SettingsScreen(
    engineSettings: EngineSettings,
    onSettingsChanged: (EngineSettings) -> Unit,
    onClose: () -> Unit,
    showTokenMonitor: Boolean,
    onTokenMonitorChanged: (Boolean) -> Unit,
    onOpenLibrary: (() -> Unit)? = null,
    onOpenForge: (() -> Unit)? = null,
) {
    BackHandler(onBack = onClose)

    var temperature by remember(engineSettings.temperature) { mutableStateOf(engineSettings.temperature) }
    var nCtx by remember(engineSettings.nCtx) { mutableStateOf(engineSettings.nCtx) }
    var maxTokens by remember(engineSettings.maxTokens) { mutableStateOf(engineSettings.maxTokens) }
    val maxThreads = remember { EngineSettings.maxThreads() }
    var nThreads by remember(engineSettings.nThreads) { mutableStateOf(engineSettings.nThreads.coerceIn(1, maxThreads)) }
    var enableThinking by remember(engineSettings.enableThinking) { mutableStateOf(engineSettings.enableThinking) }
    var systemProfile by remember(engineSettings.systemProfile) { mutableStateOf(engineSettings.systemProfile) }
    var customPrompt by remember(engineSettings.customPrompt) { mutableStateOf(engineSettings.customPrompt) }
    var showAdvanced by remember { mutableStateOf(false) }

    val activeProfileObj = remember(systemProfile) { SystemEngramProfile.fromId(systemProfile) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isRunningBench by remember { mutableStateOf(false) }
    var swapReport by remember { mutableStateOf<OnDeviceSwapReport?>(null) }

    fun saveNow() {
        onSettingsChanged(
            EngineSettings(
                nCtx = nCtx,
                temperature = temperature,
                maxTokens = maxTokens,
                nThreads = nThreads,
                enableThinking = enableThinking,
                systemProfile = systemProfile,
                customPrompt = customPrompt,
            )
        )
    }

    Surface(modifier = Modifier.fillMaxSize(), color = Obsidian) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Regresar", tint = TextMain)
                }
                Text("Ajustes", style = MaterialTheme.typography.titleLarge, color = TextMain, fontWeight = FontWeight.Bold)
            }

            // 1. Primary actions (Models & Cartridges)
            if (onOpenLibrary != null || onOpenForge != null) {
                Surface(shape = RoundedCornerShape(8.dp), color = CardSurface, border = BorderStroke(1.dp, Border)) {
                    Column(Modifier.fillMaxWidth()) {
                        if (onOpenLibrary != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenLibrary() }.padding(horizontal = 16.dp, vertical = 15.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Modelos y cartuchos", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text("Descargar o cambiar tu asistente", color = TextMuted, fontSize = 12.sp)
                                }
                                Text("Abrir", color = TextMuted, fontSize = 13.sp)
                            }
                        }
                        if (onOpenLibrary != null && onOpenForge != null) {
                            HorizontalDivider(color = Border, thickness = 0.5.dp)
                        }
                        if (onOpenForge != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenForge() }.padding(horizontal = 16.dp, vertical = 15.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Crear cartucho", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                                    Text("Añade tus propios PDF o textos", color = TextMuted, fontSize = 12.sp)
                                }
                                Text("Abrir", color = TextMuted, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // 2. Simple 3-way mode: Directo | Cartucho | Prompt
            Surface(shape = RoundedCornerShape(8.dp), color = CardSurface, border = BorderStroke(1.dp, Border)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Forma de responder", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SystemEngramProfile.entries.forEach { profile ->
                            val selected = systemProfile == profile.id
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    systemProfile = profile.id
                                    saveNow()
                                },
                                modifier = Modifier.weight(1f),
                                label = {
                                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                        Text(profile.label, fontSize = 13.sp)
                                    }
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Accent.copy(alpha = 0.16f),
                                    selectedLabelColor = Accent,
                                    containerColor = Obsidian,
                                    labelColor = TextMuted,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = Border,
                                    selectedBorderColor = Accent,
                                ),
                            )
                        }
                    }
                    Text(activeProfileObj.shortHint, color = TextMuted, fontSize = 12.sp)

                    if (systemProfile == SystemEngramProfile.PROMPT.id) {
                        OutlinedTextField(
                            value = customPrompt,
                            onValueChange = {
                                customPrompt = it
                                saveNow()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 3,
                            maxLines = 6,
                            placeholder = { Text("Escribe cómo quieres que responda...", color = TextMuted) },
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = Border,
                                focusedTextColor = TextMain,
                                unfocusedTextColor = TextMain,
                                cursorColor = Accent,
                            ),
                        )
                    }
                }
            }

            // 3. Collapsible Advanced Options (keeps main Settings screen super clean!)
            Surface(shape = RoundedCornerShape(8.dp), color = CardSurface, border = BorderStroke(1.dp, Border)) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showAdvanced = !showAdvanced }
                            .padding(horizontal = 16.dp, vertical = 15.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Configuración avanzada", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("Creatividad, memoria, velocidad y pruebas", color = TextMuted, fontSize = 12.sp)
                        }
                        Icon(
                            imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = TextMuted,
                        )
                    }

                    if (showAdvanced) {
                        HorizontalDivider(color = Border, thickness = 0.5.dp)
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            // Creatividad
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Creatividad", color = TextMain, fontWeight = FontWeight.Medium)
                                    Text(String.format("%.2f", temperature), color = Accent, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = temperature,
                                    onValueChange = { temperature = it },
                                    valueRange = 0.0f..1.5f,
                                    colors = SliderDefaults.colors(activeTrackColor = Accent, inactiveTrackColor = Border, thumbColor = Accent),
                                )
                                Text("Izquierda: más exacto · Derecha: más creativo", color = TextMuted, fontSize = 12.sp)
                            }

                            // Memoria de conversación
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Memoria de conversación", color = TextMain, fontWeight = FontWeight.Medium)
                                Row(
                                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    EngramNative.SUPPORTED_CTX.forEach { ctxOption ->
                                        val selected = nCtx == ctxOption
                                        val friendly = when (ctxOption) {
                                            512 -> "Corta"
                                            1024 -> "Normal"
                                            2048 -> "Larga"
                                            else -> "Muy larga"
                                        }
                                        FilterChip(
                                            selected = selected,
                                            onClick = { nCtx = ctxOption },
                                            label = { Text(friendly) },
                                            colors = FilterChipDefaults.filterChipColors(
                                                selectedContainerColor = Accent.copy(alpha = 0.16f),
                                                selectedLabelColor = Accent,
                                                containerColor = Obsidian,
                                                labelColor = TextMuted,
                                            ),
                                            border = FilterChipDefaults.filterChipBorder(
                                                enabled = true,
                                                selected = selected,
                                                borderColor = Border,
                                                selectedBorderColor = Accent,
                                            ),
                                        )
                                    }
                                }
                            }

                            // Largo máximo
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Largo máximo de respuesta", color = TextMain, fontWeight = FontWeight.Medium)
                                    Text("$maxTokens", color = Accent, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = maxTokens.toFloat(),
                                    onValueChange = { maxTokens = ((it.toInt() + 16) / 32) * 32 },
                                    valueRange = 64f..1024f,
                                    colors = SliderDefaults.colors(activeTrackColor = Accent, inactiveTrackColor = Border, thumbColor = Accent),
                                )
                            }

                            // Velocidad CPU
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Velocidad (núcleos CPU)", color = TextMain, fontWeight = FontWeight.Medium)
                                    Text("$nThreads / $maxThreads", color = Accent, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = nThreads.toFloat(),
                                    onValueChange = { nThreads = it.toInt().coerceIn(1, maxThreads) },
                                    valueRange = 1f..maxThreads.toFloat(),
                                    colors = SliderDefaults.colors(activeTrackColor = Accent, inactiveTrackColor = Border, thumbColor = Accent),
                                )
                            }

                            // Mostrar cómo piensa
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text("Mostrar cómo piensa", color = TextMain, fontWeight = FontWeight.Medium)
                                    Text("Ver razonamiento paso a paso", color = TextMuted, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = enableThinking,
                                    onCheckedChange = { enableThinking = it },
                                    colors = SwitchDefaults.colors(checkedThumbColor = Obsidian, checkedTrackColor = Accent, uncheckedThumbColor = TextMuted, uncheckedTrackColor = Border),
                                )
                            }

                            // Datos técnicos
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                                    Text("Datos técnicos en el chat", color = TextMain, fontWeight = FontWeight.Medium)
                                    Text("Velocidad y memoria del cartucho", color = TextMuted, fontSize = 12.sp)
                                }
                                Switch(
                                    checked = showTokenMonitor,
                                    onCheckedChange = onTokenMonitorChanged,
                                    colors = SwitchDefaults.colors(checkedThumbColor = Obsidian, checkedTrackColor = Accent, uncheckedThumbColor = TextMuted, uncheckedTrackColor = Border),
                                )
                            }

                            // Laboratorio Flash-Engram
                            OutlinedButton(
                                onClick = {
                                    if (!isRunningBench) {
                                        isRunningBench = true
                                        scope.launch {
                                            swapReport = withContext(Dispatchers.IO) {
                                                FlashEngramFacts.runOnDeviceSwapBenchmark(context.cacheDir)
                                            }
                                            isRunningBench = false
                                        }
                                    }
                                },
                                enabled = !isRunningBench,
                                modifier = Modifier.fillMaxWidth(),
                                border = BorderStroke(1.dp, Border),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    if (isRunningBench) "Midiendo velocidad..." else "Probar velocidad Flash-Engram",
                                    color = TextMain,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            swapReport?.let { r ->
                                Text(
                                    text = "Tabla INT4: ${r.slabMb} MB (${String.format("%.1f", r.effectiveParamsMillions)}M) · RAM: ${r.ramCacheMb} MB · " +
                                        "Hit: ${String.format("%.1f", r.hitRatePct)}% · P50: ${String.format("%.0f", r.p50Us)} µs",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                )
                            }

                            Button(
                                onClick = {
                                    saveNow()
                                    onClose()
                                },
                                modifier = Modifier.fillMaxWidth().height(46.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Obsidian),
                            ) {
                                Text("Guardar cambios", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}
