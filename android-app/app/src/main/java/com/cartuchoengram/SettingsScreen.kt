package com.cartuchoengram

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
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
private val Cyan = Color(0xFFF5F5F7)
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
    val activeProfileObj = remember(systemProfile) { SystemEngramProfile.fromId(systemProfile) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isRunningBench by remember { mutableStateOf(false) }
    var swapReport by remember { mutableStateOf<OnDeviceSwapReport?>(null) }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Obsidian,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Regresar", tint = TextMain)
                }
                Text(
                    text = "Ajustes",
                    style = MaterialTheme.typography.titleLarge,
                    color = TextMain,
                    fontWeight = FontWeight.Bold,
                )
            }

            // Tools moved cleanly out of the bottom bar (ChatGPT / Claude / WeChat pattern)
            if (onOpenLibrary != null || onOpenForge != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Border),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        if (onOpenLibrary != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenLibrary() }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Modelos y cartuchos", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text("Descargar o cambiar tu asistente", color = TextMuted, fontSize = 12.sp)
                                }
                                Text("Abrir", color = TextMuted, fontSize = 12.sp)
                            }
                        }
                        if (onOpenLibrary != null && onOpenForge != null) {
                            HorizontalDivider(color = Border, thickness = 0.5.dp)
                        }
                        if (onOpenForge != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenForge() }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Crear cartucho", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text("Añade tus propios PDF o textos", color = TextMuted, fontSize = 12.sp)
                                }
                                Text("Abrir", color = TextMuted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // System-Engram profile selector (replaces hardcoded system prompt)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Forma de responder", color = TextMain, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SystemEngramProfile.entries.forEach { profile ->
                            val selected = systemProfile == profile.id
                            FilterChip(
                                selected = selected,
                                onClick = { systemProfile = profile.id },
                                label = { Text(profile.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Cyan.copy(alpha = 0.18f),
                                    selectedLabelColor = Cyan,
                                    containerColor = Obsidian,
                                    labelColor = TextMuted,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = Border,
                                    selectedBorderColor = Cyan,
                                ),
                            )
                        }
                    }
                    Text(
                        text = activeProfileObj.shortHint,
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
            }

            // Temperature
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Creatividad", color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text(String.format("%.2f", temperature), color = Cyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = temperature,
                        onValueChange = { temperature = it },
                        valueRange = 0.0f..1.5f,
                        colors = SliderDefaults.colors(
                            activeTrackColor = Cyan,
                            inactiveTrackColor = Border,
                            thumbColor = Cyan,
                        ),
                    )
                    Text(
                        text = "Izquierda: respuestas más exactas · Derecha: más creativas",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
            }

            // Context size (FilterChips instead of buggy permanently-open DropdownMenu)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Memoria de conversación", color = TextMain, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        EngramNative.SUPPORTED_CTX.forEach { ctxOption ->
                            val selected = nCtx == ctxOption
                            val friendlyLabel = when (ctxOption) {
                                512 -> "Corta"
                                1024 -> "Normal"
                                2048 -> "Larga"
                                else -> "Muy larga"
                            }
                            FilterChip(
                                selected = selected,
                                onClick = { nCtx = ctxOption },
                                label = { Text(friendlyLabel) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = Cyan.copy(alpha = 0.18f),
                                    selectedLabelColor = Cyan,
                                    containerColor = Obsidian,
                                    labelColor = TextMuted,
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = selected,
                                    borderColor = Border,
                                    selectedBorderColor = Cyan,
                                ),
                            )
                        }
                    }
                    Text(
                        text = "Si el teléfono tiene poca memoria RAM, usa «Corta» o «Normal».",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
                }
            }

            // Max tokens
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Largo máximo de respuesta", color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text("$maxTokens", color = Cyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = maxTokens.toFloat(),
                        onValueChange = { maxTokens = ((it.toInt() + 16) / 32) * 32 },
                        valueRange = 64f..1024f,
                        colors = SliderDefaults.colors(
                            activeTrackColor = Cyan,
                            inactiveTrackColor = Border,
                            thumbColor = Cyan,
                        ),
                    )
                }
            }

            // CPU threads
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Velocidad (núcleos CPU)", color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text("$nThreads / $maxThreads", color = Cyan, fontWeight = FontWeight.Bold)
                    }
                    Slider(
                        value = nThreads.toFloat(),
                        onValueChange = { nThreads = it.toInt().coerceIn(1, maxThreads) },
                        valueRange = 1f..maxThreads.toFloat(),
                        colors = SliderDefaults.colors(
                            activeTrackColor = Cyan,
                            inactiveTrackColor = Border,
                            thumbColor = Cyan,
                        ),
                    )
                }
            }

            // Real-time reasoning toggle (default OFF = "No razonar")
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = if (enableThinking) "Mostrar cómo piensa: Activado" else "Mostrar cómo piensa: Apagado",
                            color = TextMain,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Permite ver el razonamiento paso a paso antes de responder.",
                            color = TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = enableThinking,
                        onCheckedChange = { enableThinking = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Obsidian,
                            checkedTrackColor = Cyan,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Border,
                        ),
                    )
                }
            }

            // Token monitor toggle
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Datos técnicos en el chat", color = TextMain, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Muestra velocidad, memoria y estado del cartucho.",
                            color = TextMuted,
                            fontSize = 12.sp,
                        )
                    }
                    Switch(
                        checked = showTokenMonitor,
                        onCheckedChange = onTokenMonitorChanged,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Obsidian,
                            checkedTrackColor = Cyan,
                            uncheckedThumbColor = TextMuted,
                            uncheckedTrackColor = Border,
                        ),
                    )
                }
            }

            // On-device Flash-Engram Swap Lab (tests this phone's real Flash <-> RAM LRU speed)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Laboratorio Flash-Engram (este teléfono)", color = TextMain, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Prueba real de swap INT4 en tu almacenamiento (16 MB Flash / 1 MB caché RAM = 16x menos RAM, 4 cabezas/token).",
                        color = TextMuted,
                        fontSize = 12.sp,
                    )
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
                        border = BorderStroke(1.dp, Cyan.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(
                            if (isRunningBench) "Midiendo Flash ↔ RAM..." else "Ejecutar prueba Flash-Engram",
                            color = Cyan,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    swapReport?.let { r ->
                        Text(
                            text = "Tabla INT4: ${r.slabMb} MB (${String.format("%.1f", r.effectiveParamsMillions)}M params) · Caché RAM: ${r.ramCacheMb} MB\n" +
                                "Hit-rate LRU: ${String.format("%.1f", r.hitRatePct)}% · P50: ${String.format("%.0f", r.p50Us)} µs · P95: ${String.format("%.0f", r.p95Us)} µs\n" +
                                "Overhead estimado sobre 20 tok/s: ${String.format("%.2f", r.projected2BOverheadPct)}%",
                            color = Cyan,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }

            Button(
                onClick = {
                    onSettingsChanged(
                        EngineSettings(
                            nCtx = nCtx,
                            temperature = temperature,
                            maxTokens = maxTokens,
                            nThreads = nThreads,
                            enableThinking = enableThinking,
                            systemProfile = systemProfile,
                        )
                    )
                    onClose()
                },
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
            ) {
                Text("Aplicar y cerrar", fontWeight = FontWeight.Bold)
            }
        }
    }
}
