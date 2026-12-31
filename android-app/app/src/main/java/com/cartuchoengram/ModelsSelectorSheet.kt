package com.cartuchoengram

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

private val Obsidian = Color(0xFF111111)
private val CardSurface = Color(0xFF1B1B1D)
private val Border = Color(0xFF2C2C30)
private val Accent = Color(0xFFF5F5F7)
private val Emerald = Color(0xFF34D399)
private val AmberWarn = Color(0xFFF59E0B)
private val RedWarn = Color(0xFFF87171)
private val TextMain = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFFA1A1AA)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsSelectorSheet(
    models: List<LocalModelEntry>,
    imageModels: List<File> = emptyList(),
    currentModelPath: String?,
    activeImageModelPath: String? = null,
    onModelSelected: (LocalModelEntry) -> Unit,
    onImageModelSelected: (File) -> Unit = {},
    onImportLocal: () -> Unit,
    onSearchHuggingFace: () -> Unit = {},
    onOpenLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val deviceCaps = remember { DeviceProbe.inspect(context) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
        shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = strings.chooseModel,
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "RAM libre: ${deviceCaps.availableRamMb} / ${deviceCaps.totalRamMb} MB",
                color = Emerald,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )

            if (models.isEmpty() && imageModels.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Obsidian,
                    border = BorderStroke(1.dp, Border),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("No tienes modelos en el dispositivo.", color = TextMain, fontWeight = FontWeight.Medium)
                        Text(
                            "Descarga un modelo desde Modelos de IA o importa un archivo .gguf.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (models.isNotEmpty()) {
                        item {
                            Text("Texto (Chat)", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        items(models, key = { it.path }) { entry ->
                            val isCurrent = activeImageModelPath == null && entry.path == currentModelPath
                            val sizeMb = (entry.sizeBytes / (1024 * 1024)).toInt()
                            val ramCheck = deviceCaps.assessModelRam(sizeMb)
                            val ramWarnColor = when (ramCheck.status) {
                                RamFitStatus.FITS -> Emerald
                                RamFitStatus.TIGHT -> AmberWarn
                                RamFitStatus.TOO_LARGE -> RedWarn
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isCurrent) Emerald.copy(alpha = 0.12f) else Obsidian,
                                border = BorderStroke(
                                    1.dp,
                                    when {
                                        isCurrent -> Emerald.copy(alpha = 0.6f)
                                        ramCheck.status == RamFitStatus.TOO_LARGE -> RedWarn.copy(alpha = 0.65f)
                                        ramCheck.status == RamFitStatus.TIGHT -> AmberWarn.copy(alpha = 0.55f)
                                        else -> Border
                                    },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onModelSelected(entry) },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isCurrent) Icons.Rounded.CheckCircle else Icons.Rounded.Memory,
                                        contentDescription = null,
                                        tint = if (isCurrent) Emerald else ramWarnColor,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.name,
                                            color = TextMain,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = buildString {
                                                append("Texto · ").append(sizeMb).append(" MB")
                                                val lower = entry.name.lowercase()
                                                when {
                                                    lower.contains("heretic") || lower.contains("dolphin") || lower.contains("abliterated") ->
                                                        append(" · Sin censura")
                                                    lower.contains("2b") || lower.contains("1.7b") ->
                                                        append(" · Razona Alto")
                                                    lower.contains("0.8b") || lower.contains("1b") ->
                                                        append(" · Razona Medio")
                                                }
                                                if (isCurrent) append(" · Activo")
                                            },
                                            color = if (isCurrent) Emerald else TextMuted,
                                            fontSize = 11.sp,
                                        )
                                        if (ramCheck.status != RamFitStatus.FITS) {
                                            Text(
                                                text = if (ramCheck.status == RamFitStatus.TOO_LARGE)
                                                    "⚠ No cabe en tu RAM (~${ramCheck.estimatedRamMb} MB req.)"
                                                else
                                                    "⚠ Justo de RAM (~${ramCheck.estimatedRamMb} MB req.)",
                                                color = ramWarnColor,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (imageModels.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(4.dp))
                            Text("Imagen (Offline)", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        items(imageModels, key = { it.absolutePath }) { file ->
                            val isCurrent = activeImageModelPath == file.absolutePath
                            val sizeMb = file.length() / (1024 * 1024)
                            val label = ImageGenManager.CATALOG.firstOrNull { it.fileName == file.name }?.name
                                ?: file.nameWithoutExtension
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isCurrent) Emerald.copy(alpha = 0.12f) else Obsidian,
                                border = BorderStroke(1.dp, if (isCurrent) Emerald.copy(alpha = 0.6f) else Border),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onImageModelSelected(file) },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = if (isCurrent) Icons.Rounded.CheckCircle else Icons.Rounded.Image,
                                        contentDescription = null,
                                        tint = if (isCurrent) Emerald else TextMuted,
                                        modifier = Modifier.size(22.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = label,
                                            color = TextMain,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "Imagen · $sizeMb MB${if (isCurrent) " · Activo" else ""}",
                                            color = if (isCurrent) Emerald else TextMuted,
                                            fontSize = 12.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button(
                onClick = {
                    onDismiss()
                    onSearchHuggingFace()
                },
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97757), contentColor = Obsidian),
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                HuggingFaceLogo(size = 20.dp)
                Spacer(Modifier.width(8.dp))
                Text(strings.searchHuggingFace, fontWeight = FontWeight.Bold)
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onImportLocal()
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Border),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
                ) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(strings.importGguf)
                }
                Button(
                    onClick = {
                        onDismiss()
                        onOpenLibrary()
                    },
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Obsidian),
                ) {
                    Text(strings.downloadMore, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
