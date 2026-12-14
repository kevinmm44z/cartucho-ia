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
        setContent { CartuchoEngramApp() }
    }
}

@Composable
fun CartuchoEngramApp() {
    var tab by remember { mutableStateOf(0) }
    var cartridgeEnabled by remember { mutableStateOf(true) }
    var modelName by remember { mutableStateOf("Sin modelo cargado") }
    var modelPath by remember { mutableStateOf<String?>(null) }
    var cartridgeName by remember { mutableStateOf("Sin cartucho") }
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

    LaunchedEffect(enabled) {
        EngramNative.nativeSetCartridgeEnabled(enabled)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Modelo: $modelName")
            Pill("Cartucho: $cartridgeName")
            Spacer(Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = onEnabled)
        }
        Text(telemetry, color = if (enabled) Cyan else TextMuted, fontSize = 12.sp,
            modifier = Modifier.padding(vertical = 8.dp))

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(messages) { text -> MessageBubble(text, enabled) }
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
        ForgeStep("2", "Modelo objetivo", modelName)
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
                    EngramNative.nativeBuildCartridge(documentText, dir, modelName, 896, 151936)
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

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Biblioteca", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("Modelos .gguf", color = TextMain, fontWeight = FontWeight.Bold)
        Button(onClick = { ggufPicker.launch(arrayOf("application/octet-stream", "*/*")) }) { Text("+ Importar .gguf") }
        LibraryCard(modelName, modelPath ?: "No cargado", modelPath != null)

        Text("Cartuchos .engram", color = TextMain, fontWeight = FontWeight.Bold)
        Button(onClick = { engramPicker.launch(null) }) { Text("+ Importar .engram") }
        LibraryCard(cartridgeName, cartridgePath ?: "No cargado", cartridgePath != null)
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
