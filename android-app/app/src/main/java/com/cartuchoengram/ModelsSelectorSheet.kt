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

private val Obsidian = Color(0xFF090B10)
private val CardSurface = Color(0xFF12161F)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelsSelectorSheet(
    models: List<LocalModelEntry>,
    currentModelPath: String?,
    onModelSelected: (LocalModelEntry) -> Unit,
    onImportLocal: () -> Unit,
    onOpenLibrary: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = CardSurface,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Modelos locales (.gguf)",
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold,
            )

            if (models.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Obsidian,
                    border = BorderStroke(1.dp, Border),
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("No tienes modelos descargados aún.", color = TextMain, fontWeight = FontWeight.Medium)
                        Text(
                            "Descarga Qwen2.5-0.5B desde la Biblioteca o importa un archivo .gguf desde tu teléfono.",
                            color = TextMuted,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(models, key = { it.path }) { entry ->
                        val isCurrent = entry.path == currentModelPath
                        val sizeMb = entry.sizeBytes / (1024 * 1024)
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isCurrent) Cyan.copy(alpha = 0.12f) else Obsidian,
                            border = BorderStroke(1.dp, if (isCurrent) Cyan else Border),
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
                                    tint = if (isCurrent) Cyan else TextMuted,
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
                                        text = "$sizeMb MB · ${if (isCurrent) "Activo" else "Toca para cargar"}",
                                        color = if (isCurrent) Cyan else TextMuted,
                                        fontSize = 12.sp,
                                    )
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
                    modifier = Modifier.weight(1f),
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
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                ) {
                    Text("Ir a Biblioteca", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
