package com.cartuchoengram

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File

private val Obsidian = Color(0xFF090B10)
private val CardSurface = Color(0xFF12161F)
private val ElevatedSurface = Color(0xFF19202D)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val Emerald = Color(0xFF00E676)
private val Amber = Color(0xFFFFC107)
private val ErrorRed = Color(0xFFFF5252)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)

@Composable
fun ImageGenScreen(
    deviceCaps: DeviceCapabilities,
    onNotify: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var localModels by remember { mutableStateOf(ImageGenManager.listLocalModels(context)) }
    var selectedModel by remember { mutableStateOf(localModels.firstOrNull()) }
    var prompt by remember { mutableStateOf("") }
    var fastMode by remember { mutableStateOf(true) }
    var steps by remember { mutableStateOf(6) }
    var sizePx by remember { mutableStateOf(256) }
    var cfgScale by remember { mutableStateOf(7.0f) }
    var showAdvanced by remember { mutableStateOf(false) }

    var isDownloading by remember { mutableStateOf<String?>(null) }
    var dlPercent by remember { mutableStateOf(0) }
    var dlLabel by remember { mutableStateOf("") }

    var isGenerating by remember { mutableStateOf(false) }
    var genStatus by remember { mutableStateOf("") }
    var genLog by remember { mutableStateOf("") }
    var generatedFile by remember { mutableStateOf<File?>(null) }
    var lastPromptUsed by remember { mutableStateOf("") }

    val sdBinary = remember { ImageGenManager.findSdBinary(context) }
    val ramGb = deviceCaps.totalRamMb / 1024f
    val defaultSpec = ImageGenManager.CATALOG.first()

    val ideas = remember {
        listOf(
            "Un gato astronauta en la luna",
            "Un bosque mágico de noche",
            "Un robot amigable en un escritorio",
        )
    }

    fun startGeneration(rawPrompt: String) {
        val text = rawPrompt.trim()
        val model = selectedModel
        if (model == null) {
            onNotify("Primero descarga el paquete de dibujo en el Paso 1")
            return
        }
        if (text.isEmpty()) {
            onNotify("Escribe qué imagen quieres crear")
            return
        }
        lastPromptUsed = text
        isGenerating = true
        genStatus = "Preparando lienzo (${sizePx}×${sizePx})..."
        genLog = ""
        scope.launch {
            val res = ImageGenManager.generate(
                context = context,
                modelFile = model,
                prompt = text,
                width = sizePx,
                height = sizePx,
                steps = steps,
                cfgScale = cfgScale,
                threads = EngineSettings.defaultThreads(),
                onLog = { line ->
                    genLog = line
                    if (line.contains("|") && line.contains("/")) {
                        genStatus = "Dibujando tu imagen..."
                    } else if (line.contains("sampling", ignoreCase = true)) {
                        genStatus = "Pintando detalles..."
                    } else if (line.contains("decoding", ignoreCase = true) || line.contains("vae", ignoreCase = true)) {
                        genStatus = "Revelando imagen final..."
                    }
                },
            )
            isGenerating = false
            genStatus = res.message
            if (res.success && res.imageFile != null) {
                generatedFile = res.imageFile
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Simple, friendly header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Crear imagen", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextMain)
                Text("Dibuja lo que imagines · Sin internet", fontSize = 12.sp, color = TextMuted)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
                modifier = Modifier.clickable { showAdvanced = !showAdvanced },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Opciones", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    Icon(
                        imageVector = if (showAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = TextMuted,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        // Scrollable chat-like canvas
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Step 1: If no model is downloaded yet, show ONE super clear card
            if (selectedModel == null) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Cyan.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StepPill("1", "Descarga el paquete de dibujo (solo una vez)")
                        Text(
                            text = "Tu tableta necesita el modelo de dibujo (~${defaultSpec.sizeMb} MB) para crear imágenes sin conexión.",
                            color = TextMuted,
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                        )
                        if (isDownloading == defaultSpec.id) {
                            LinearProgressIndicator(
                                progress = { dlPercent / 100f },
                                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                color = Cyan,
                                trackColor = Border,
                            )
                            Text(dlLabel, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        } else {
                            Button(
                                onClick = {
                                    isDownloading = defaultSpec.id
                                    dlPercent = 0
                                    dlLabel = "Iniciando..."
                                    scope.launch {
                                        val res = ImageGenManager.downloadModel(context, defaultSpec) { pct, mb, totalMb ->
                                            dlPercent = pct
                                            dlLabel = "$pct% · $mb / $totalMb MB"
                                        }
                                        isDownloading = null
                                        res.onSuccess { file ->
                                            localModels = ImageGenManager.listLocalModels(context)
                                            selectedModel = file
                                            onNotify("¡Listo para dibujar!")
                                        }.onFailure { err ->
                                            onNotify("No se pudo descargar: ${err.message}")
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Descargar paquete (${defaultSpec.sizeMb} MB)", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Friendly speed toggle (Rápida vs Detallada)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (fastMode) Cyan.copy(alpha = 0.14f) else CardSurface,
                    border = BorderStroke(1.dp, if (fastMode) Cyan else Border),
                    modifier = Modifier.weight(1f).clickable {
                        fastMode = true
                        sizePx = 256
                        steps = 6
                    },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Rápida", color = if (fastMode) Cyan else TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Ideal para esta tableta", color = TextMuted, fontSize = 11.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (!fastMode) Cyan.copy(alpha = 0.14f) else CardSurface,
                    border = BorderStroke(1.dp, if (!fastMode) Cyan else Border),
                    modifier = Modifier.weight(1f).clickable {
                        fastMode = false
                        sizePx = 384
                        steps = 10
                    },
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Detallada", color = if (!fastMode) Cyan else TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text("Más nítida (tarda más)", color = TextMuted, fontSize = 11.sp)
                    }
                }
            }

            // Collapsible advanced options (hidden by default so UI stays super simple)
            if (showAdvanced) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = if (sdBinary != null) "Motor local listo · RAM: ${String.format("%.1f", ramGb)} GB"
                            else "Motor sd-cli pendiente · RAM: ${String.format("%.1f", ramGb)} GB",
                            color = if (sdBinary != null) Emerald else Amber,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            listOf(256, 384, 512).forEach { sz ->
                                FilterChip(
                                    selected = sizePx == sz,
                                    onClick = { sizePx = sz },
                                    label = { Text("${sz}px") },
                                )
                            }
                            listOf(4, 6, 10, 16).forEach { st ->
                                FilterChip(
                                    selected = steps == st,
                                    onClick = {
                                        steps = st
                                        cfgScale = if (st <= 4) 1.0f else 7.0f
                                    },
                                    label = { Text("$st pasos") },
                                )
                            }
                        }
                        ImageGenManager.CATALOG.forEach { spec ->
                            val existing = localModels.firstOrNull { it.name == spec.fileName }
                            val isAct = existing != null && selectedModel?.absolutePath == existing.absolutePath
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable(enabled = existing != null) { selectedModel = existing },
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(spec.name, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${spec.sizeMb} MB · ${if (existing != null) (if (isAct) "Activo" else "Listo") else "No descargado"}", color = TextMuted, fontSize = 11.sp)
                                }
                                if (existing != null) {
                                    IconButton(onClick = {
                                        existing.delete()
                                        localModels = ImageGenManager.listLocalModels(context)
                                        if (selectedModel?.absolutePath == existing.absolutePath) selectedModel = localModels.firstOrNull()
                                    }) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = ErrorRed, modifier = Modifier.size(18.dp))
                                    }
                                } else {
                                    TextButton(
                                        onClick = {
                                            isDownloading = spec.id
                                            dlPercent = 0
                                            dlLabel = "Iniciando..."
                                            scope.launch {
                                                val res = ImageGenManager.downloadModel(context, spec) { pct, mb, totalMb ->
                                                    dlPercent = pct
                                                    dlLabel = "$pct% · $mb / $totalMb MB"
                                                }
                                                isDownloading = null
                                                res.onSuccess { file ->
                                                    localModels = ImageGenManager.listLocalModels(context)
                                                    selectedModel = file
                                                    onNotify("Descargado: ${spec.name}")
                                                }.onFailure { err ->
                                                    onNotify("Error: ${err.message}")
                                                }
                                            }
                                        },
                                        enabled = isDownloading == null,
                                    ) {
                                        Text("Bajar", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Chat-style generated image area OR clean starter ideas
            if (generatedFile == null && !isGenerating) {
                Spacer(Modifier.height(6.dp))
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Cyan.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Brush, contentDescription = null, tint = Cyan, modifier = Modifier.size(26.dp))
                    }
                    Text("¿Qué te gustaría dibujar hoy?", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                    Text("Toca una idea o escribe abajo como en un chat.", color = TextMuted, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    ideas.forEach { idea ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, Border),
                            modifier = Modifier.fillMaxWidth().clickable(enabled = !isGenerating) {
                                prompt = idea
                                if (selectedModel != null) startGeneration(idea)
                            },
                        ) {
                            Text(idea, color = TextMain, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                        }
                    }
                }
            } else {
                // User prompt bubble
                if (lastPromptUsed.isNotBlank()) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Surface(
                            shape = RoundedCornerShape(16.dp, 16.dp, 4.dp, 16.dp),
                            color = ElevatedSurface,
                            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.35f)),
                            modifier = Modifier.widthIn(max = 300.dp),
                        ) {
                            Text(lastPromptUsed, color = TextMain, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp))
                        }
                    }
                }

                // Assistant image bubble
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Border),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (isGenerating) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Cyan, strokeWidth = 2.dp)
                                Text(genStatus.ifBlank { "Dibujando..." }, color = Cyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            }
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)), color = Cyan, trackColor = Border)
                            if (genLog.isNotBlank()) {
                                Text(genLog, color = TextMuted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            generatedFile?.let { file ->
                                val bmp = remember(file.absolutePath) { BitmapFactory.decodeFile(file.absolutePath) }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = "Imagen creada localmente",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 220.dp, max = 380.dp)
                                            .clip(RoundedCornerShape(14.dp)),
                                        contentScale = ContentScale.Fit,
                                    )
                                }
                            }
                            if (genStatus.isNotBlank()) {
                                Text(genStatus, color = if (generatedFile != null) Emerald else Amber, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Standard chat composer at the bottom
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = prompt,
                onValueChange = { prompt = it },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                maxLines = 3,
                placeholder = { Text("Describe tu dibujo...", color = TextMuted) },
                colors = darkTextFieldColors(),
            )
            FilledIconButton(
                onClick = { startGeneration(prompt) },
                enabled = !isGenerating && prompt.isNotBlank(),
                modifier = Modifier.size(50.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Cyan,
                    contentColor = Obsidian,
                    disabledContainerColor = Border,
                    disabledContentColor = TextMuted,
                ),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = "Crear imagen")
            }
        }
    }
}

@Composable
private fun StepPill(number: String, title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            modifier = Modifier.size(24.dp).clip(CircleShape).background(Cyan.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(number, color = Cyan, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
        Text(title, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}
