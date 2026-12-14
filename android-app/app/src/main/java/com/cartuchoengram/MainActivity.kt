package com.cartuchoengram

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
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
import com.cartuchoengram.nativebridge.EngramNative.NativeGenerationCallback
import com.cartuchoengram.nativebridge.ModelLoadResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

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

        val installer = AssetCartridgeInstaller(applicationContext)
        Thread {
            val installed = installer.installIfNeeded()
            val default = installed.firstOrNull()
            if (default != null && !installer.isKyberosDismissed()) {
                EngramNative.nativeLoadCartridge(default.absolutePath)
            }
        }.start()

        setContent { CartuchoEngramApp() }
    }
}


private fun isValidGgufFile(path: String?): File? {
    if (path.isNullOrBlank()) return null
    val f = File(path)
    return if (f.exists() && f.isFile && f.length() > 1024L) f else null
}

private fun copyUriToPrivate(context: Context, uri: Uri, folder: String): File {
    val dir = File(context.filesDir, folder).apply { mkdirs() }
    var fileName = "${folder}_${System.currentTimeMillis()}"
    context.contentResolver.query(
        uri,
        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) fileName = cursor.getString(0) ?: fileName
    }
    val outFile = File(dir, fileName)
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(outFile).use { output -> input.copyTo(output) }
    }
    return outFile
}

@Composable
fun CartuchoEngramApp() {
    val context = LocalContext.current
    val firstRun = remember { FirstRunManager(context) }
    val installer = remember { AssetCartridgeInstaller(context) }
    val history = remember { ChatHistoryManager(context) }

    var screen by remember { mutableStateOf(if (firstRun.acceptedTerms()) "chat" else "terms") }
    var accepted by remember { mutableStateOf(firstRun.acceptedTerms()) }
    var tab by remember { mutableStateOf(0) }
    var cartridgeEnabled by remember { mutableStateOf(true) }
    var modelName by remember { mutableStateOf("Sin modelo cargado") }
    var modelPath by remember { mutableStateOf<String?>(null) }
    var cartridgeName by remember { mutableStateOf("Kyberos Manual") }
    var cartridgePath by remember { mutableStateOf<String?>(null) }
    var settingsExpanded by remember { mutableStateOf(false) }
    var showTokenMonitor by remember { mutableStateOf(false) }
    var engineSettings by remember { mutableStateOf(EngineSettings()) }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cyan, background = Obsidian, surface = Surface,
            onBackground = TextMain, onSurface = TextMain
        )
    ) {
        when (screen) {
            "terms" -> TermsScreen {
                accepted = true
                firstRun.acceptTerms()
                screen = "download"
            }
            "download" -> FirstModelDownloadScreen(
                onModelLoaded = { path, name ->
                    modelPath = path
                    modelName = name
                    firstRun.saveLastModelPath(path)
                    screen = "chat"
                },
                onSkip = { screen = "chat" }
            )
            else -> {
                if (!accepted) {
                    TermsScreen {
                        accepted = true
                        firstRun.acceptTerms()
                        screen = "download"
                    }
                } else {
                    ModalNavigationDrawer(
                        drawerContent = {
                            ModalDrawerSheet {
                                HistoryDrawer(
                                    history = history,
                                    onChatSelected = { entry ->
                                        modelPath = entry.modelPath
                                        modelName = entry.title
                                        tab = 0
                                    },
                                    onNewChat = { tab = 0 },
                                    onDismiss = { }
                                )
                            }
                        }
                    ) {
                        Scaffold(
                            containerColor = Obsidian,
                            bottomBar = {
                                NavigationBar(containerColor = Surface) {
                                    NavigationBarItem(
                                        selected = tab == 0,
                                        onClick = { tab = 0 },
                                        icon = { Icon(Icons.Rounded.ChatBubbleOutline, contentDescription = "Chat") },
                                        label = { Text("Chat") }
                                    )
                                    NavigationBarItem(
                                        selected = tab == 1,
                                        onClick = { tab = 1 },
                                        icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = "Forja") },
                                        label = { Text("Forja") }
                                    )
                                    NavigationBarItem(
                                        selected = tab == 2,
                                        onClick = { tab = 2 },
                                        icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = "Biblioteca") },
                                        label = { Text("Biblioteca") }
                                    )
                                }
                            }
                        ) { padding ->
                            Box(Modifier.padding(padding).fillMaxSize().background(Obsidian)) {
                                when (tab) {
                                    0 -> ChatScreen(
                                        modelName = modelName,
                                        cartridgeName = cartridgeName,
                                        enabled = cartridgeEnabled,
                                        modelPath = modelPath,
                                        onEnabled = { enabled ->
                                            cartridgeEnabled = enabled
                                            EngramNative.nativeSetCartridgeEnabled(enabled)
                                        },
                                        onModelSelected = { path, name ->
                                            modelPath = path
                                            modelName = name
                                        },
                                        onSettings = { settingsExpanded = true },
                                        onTokenMonitorChanged = { showTokenMonitor = it },
                                        showTokenMonitor = showTokenMonitor,
                                        engineSettings = engineSettings,
                                        onSettingsChanged = { newSettings ->
                                            engineSettings = newSettings
                                        }
                                    )
                                    1 -> ForgeScreen(modelName, modelPath) { dir, name ->
                                        cartridgePath = dir
                                        cartridgeName = name
                                    }
                                    else -> LibraryScreen(
                                        modelName = modelName,
                                        modelPath = modelPath,
                                        cartridgeName = cartridgeName,
                                        cartridgePath = cartridgePath,
                                        onModel = { path, name -> modelName = name; modelPath = path },
                                        onCartridge = { dir, name -> cartridgePath = dir; cartridgeName = name },
                                        onDismissKyberos = { installer.dismissKyberos() },
                                        onRestoreKyberos = { installer.restoreKyberos() },
                                        isKyberosDismissed = installer.isKyberosDismissed()
                                    )
                                }
                                if (settingsExpanded) {
                                    SettingsScreen(
                                        engineSettings = engineSettings,
                                        onSettingsChanged = { newSettings ->
                                            engineSettings = newSettings
                                        },
                                        { settingsExpanded = false },
                                        showTokenMonitor = showTokenMonitor,
                                        onTokenMonitorChanged = { showTokenMonitor = it }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FirstModelDownloadScreen(
    onModelLoaded: (String, String) -> Unit,
    onSkip: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { ModelDownloadManager(context) }
    val model = manager.catalog.first { it.recommended }
    val state by manager.state(model).collectAsState()

    Column(modifier = Modifier.fillMaxSize().background(Obsidian).padding(24.dp)) {
        Text(
            text = "Tu primer modelo",
            style = MaterialTheme.typography.titleLarge,
            color = TextMain,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Descarga ${model.name} (~${model.sizeMb} MB) para empezar a chatear localmente.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextMuted,
            modifier = Modifier.padding(bottom = 24.dp)
        )

        when (val s = state) {
            is ModelDownloadState.NotDownloaded -> {
                Button(
                    onClick = { scope.launch(Dispatchers.IO) { manager.download(model) } },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) {
                    Text("Descargar Qwen2.5-0.5B-Instruct")
                }
            }
            is ModelDownloadState.Downloading -> {
                LinearProgressIndicator(
                    progress = { s.percent / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = Cyan
                )
                Text("${s.percent}% descargado", color = TextMain)
            }
            is ModelDownloadState.Downloaded -> {
                Text("Descarga completa.", color = Cyan)
                Button(
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            val validFile = isValidGgufFile(s.path)
                            if (validFile == null) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Archivo de modelo inválido o vacío", Toast.LENGTH_LONG).show()
                                }
                                return@launch
                            }
                            try {
                                val result: ModelLoadResult = EngramNative.nativeLoadModel(validFile.absolutePath, 4, 1024)
                                withContext(Dispatchers.Main) {
                                    if (result.success) {
                                        onModelLoaded(validFile.absolutePath, model.name)
                                    } else {
                                        Toast.makeText(context, "Error al cargar modelo: ${result.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            } catch (e: Throwable) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Fallo nativo al cargar modelo: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) {
                    Text("Cargar modelo y entrar al chat")
                }
            }
            is ModelDownloadState.Loaded -> {
                Text("Modelo listo.", color = Cyan)
                Button(
                    onClick = { onModelLoaded(s.path, model.name) },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) {
                    Text("Entrar al chat")
                }
            }
            is ModelDownloadState.Error -> {
                Text(s.message, color = Error)
                Button(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                    Text("Omitir y entrar al chat (sin modelo)")
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
        TextButton(onClick = onSkip) {
            Text("Omitir por ahora", color = TextMuted)
        }
    }
}

@Composable
fun HistoryDrawer(
    history: ChatHistoryManager,
    onChatSelected: (ChatEntry) -> Unit,
    onNewChat: () -> Unit,
    onDismiss: () -> Unit
) {
    val chats by remember { mutableStateOf(history.listChats()) }
    var search by remember { mutableStateOf("") }

    Column(modifier = Modifier.width(320.dp).background(Surface)) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Historial",
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = onNewChat,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Nuevo chat",
                        tint = Obsidian,
                        modifier = Modifier.size(18.dp)
                    )
                    Text("Nuevo chat", color = Obsidian)
                }
            }
        }
        HorizontalDivider(color = Border)

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(chats.filter { it.title.contains(search, ignoreCase = true) }) { entry ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Surface)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp).clickable {
                            onChatSelected(entry)
                        },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.title, style = MaterialTheme.typography.bodyMedium, color = TextMain, maxLines = 1)
                            Text("${entry.messages.size} mensajes", style = MaterialTheme.typography.bodySmall, color = TextMuted, maxLines = 1)
                        }
                        IconButton(onClick = { history.deleteChat(entry.id) }) {
                            Icon(imageVector = Icons.Default.Delete, contentDescription = "Eliminar chat", tint = Error)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ChatScreen(
    modelName: String,
    cartridgeName: String,
    enabled: Boolean,
    onEnabled: (Boolean) -> Unit,
    modelPath: String?,
    onModelSelected: (String, String) -> Unit,
    onSettings: () -> Unit,
    onTokenMonitorChanged: (Boolean) -> Unit,
    showTokenMonitor: Boolean,
    engineSettings: EngineSettings,
    onSettingsChanged: (EngineSettings) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf<String>() }

    val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            try {
                val file = copyUriToPrivate(context, uri, "models")
                val validFile = isValidGgufFile(file.absolutePath)
                if (validFile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "No se pudo leer el archivo .gguf seleccionado", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                val safeCtx = engineSettings.nCtx.coerceIn(512, 2048)
                val safeThreads = engineSettings.nThreads.coerceIn(1, 8)
                val result: ModelLoadResult = EngramNative.nativeLoadModel(
                    validFile.absolutePath,
                    safeThreads,
                    safeCtx
                )
                withContext(Dispatchers.Main) {
                    if (result.success) {
                        onModelSelected(validFile.absolutePath, validFile.nameWithoutExtension)
                        Toast.makeText(context, "Modelo cargado: ${validFile.nameWithoutExtension}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Error al cargar: ${result.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Error importando modelo: ${e.message ?: "fallo inesperado"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    LaunchedEffect(enabled) {
        EngramNative.nativeSetCartridgeEnabled(enabled)
    }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = modelName,
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f).clickable {
                    ggufPicker.launch(arrayOf("application/octet-stream", "*/*"))
                }
            )
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Cambiar modelo",
                tint = Cyan,
                modifier = Modifier.size(20.dp)
            )
            Switch(checked = enabled, onCheckedChange = onEnabled)
            IconButton(onClick = onSettings) {
                Icon(imageVector = Icons.Default.Settings, contentDescription = "Ajustes", tint = Cyan)
            }
        }

        HorizontalDivider(color = Border)

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { text ->
                MessageBubble(text, isUser = text.startsWith("Tú:"))
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = message,
                onValueChange = { message = it },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(18.dp),
                placeholder = { Text("Escribe un mensaje", color = TextMuted) },
                colors = darkTextFieldColors()
            )
            Button(
                onClick = {
                    val prompt = message.trim()
                    if (prompt.isNotEmpty() && modelPath != null) {
                        messages += "Tú: $prompt"
                        messages += "IA: "
                        val responseIndex = messages.size - 1
                        message = ""
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                EngramNative.nativeGenerateStream(
                                    prompt,
                                    engineSettings.temperature,
                                    engineSettings.maxTokens,
                                    engineSettings.nThreads,
                                    object : NativeGenerationCallback {
                                        override fun onToken(piece: String) {
                                            scope.launch(Dispatchers.Main) {
                                                val current = messages.getOrElse(responseIndex) { "IA: " }
                                                messages[responseIndex] = current + piece
                                            }
                                        }
                                    }
                                )
                            }
                            if (result.isBlank()) {
                                messages[responseIndex] = "IA: Modelo no cargado o generación bloqueada"
                            }
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = "Enviar",
                    tint = Obsidian,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        if (showTokenMonitor) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "n_ctx=${engineSettings.nCtx} · temp=${String.format("%.1f", engineSettings.temperature)} · maxTok=${engineSettings.maxTokens} · hilos=${engineSettings.nThreads}",
                style = MaterialTheme.typography.bodySmall,
                color = TextMuted,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
            )
        }
    }
}

@Composable
fun MessageBubble(text: String, isUser: Boolean = false) {
    val displayText = if (isUser) text.removePrefix("Tú: ") else text.removePrefix("IA: ")
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isUser) Color(0xFF1F2633) else Surface,
        border = BorderStroke(1.dp, Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(displayText, color = TextMain, fontSize = 15.sp)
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
        Button(
            onClick = { documentPicker.launch(arrayOf("text/plain", "text/markdown", "application/pdf")) },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Seleccionar .txt .md o .pdf") }
        ForgeStep("2", "Modelo objetivo", if (hiddenSize > 0) "$modelName · d=$hiddenSize · vocab=$vocabSize" else modelName)
        OutlinedTextField(
            value = cartuchoName,
            onValueChange = { cartuchoName = it },
            label = { Text("Nombre del cartucho") },
            modifier = Modifier.fillMaxWidth()
        )
        Text(status, color = TextMuted, fontSize = 13.sp)

        Button(
            onClick = {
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
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
        ) {
            Text("Compilar Cartucho .engram")
        }
    }
}

@Composable
fun ForgeStep(number: String, title: String, detail: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Surface,
        border = BorderStroke(1.dp, Border)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(number, color = Cyan, fontWeight = FontWeight.Bold)
            Column {
                Text(title, color = TextMain, fontWeight = FontWeight.Bold)
                Text(detail, color = TextMuted, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun LibraryScreen(
    modelName: String,
    modelPath: String?,
    cartridgeName: String,
    cartridgePath: String?,
    onModel: (String, String) -> Unit,
    onCartridge: (String, String) -> Unit,
    onDismissKyberos: () -> Unit,
    onRestoreKyberos: () -> Unit,
    isKyberosDismissed: Boolean
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            try {
                val file = copyUriToPrivate(context, uri, "models")
                val validFile = isValidGgufFile(file.absolutePath)
                if (validFile == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "El archivo .gguf está vacío o no es accesible", Toast.LENGTH_LONG).show()
                    }
                    return@launch
                }
                val result: ModelLoadResult = EngramNative.nativeLoadModel(validFile.absolutePath, 4, 1024)
                withContext(Dispatchers.Main) {
                    if (result.success) {
                        onModel(validFile.absolutePath, validFile.nameWithoutExtension)
                        Toast.makeText(context, "Modelo listo: ${validFile.nameWithoutExtension}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "No se pudo cargar el modelo: ${result.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Fallo al importar .gguf: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                }
            }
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
                ModelCatalogCard(
                    model,
                    state,
                    onDownload = { scope.launch(Dispatchers.IO) { downloadManager.download(model) } },
                    onUse = { path ->
                        scope.launch(Dispatchers.IO) {
                            val validFile = isValidGgufFile(path)
                            if (validFile == null) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Modelo no encontrado en almacenamiento", Toast.LENGTH_LONG).show()
                                }
                                return@launch
                            }
                            try {
                                val result: ModelLoadResult = EngramNative.nativeLoadModel(validFile.absolutePath, 4, 1024)
                                withContext(Dispatchers.Main) {
                                    if (result.success) {
                                        onModel(validFile.absolutePath, model.name)
                                        Toast.makeText(context, "Activo: ${model.name}", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(context, "Error al activar modelo: ${result.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            } catch (e: Throwable) {
                                withContext(Dispatchers.Main) {
                                    Toast.makeText(context, "Error nativo al usar modelo: ${e.message ?: "error"}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onDelete = { downloadManager.delete(model) },
                    onCancel = { downloadManager.cancel(model) }
                )
            }
        }

        Button(onClick = { ggufPicker.launch(arrayOf("application/octet-stream", "*/*")) }) {
            Text("+ Importar .gguf local")
        }

        Text("Cartuchos", color = TextMain, fontWeight = FontWeight.Bold)
        LibraryCard("Kyberos Manual", "Predeterminado · ejemplo explicativo", !isKyberosDismissed)

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!isKyberosDismissed) {
                Button(
                    onClick = onDismissKyberos,
                    colors = ButtonDefaults.buttonColors(containerColor = Error, contentColor = TextMain)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Ocultar Kyberos",
                        tint = TextMain,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Ocultar Kyberos", color = TextMain)
                }
            } else {
                Button(
                    onClick = onRestoreKyberos,
                    colors = ButtonDefaults.buttonColors(containerColor = Border, contentColor = TextMain)
                ) {
                    Icon(
                        imageVector = Icons.Default.Restore,
                        contentDescription = "Restaurar Kyberos",
                        tint = TextMain,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Restaurar Kyberos", color = TextMain)
                }
            }
        }

        Text(
            text = "Un cartucho .engram es un índice de vectores semánticos construido desde un documento de texto. " +
                "Kyberos Manual es el ejemplo predeterminado que muestra cómo funciona la memoria Flash del cartucho.",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            modifier = Modifier.padding(top = 8.dp)
        )

        Button(onClick = { engramPicker.launch(null) }) { Text("+ Importar .engram") }
    }
}

@Composable
fun LibraryCard(title: String, detail: String, compatible: Boolean) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Surface,
        border = BorderStroke(1.dp, Border)
    ) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column {
                Text(title, color = TextMain, fontWeight = FontWeight.Bold)
                Text(detail, color = TextMuted, fontSize = 13.sp)
            }
            Text(if (compatible) "Cargado" else "Oculto", color = if (compatible) Cyan else Error, fontSize = 12.sp)
        }
    }
}

@Composable
fun ModelCatalogCard(
    model: RecommendedModel,
    state: ModelDownloadState,
    onDownload: () -> Unit,
    onUse: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Surface,
        border = BorderStroke(1.dp, Border)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(model.name, color = TextMain, fontWeight = FontWeight.Bold)
                    Text(
                        "~${model.sizeMb} MB · d=${model.hiddenSize}${if (model.recommended) " · recomendado" else ""}",
                        color = TextMuted,
                        fontSize = 12.sp
                    )
                }
                if (state is ModelDownloadState.Loaded || state is ModelDownloadState.Downloaded) {
                    TextButton(onClick = onDelete) { Text("Eliminar", color = Error) }
                }
            }

            when (val s = state) {
                is ModelDownloadState.NotDownloaded -> Button(
                    onClick = onDownload,
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) { Text("Descargar") }
                is ModelDownloadState.Downloading -> {
                    val mb = s.downloadedBytes / (1024 * 1024)
                    LinearProgressIndicator(
                        progress = { s.percent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Cyan
                    )
                    Text("${s.percent}% · $mb MB descargados", color = TextMuted, fontSize = 12.sp)
                    TextButton(onClick = onCancel) { Text("Cancelar", color = Error) }
                }
                is ModelDownloadState.Downloaded -> Button(
                    onClick = { onUse(s.path) },
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) { Text("Usar") }
                is ModelDownloadState.Loaded -> Button(
                    onClick = {},
                    enabled = false,
                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)
                ) { Text("Activo") }
                is ModelDownloadState.Error -> Text(s.message, color = Error, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun Pill(text: String) {
    Surface(
        shape = RoundedCornerShape(50),
        color = Surface,
        border = BorderStroke(1.dp, Border)
    ) {
        Text(text, color = TextMain, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
    }
}

@Composable
fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan, unfocusedBorderColor = Border,
    focusedTextColor = TextMain, unfocusedTextColor = TextMain, cursorColor = Cyan
)

private fun copyEngramTreeToPrivate(context: Context, treeUri: Uri): String {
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

private fun extractDocumentText(context: Context, uri: Uri, copied: File): String {
    val name = copied.name.lowercase()
    return if (name.endsWith(".pdf")) {
        copied.inputStream().use { input ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(input).use { document ->
                com.tom_roush.pdfbox.text.PDFTextStripper().getText(document)
            }
        }
    } else copied.readText()
}
