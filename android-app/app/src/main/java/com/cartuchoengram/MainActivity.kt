package com.cartuchoengram

import android.net.Uri
import android.os.Bundle
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.cartuchoengram.nativebridge.EngramNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import org.json.JSONObject

private val Obsidian = Color(0xFF090B10)
private val Surface = Color(0xFF12161F)
private val Border = Color(0xFF1F2633)
private val Cyan = Color(0xFF00E5FF)
private val TextMain = Color(0xFFF1F5F9)
private val TextMuted = Color(0xFF8A94A6)
private val Error = Color(0xFFFF5252)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        PDFBoxResourceLoader.init(applicationContext)
        Thread {
            val installed = AssetCartridgeInstaller(applicationContext).installIfNeeded()
            val default = installed.firstOrNull()
            if (default != null) EngramNative.nativeLoadCartridge(default.absolutePath)
        }.start()
        setContent { CartuchoEngramApp() }
    }
}

@Composable
fun CartuchoEngramApp() {
    var tab by remember { mutableStateOf(0) }
    var cartridgeEnabled by remember { mutableStateOf(true) }
    var modelName by remember { mutableStateOf("Sin modelo cargado") }
    var modelPath by remember { mutableStateOf<String?>(null) }
    var cartridgeName by remember { mutableStateOf("Kyberos Manual") }
    var cartridgePath by remember { mutableStateOf<String?>(null) }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Cyan, background = Obsidian, surface = Surface,
        onBackground = TextMain, onSurface = TextMain
    )) {
        Scaffold(containerColor = Obsidian, bottomBar = {
            NavigationBar(containerColor = Surface) {
                listOf("Chat", "Forja", "Biblioteca").forEachIndexed { i, label ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Text(listOf("C", "F", "B")[i], fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                        label = { Text(label, fontSize = 12.sp) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedTextColor = Cyan, selectedIconColor = Cyan,
                            indicatorColor = Border, unselectedTextColor = TextMuted
                        )
                    )
                }
            }
        }) { padding ->
            Box(Modifier.padding(padding).fillMaxSize().background(Obsidian)) {
                when (tab) {
                    0 -> ChatScreen(modelName, cartridgeName, cartridgeEnabled,
                        onEnabled = { enabled ->
                            cartridgeEnabled = enabled
                            EngramNative.nativeSetCartridgeEnabled(enabled)
                        })
                    1 -> ForgeScreen(modelName, modelPath) { dir, name ->
                        cartridgePath = dir; cartridgeName = name
                    }
                    else -> LibraryScreen(modelName, modelPath, cartridgeName, cartridgePath,
                        onModel = { path, name -> modelName = name; modelPath = path },
                        onCartridge = { dir, name -> cartridgePath = dir; cartridgeName = name })
                }
            }
        }
    }
}

@Composable
fun ChatScreen(modelName: String, cartridgeName: String, enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf("Estado: no se ha enviado ninguna generación.") }
    var telemetry by remember { mutableStateOf("Cartucho OFF") }
    var telemetryExpanded by remember { mutableStateOf(false) }
    var telemetryJSON by remember { mutableStateOf("") }

    LaunchedEffect(enabled) {
        EngramNative.nativeSetCartridgeEnabled(enabled)
    }

    LaunchedEffect(Unit) {
        while (true) {
            telemetryJSON = EngramNative.nativeGetTelemetry()
            kotlinx.coroutines.delay(500)
        }
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Modelo: $modelName")
            Pill("Cartucho: $cartridgeName")
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { messages.clear(); messages += "Contexto reiniciado" }) { Text("Limpiar", color = TextMuted) }
            Switch(checked = enabled, onCheckedChange = onEnabled)
        }
        Surface(onClick = { telemetryExpanded = !telemetryExpanded }, color = Surface,
            shape = RoundedCornerShape(12.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Border),
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                val compact = try {
                    val t = JSONObject(telemetryJSON)
                    val tps = t.optDouble("tokens_per_sec", 0.0)
                    val used = t.optInt("ctx_used", 0)
                    val max = t.optInt("ctx_max", 2048)
                    val hits = t.optInt("hits", 0)
                    val gate = t.optDouble("last_gate", 0.0)
                    "⚡ ${String.format("%.1f", tps)} tok/s · $used/$max ctx · $hits hits Flash · g_t ${String.format("%.2f", gate)}"
                } catch (_: Exception) { telemetry }
                Text(compact, color = if (enabled) Cyan else TextMuted, fontSize = 12.sp)
                if (telemetryExpanded) {
                    val t = try { JSONObject(telemetryJSON) } catch (_: Exception) { JSONObject() }
                    val ctxUsed = t.optInt("ctx_used", 0)
                    val ctxMax = t.optInt("ctx_max", 2048)
                    val promptTokens = t.optInt("prompt_tokens", 0)
                    val generatedTokens = t.optInt("generated_tokens", 0)
                    val tps = t.optDouble("tokens_per_sec", 0.0)
                    val lookupUs = t.optDouble("lookup_us", 0.0)
                    val mappedMiB = t.optLong("mapped_bytes", 0) / (1024f*1024f)
                    val sim = t.optDouble("last_sim", 0.0)
                    val gate = t.optDouble("last_gate", 0.0)

                    Spacer(Modifier.height(6.dp))
                    Text("Contexto: $ctxUsed/$ctxMax", color = TextMuted, fontSize = 11.sp)
                    LinearProgressIndicator(progress = (ctxUsed.toFloat()/ctxMax.coerceAtLeast(1).toFloat()).coerceIn(0f,1f), modifier = Modifier.fillMaxWidth(), color = Cyan)
                    Text("Prompt: $promptTokens · Generados: $generatedTokens", color = TextMuted, fontSize = 11.sp)
                    Text("Velocidad: ${String.format("%.1f", tps)} tok/s · Flash: ${String.format("%.1f", lookupUs)} µs", color = TextMuted, fontSize = 11.sp)
                    Text("mmap: ${String.format("%.2f", mappedMiB)} MiB · sim: ${String.format("%.4f", sim)} · g_t: ${String.format("%.4f", gate)}", color = TextMuted, fontSize = 11.sp)
                }
            }
        }

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(messages) { text -> MessageBubble(text, enabled) }
        }

        if (message.isEmpty() && cartridgeName.contains("Kyberos", ignoreCase = true)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                listOf(
                    "¿Cuál es el consumo nominal del Núcleo Kyberos MK-IV?",
                    "¿Cuál es la frecuencia principal del Núcleo Kyberos?",
                    "Explica brevemente qué es la fotosíntesis"
                ).forEach { chip ->
                    OutlinedButton(onClick = { message = chip }, modifier = Modifier.fillMaxWidth()) {
                        Text(chip, color = TextMain, fontSize = 12.sp)
                    }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = message, onValueChange = { message = it }, modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp), placeholder = { Text("Escribe un mensaje", color = TextMuted) },
                colors = darkTextFieldColors()
            )
            Button(onClick = {
                val prompt = message.trim()
                if (prompt.isNotEmpty()) {
                    messages += "Tú: $prompt"
                    message = ""
                    scope.launch {
                        val responseIndex = messages.size
                        messages += "IA: "
                        val result = withContext(Dispatchers.IO) {
                            EngramNative.nativeGenerateStream(prompt) { piece ->
                                scope.launch(Dispatchers.Main) {
                                    val current = messages.getOrElse(responseIndex) { "IA: " }
                                    messages[responseIndex] = current + piece
                                }
                            }
                        }
                        if (result.isBlank()) messages[responseIndex] = "IA: Modelo no cargado o generación bloqueada"
                        telemetry = try {
                            val t = JSONObject(EngramNative.nativeGetTelemetry())
                            "hits ${t.optInt("hits")} · g_t ${String.format("%.2f", t.optDouble("last_gate", 0.0))}"
                        } catch (_: Exception) {
                            if (enabled) "Cartucho ON" else "Cartucho OFF"
                        }
                    }
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) {
                Text("Enviar")
            }
        }
    }
}

@Composable
fun MessageBubble(text: String, enabled: Boolean) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(text, color = TextMain, fontSize = 15.sp)
            if (enabled && text.startsWith("IA:")) {
                Text("memoria Flash disponible", color = Cyan, fontSize = 11.sp,
                    modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
fun ForgeScreen(modelName: String, modelPath: String?, onCartuchoReady: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var documentText by remember { mutableStateOf("") }
    var documentName by remember { mutableStateOf("Ningún documento seleccionado") }
    var cartuchoName by remember { mutableStateOf("manual") }
    var status by remember { mutableStateOf("Selecciona documento y modelo") }
    var hiddenSize by remember { mutableStateOf(0) }
    var vocabSize by remember { mutableStateOf(0) }

    LaunchedEffect(modelName) {
        try {
            val info = JSONObject(EngramNative.nativeGetModelInfo())
            hiddenSize = info.optInt("n_embd", 0)
            vocabSize = info.optInt("vocab_size", 0)
        } catch (_: Exception) {
            hiddenSize = 0
            vocabSize = 0
        }
    }

    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val copied = copyUriToPrivate(context, uri, "documents")
                val text = extractDocumentText(context, uri, copied)
                documentText = text
                documentName = copied.name
                status = "Documento listo: ${copied.name}"
            }
        }
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Forja", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        ForgeStep("1", "Seleccionar documento", documentName)
        Button(onClick = { documentPicker.launch(arrayOf("text/plain", "text/markdown", "application/pdf")) },
            modifier = Modifier.fillMaxWidth()) { Text("Seleccionar .txt .md o .pdf") }
        ForgeStep("2", "Modelo objetivo", if (hiddenSize > 0) "$modelName · d=$hiddenSize · vocab=$vocabSize" else modelName)
        OutlinedTextField(value = cartuchoName, onValueChange = { cartuchoName = it },
            label = { Text("Nombre del cartucho") }, modifier = Modifier.fillMaxWidth())
        Text(status, color = TextMuted, fontSize = 13.sp)

        Button(onClick = {
            val loadedModel = modelPath
            if (loadedModel == null) { status = "Primero carga un .gguf en Biblioteca"; return@Button }
            if (documentText.isBlank()) { status = "Selecciona un documento válido"; return@Button }
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    val dir = File(context.filesDir, "engram/$cartuchoName.engram").absolutePath
                    EngramNative.nativeBuildCartridge(documentText, dir, modelName, hiddenSize, vocabSize)
                    dir
                }
                onCartuchoReady(result, cartuchoName)
                status = "Cartucho creado: $cartuchoName.engram"
            }
        }, modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) {
            Text("Compilar Cartucho .engram")
        }
    }
}

@Composable
fun ForgeStep(number: String, title: String, detail: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(number, color = Cyan, fontWeight = FontWeight.Bold)
            Column { Text(title, color = TextMain, fontWeight = FontWeight.Bold); Text(detail, color = TextMuted, fontSize = 13.sp) }
        }
    }
}

@Composable
fun LibraryScreen(modelName: String, modelPath: String?, cartridgeName: String, cartridgePath: String?,
                  onModel: (String, String) -> Unit, onCartridge: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val file = copyUriToPrivate(context, uri, "models")
            val loaded = EngramNative.nativeLoadModel(file.absolutePath, 4, 2048)
            if (loaded) onModel(file.absolutePath, file.nameWithoutExtension)
        }
    }

    val engramPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val dir = copyEngramTreeToPrivate(context, uri)
            val loaded = EngramNative.nativeLoadCartridge(dir)
            if (loaded) onCartridge(dir, File(dir).nameWithoutExtension)
        }
    }

    val downloadManager = remember { ModelDownloadManager(context) }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Biblioteca", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)

        Text("Catálogo recomendado", color = TextMain, fontWeight = FontWeight.Bold)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(downloadManager.catalog) { model ->
                val state by downloadManager.state(model).collectAsState()
                ModelCatalogCard(model, state,
                    onDownload = { scope.launch(Dispatchers.IO) { downloadManager.download(model) } },
                    onUse = { path ->
                        val loaded = EngramNative.nativeLoadModel(path, 4, 2048)
                        if (loaded) onModel(path, model.name)
                    },
                    onDelete = { downloadManager.delete(model) },
                    onCancel = { downloadManager.cancel(model) })
            }
        }

        Button(onClick = { ggufPicker.launch(arrayOf("application/octet-stream", "*/*")) }) {
            Text("+ Importar .gguf local")
        }

        Text("Cartuchos", color = TextMain, fontWeight = FontWeight.Bold)
        LibraryCard("Kyberos Manual", "Predeterminado · 663 vectores", true)
        Button(onClick = { engramPicker.launch(null) }) { Text("+ Importar .engram") }
    }
}

@Composable
fun LibraryCard(title: String, detail: String, compatible: Boolean) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(title, color = TextMain, fontWeight = FontWeight.Bold); Text(detail, color = TextMuted, fontSize = 13.sp) }
            Text(if (compatible) "Compatible" else "Sin cargar", color = if (compatible) Cyan else Error, fontSize = 12.sp)
        }
    }
}

@Composable
fun ModelCatalogCard(model: RecommendedModel, state: ModelDownloadState,
                     onDownload: () -> Unit, onUse: (String) -> Unit, onDelete: () -> Unit, onCancel: () -> Unit) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(model.name, color = TextMain, fontWeight = FontWeight.Bold)
                    Text("~${model.sizeMb} MB · d=${model.hiddenSize}${if (model.recommended) " · recomendado" else ""}", color = TextMuted, fontSize = 12.sp)
                }
                if (state is ModelDownloadState.Loaded || state is ModelDownloadState.Downloaded) {
                    TextButton(onClick = onDelete) { Text("Eliminar", color = Error) }
                }
            }

            when (state) {
                is ModelDownloadState.NotDownloaded -> Button(onClick = onDownload, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) { Text("Descargar") }
                is ModelDownloadState.Downloading -> {
                    val mb = state.downloadedBytes / (1024*1024)
                    LinearProgressIndicator(progress = state.percent/100f, modifier = Modifier.fillMaxWidth(), color = Cyan)
                    Text("${state.percent}% · ${mb} MB descargados", color = TextMuted, fontSize = 12.sp)
                    TextButton(onClick = onCancel) { Text("Cancelar", color = Error) }
                }
                is ModelDownloadState.Downloaded -> Button(onClick = { onUse(state.path) }, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) { Text("Usar") }
                is ModelDownloadState.Loaded -> Button(onClick = {}, enabled = false, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) { Text("Activo") }
                is ModelDownloadState.Error -> Text(state.message, color = Error, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun Pill(text: String) {
    Surface(shape = RoundedCornerShape(50), color = Surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Text(text, color = TextMain, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
    }
}

@Composable
fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan, unfocusedBorderColor = Border,
    focusedTextColor = TextMain, unfocusedTextColor = TextMain, cursorColor = Cyan
)

private fun copyUriToPrivate(context: android.content.Context, uri: Uri, folder: String): File {
    val dir = File(context.filesDir, folder).apply { mkdirs() }
    val name = android.provider.OpenableColumns.DISPLAY_NAME
    var fileName = "${folder}_${System.currentTimeMillis()}"
    context.contentResolver.query(uri, arrayOf(name), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) fileName = cursor.getString(0) ?: fileName
    }
    val outFile = File(dir, fileName)
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(outFile).use { output -> input.copyTo(output) }
    }
    return outFile
}

private fun extractDocumentText(context: android.content.Context, uri: Uri, copied: File): String {
    val name = copied.name.lowercase()
    return if (name.endsWith(".pdf")) {
        copied.inputStream().use { input ->
            PDDocument.load(input).use { document -> PDFTextStripper().getText(document) }
        }
    } else copied.readText()
}

private fun copyEngramTreeToPrivate(context: android.content.Context, treeUri: Uri): String {
    val out = File(context.filesDir, "engram/imported_${System.currentTimeMillis()}.engram")
    out.mkdirs()
    val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, treeUri) ?: return out.absolutePath
    for (child in root.listFiles()) {
        val fileName = child.name ?: continue
        val target = File(out, fileName)
        if (!child.isDirectory) context.contentResolver.openInputStream(child.uri)?.use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
    }
    return out.absolutePath
}
