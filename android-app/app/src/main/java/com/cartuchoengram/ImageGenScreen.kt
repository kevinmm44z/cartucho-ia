package com.cartuchoengram

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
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
    var steps by remember { mutableStateOf(4) }
    var sizePx by remember { mutableStateOf(512) }
    var cfgScale by remember { mutableStateOf(1.0f) }

    var isDownloading by remember { mutableStateOf<String?>(null) }
    var dlPercent by remember { mutableStateOf(0) }
    var dlLabel by remember { mutableStateOf("") }

    var isGenerating by remember { mutableStateOf(false) }
    var genStatus by remember { mutableStateOf("") }
    var generatedFile by remember { mutableStateOf<File?>(null) }

    val sdBinary = remember { ImageGenManager.findSdBinary(context) }
    val ramGb = deviceCaps.totalRamMb / 1024f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Imagen Local (SD.cpp)", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text(
            "Genera imágenes 100% offline usando modelos GGUF (SD 1.5 / SD-Turbo) con stable-diffusion.cpp.",
            color = TextMuted,
            fontSize = 13.sp,
        )

        // Engine & RAM honesty card
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, if (sdBinary != null) Emerald.copy(alpha = 0.5f) else Amber.copy(alpha = 0.5f)),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = if (sdBinary != null) {
                        "Motor stable-diffusion.cpp listo (${sdBinary.name})"
                    } else {
                        "Motor opcional sd-cli pendiente"
                    },
                    color = if (sdBinary != null) Emerald else Amber,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
                Text(
                    text = if (sdBinary != null) {
                        "RAM detectada: ${String.format("%.1f", ramGb)} GB · Resolución recomendada: ${if (ramGb < 4.5f) "256–384 px" else "512 px"}."
                    } else {
                        "RAM detectada: ${String.format("%.1f", ramGb)} GB. Este APK ligero no incluye aún el binario pesado sd-cli; " +
                            "puedes descargar tu modelo GGUF abajo y colocar sd-cli ARM64 en files/bin/sd-cli (o compilarlo como módulo aparte)."
                    },
                    color = TextMuted,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }

        // Prompt composer
        OutlinedTextField(
            value = prompt,
            onValueChange = { prompt = it },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
            maxLines = 4,
            placeholder = { Text("Describe la imagen en inglés o español...", color = TextMuted) },
            shape = RoundedCornerShape(14.dp),
            colors = darkTextFieldColors(),
        )

        // Size + Steps compact chips
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(256, 384, 512).forEach { sz ->
                FilterChip(
                    selected = sizePx == sz,
                    onClick = { sizePx = sz },
                    label = { Text("${sz}×${sz}") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Cyan.copy(alpha = 0.16f),
                        selectedLabelColor = Cyan,
                        containerColor = CardSurface,
                        labelColor = TextMuted,
                    ),
                )
            }
            listOf(4, 8, 12, 20).forEach { st ->
                FilterChip(
                    selected = steps == st,
                    onClick = {
                        steps = st
                        cfgScale = if (st <= 4) 1.0f else 7.0f
                    },
                    label = { Text("$st pasos") },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = Cyan.copy(alpha = 0.16f),
                        selectedLabelColor = Cyan,
                        containerColor = CardSurface,
                        labelColor = TextMuted,
                    ),
                )
            }
        }

        Button(
            onClick = {
                val model = selectedModel
                if (model == null) {
                    onNotify("Descarga primero un modelo de imagen GGUF abajo")
                    return@Button
                }
                if (prompt.isBlank()) {
                    onNotify("Escribe una descripción para generar la imagen")
                    return@Button
                }
                isGenerating = true
                genStatus = "Iniciando motor local..."
                scope.launch {
                    val res = ImageGenManager.generate(
                        context = context,
                        modelFile = model,
                        prompt = prompt,
                        width = sizePx,
                        height = sizePx,
                        steps = steps,
                        cfgScale = cfgScale,
                        threads = EngineSettings.defaultThreads(),
                        onLog = { line -> genStatus = line },
                    )
                    isGenerating = false
                    genStatus = res.message
                    if (res.success && res.imageFile != null) {
                        generatedFile = res.imageFile
                    }
                }
            },
            enabled = !isGenerating,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
        ) {
            Icon(Icons.Rounded.AutoFixHigh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (isGenerating) "Generando..." else "Generar imagen offline", fontWeight = FontWeight.Bold)
        }

        if (genStatus.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (isGenerating) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = Border)
                    }
                    Text(genStatus, color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        }

        generatedFile?.let { file ->
            val bmp = remember(file.absolutePath) { BitmapFactory.decodeFile(file.absolutePath) }
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Imagen generada localmente",
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentScale = ContentScale.Fit,
                )
            }
        }

        // Verified GGUF image model catalog
        Text("Modelos GGUF compatibles (Hugging Face)", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 15.sp)

        ImageGenManager.CATALOG.forEach { spec ->
            val existing = localModels.firstOrNull { it.name == spec.fileName }
            val isActive = existing != null && selectedModel?.absolutePath == existing.absolutePath
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, if (isActive) Cyan else Border),
                modifier = Modifier.fillMaxWidth().clickable(enabled = existing != null) { selectedModel = existing },
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.name, color = TextMain, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("~${spec.sizeMb} MB · ${spec.recommendedSteps} pasos · CFG ${spec.recommendedCfg}", color = TextMuted, fontSize = 12.sp)
                        }
                        if (existing != null) {
                            IconButton(onClick = {
                                existing.delete()
                                localModels = ImageGenManager.listLocalModels(context)
                                if (selectedModel?.absolutePath == existing.absolutePath) {
                                    selectedModel = localModels.firstOrNull()
                                }
                            }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = ErrorRed)
                            }
                        }
                    }
                    Text(spec.note, color = TextMuted, fontSize = 12.sp)

                    if (isDownloading == spec.id) {
                        LinearProgressIndicator(
                            progress = { dlPercent / 100f },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = Cyan,
                            trackColor = Border,
                        )
                        Text(dlLabel, color = Cyan, fontSize = 12.sp)
                    } else if (existing != null) {
                        StatusBadge(if (isActive) "Seleccionado" else "Descargado", if (isActive) Emerald else Cyan)
                    } else {
                        Button(
                            onClick = {
                                isDownloading = spec.id
                                dlPercent = 0
                                dlLabel = "Iniciando descarga..."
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
                                        onNotify("Error descargando: ${err.message}")
                                    }
                                }
                            },
                            enabled = isDownloading == null,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Descargar (${spec.sizeMb} MB)", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
