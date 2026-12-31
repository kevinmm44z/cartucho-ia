package com.cartuchoengram

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch

private val HfBg = Color(0xFF111111)
private val HfCard = Color(0xFF1B1B1D)
private val HfBorder = Color(0xFF2C2C30)
private val HfAccent = Color(0xFFD97757)
private val HfEmerald = Color(0xFF34D399)
private val HfAmber = Color(0xFFF59E0B)
private val HfRed = Color(0xFFF87171)
private val HfText = Color(0xFFF5F5F7)
private val HfMuted = Color(0xFFA1A1AA)

/**
 * PocketPal-style Hugging Face GGUF model search and 1-tap download + auto-import dialog.
 */
@Composable
fun HuggingFaceSearchDialog(
    manager: ModelDownloadManager,
    onModelDownloaded: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val deviceCaps = remember { DeviceProbe.inspect(context) }
    var query by remember { mutableStateOf("qwen3.5 gguf") }
    var isSearching by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var repos by remember { mutableStateOf<List<HfRepoResult>>(emptyList()) }
    var selectedRepo by remember { mutableStateOf<HfRepoResult?>(null) }
    var repoFiles by remember { mutableStateOf<List<HfGgufFile>>(emptyList()) }
    var isLoadingFiles by remember { mutableStateOf(false) }
    var activeDownload by remember { mutableStateOf<RecommendedModel?>(null) }
    var pendingWarningFile by remember { mutableStateOf<HfGgufFile?>(null) }
    val activeDownloadState = activeDownload?.let { manager.state(it).collectAsState().value }

    fun startHfDownload(file: HfGgufFile) {
        val model = RecommendedModel(
            name = file.fileName.removeSuffix(".gguf"),
            fileName = file.fileName,
            url = file.downloadUrl,
            sizeMb = file.sizeMb,
            hiddenSize = 0,
            category = "Hugging Face",
            reasoningLevel = "Variable",
            description = file.repoId,
        )
        activeDownload = model
        errorText = null
        scope.launch {
            val path = manager.download(model)
            activeDownload = null
            if (path != null) {
                onModelDownloaded(path, model.name)
                onDismiss()
            } else {
                errorText = "No se pudo descargar o verificar el GGUF."
            }
        }
    }

    fun runSearch(q: String) {
        scope.launch {
            isSearching = true
            errorText = null
            selectedRepo = null
            repoFiles = emptyList()
            val res = manager.searchHuggingFaceRepos(q)
            isSearching = false
            res.onSuccess { repos = it }
                .onFailure {
                    errorText = if (it is java.net.UnknownHostException) {
                        "Sin conexión a internet. Conecta Wi-Fi para buscar modelos en Hugging Face."
                    } else {
                        it.message ?: "Error al buscar en Hugging Face"
                    }
                }
        }
    }

    LaunchedEffect(Unit) { runSearch(query) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.86f),
            shape = RoundedCornerShape(16.dp),
            color = HfCard,
            border = BorderStroke(1.dp, HfBorder),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedRepo != null) {
                            IconButton(
                                onClick = {
                                    selectedRepo = null
                                    repoFiles = emptyList()
                                    errorText = null
                                },
                                modifier = Modifier.size(34.dp),
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Atrás", tint = HfText)
                            }
                        } else {
                            HuggingFaceLogo(size = 22.dp)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            text = selectedRepo?.id?.substringAfter("/") ?: "Buscar en Hugging Face",
                            color = HfText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = onDismiss) { Text("Cerrar", color = HfMuted) }
                }

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = HfBg,
                    border = BorderStroke(1.dp, HfBorder),
                ) {
                    Text(
                        text = "RAM libre: ${deviceCaps.availableRamMb} / ${deviceCaps.totalRamMb} MB · Espacio: ${deviceCaps.freeStorageMb} MB",
                        color = HfEmerald,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                if (selectedRepo == null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            placeholder = { Text("Ej: qwen, llama, gemma, heretic…", color = HfMuted, fontSize = 13.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            colors = darkTextFieldColors(),
                        )
                        Button(
                            onClick = { runSearch(query) },
                            enabled = !isSearching,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HfAccent, contentColor = HfBg),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                        ) {
                            Icon(Icons.Rounded.Search, contentDescription = "Buscar", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                if (activeDownload != null && activeDownloadState is ModelDownloadState.Downloading) {
                    val mb = activeDownloadState.downloadedBytes / (1024L * 1024L)
                    val totalMb = (activeDownloadState.totalBytes / (1024L * 1024L)).coerceAtLeast(1L)
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = HfBg,
                        border = BorderStroke(1.dp, HfAccent.copy(alpha = 0.6f)),
                    ) {
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Descargando ${activeDownload!!.fileName}",
                                color = HfText,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { activeDownloadState.percent / 100f },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = HfAccent,
                                trackColor = HfBorder,
                            )
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${activeDownloadState.percent}% · $mb / $totalMb MB", color = HfMuted, fontSize = 11.sp)
                                Text(
                                    "Cancelar",
                                    color = HfRed,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable {
                                        manager.cancel(activeDownload!!)
                                        activeDownload = null
                                    },
                                )
                            }
                        }
                    }
                }

                if (errorText != null) {
                    Text(errorText!!, color = HfRed, fontSize = 12.sp)
                }

                if (isSearching || isLoadingFiles) {
                    Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = HfAccent, strokeWidth = 2.5.dp)
                    }
                } else if (selectedRepo == null) {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (repos.isEmpty()) {
                            item {
                                Text("Sin resultados GGUF. Prueba con otra búsqueda.", color = HfMuted, fontSize = 13.sp)
                            }
                        }
                        items(repos, key = { it.id }) { repo ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = HfBg,
                                border = BorderStroke(1.dp, HfBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedRepo = repo
                                        isLoadingFiles = true
                                        errorText = null
                                        scope.launch {
                                            val res = manager.listRepoGgufFiles(repo.id)
                                            isLoadingFiles = false
                                            res.onSuccess { repoFiles = it }
                                                .onFailure { errorText = it.message ?: "No se pudieron listar los GGUF" }
                                        }
                                    },
                            ) {
                                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(repo.id, color = HfText, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("↓ ${repo.downloads} descargas · ♥ ${repo.likes} likes · Toca para ver .gguf", color = HfMuted, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (repoFiles.isEmpty()) {
                            item {
                                Text("Este repositorio no tiene archivos .gguf en main.", color = HfMuted, fontSize = 13.sp)
                            }
                        }
                        items(repoFiles, key = { it.downloadUrl }) { file ->
                            val isMobileIdeal = file.fileName.contains("Q4_K_M", ignoreCase = true) ||
                                file.fileName.contains("Q4_K_S", ignoreCase = true)
                            val ramCheck = deviceCaps.assessModelRam(file.sizeMb)
                            val ramColor = when (ramCheck.status) {
                                RamFitStatus.FITS -> HfEmerald
                                RamFitStatus.TIGHT -> HfAmber
                                RamFitStatus.TOO_LARGE -> HfRed
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = HfBg,
                                border = BorderStroke(
                                    1.dp,
                                    when (ramCheck.status) {
                                        RamFitStatus.TOO_LARGE -> HfRed.copy(alpha = 0.65f)
                                        RamFitStatus.TIGHT -> HfAmber.copy(alpha = 0.6f)
                                        RamFitStatus.FITS -> if (isMobileIdeal) HfEmerald.copy(alpha = 0.5f) else HfBorder
                                    },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(file.fileName, color = HfText, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "${file.sizeMb} MB${if (isMobileIdeal) " · Q4 ideal móvil" else ""}",
                                            color = if (isMobileIdeal) HfEmerald else HfMuted,
                                            fontSize = 11.sp,
                                        )
                                        Text(
                                            text = when (ramCheck.status) {
                                                RamFitStatus.FITS -> "✓ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB)"
                                                RamFitStatus.TIGHT -> "⚠ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB) · Cierra apps"
                                                RamFitStatus.TOO_LARGE -> "⚠ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB req.)"
                                            },
                                            color = ramColor,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Button(
                                        onClick = {
                                            if (ramCheck.status == RamFitStatus.TOO_LARGE) {
                                                pendingWarningFile = file
                                            } else {
                                                startHfDownload(file)
                                            }
                                        },
                                        enabled = activeDownload == null,
                                        shape = RoundedCornerShape(8.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (ramCheck.status == RamFitStatus.TOO_LARGE) HfRed else HfAccent,
                                            contentColor = HfBg,
                                        ),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                                    ) {
                                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (ramCheck.status == RamFitStatus.TOO_LARGE) "Riesgo" else "Bajar", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingWarningFile?.let { warnFile ->
        val ramCheck = deviceCaps.assessModelRam(warnFile.sizeMb)
        AlertDialog(
            onDismissRequest = { pendingWarningFile = null },
            containerColor = HfCard,
            title = { Text("Advertencia de memoria RAM", color = HfRed, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "${warnFile.fileName} (${warnFile.sizeMb} MB) necesita ~${ramCheck.estimatedRamMb} MB de RAM y tu dispositivo tiene ${ramCheck.availableRamMb} MB libres (${ramCheck.totalRamMb} MB totales).\n\nEs muy probable que Android cierre la aplicación al intentar cargarlo. ¿Quieres descargarlo de todas formas?",
                    color = HfText,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingWarningFile = null
                        startHfDownload(warnFile)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = HfRed, contentColor = HfBg),
                ) {
                    Text("Descargar igual", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingWarningFile = null }) {
                    Text("Cancelar", color = HfMuted)
                }
            },
        )
    }
}
