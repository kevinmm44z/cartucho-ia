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
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
    onOpenLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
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
                text = "Elige un modelo",
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold,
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
                    modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (models.isNotEmpty()) {
                        item {
                            Text("Texto (Chat)", color = TextMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        items(models, key = { it.path }) { entry ->
                            val isCurrent = activeImageModelPath == null && entry.path == currentModelPath
                            val sizeMb = entry.sizeBytes / (1024 * 1024)
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isCurrent) Emerald.copy(alpha = 0.12f) else Obsidian,
                                border = BorderStroke(1.dp, if (isCurrent) Emerald.copy(alpha = 0.6f) else Border),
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
                                        tint = if (isCurrent) Emerald else TextMuted,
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
                                            text = "Texto · $sizeMb MB${if (isCurrent) " · Activo" else ""}",
                                            color = if (isCurrent) Emerald else TextMuted,
                                            fontSize = 12.sp,
                                        )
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
                    Text("Importar .gguf")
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
                    Text("Descargar más", fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
