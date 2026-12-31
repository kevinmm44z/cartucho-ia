package com.cartuchoengram

import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import android.speech.tts.TextToSpeech
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import com.cartuchoengram.nativebridge.EngramNative
import com.cartuchoengram.nativebridge.EngramNative.NativeGenerationCallback
import com.cartuchoengram.nativebridge.ModelInfoSnapshot
import com.cartuchoengram.nativebridge.TelemetrySnapshot
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

// Neutral Carbon Monochrome Palette (WCAG 2.2 AA/AAA — ChatGPT / Apple / Linear grade)
private val Obsidian = Color(0xFF111111)
private val CardSurface = Color(0xFF1B1B1D)
private val ElevatedSurface = Color(0xFF262629)
private val Border = Color(0xFF2C2C30)
private val Cyan = Color(0xFFF5F5F7)        // Crisp monochrome primary accent (no harsh neon)
private val Emerald = Color(0xFF34D399)     // Semantic ready dot only
private val Amber = Color(0xFFFBBF24)
private val TextMain = Color(0xFFF5F5F7)
private val TextMuted = Color(0xFFA1A1AA)
private val ErrorRed = Color(0xFFF87171)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android 15 & 16 (API 35/36) edge-to-edge compliance
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        PDFBoxResourceLoader.init(applicationContext)
        setContent { CartuchoEngramApp() }
    }
}

private fun copyUriToPrivate(context: Context, uri: Uri, folder: String, defaultExt: String = ""): File {
    val dir = File(context.filesDir, folder).apply { mkdirs() }
    var fileName = "${folder}_${System.currentTimeMillis()}$defaultExt"
    context.contentResolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME),
        null,
        null,
        null,
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            val raw = cursor.getString(0)
            if (!raw.isNullOrBlank()) fileName = raw
        }
    }
    if (defaultExt.isNotEmpty() && !fileName.lowercase().endsWith(defaultExt.lowercase())) {
        fileName += defaultExt
    }
    val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val outFile = File(dir, safeName)
    context.contentResolver.openInputStream(uri)?.use { input ->
        FileOutputStream(outFile).use { output ->
            val buf = ByteArray(256 * 1024)
            var n: Int
            while (input.read(buf).also { n = it } != -1) {
                output.write(buf, 0, n)
            }
            output.flush()
        }
    } ?: throw IllegalStateException("No se pudo abrir el archivo seleccionado")
    return outFile
}

private fun copyEngramTreeToPrivate(context: Context, treeUri: Uri): File {
    val root = DocumentFile.fromTreeUri(context, treeUri)
        ?: throw IllegalStateException("No se pudo leer la carpeta seleccionada")
    val rawName = (root.name ?: "imported_${System.currentTimeMillis()}").removeSuffix(".engram")
    val safeName = rawName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
    val out = File(CartridgeCatalog.engramRoot(context), "$safeName.engram")
    if (out.exists()) out.deleteRecursively()
    out.mkdirs()

    for (child in root.listFiles()) {
        val fileName = child.name ?: continue
        if (!child.isDirectory) {
            val target = File(out, fileName)
            context.contentResolver.openInputStream(child.uri)?.use { input ->
                FileOutputStream(target).use { output -> input.copyTo(output) }
            }
        }
    }
    return out
}

private fun extractDocumentText(copied: File): String {
    val name = copied.name.lowercase()
    return if (name.endsWith(".pdf")) {
        copied.inputStream().use { input ->
            com.tom_roush.pdfbox.pdmodel.PDDocument.load(input).use { document ->
                com.tom_roush.pdfbox.text.PDFTextStripper().getText(document)
            }
        }
    } else {
        copied.readText()
    }
}

@Composable
fun CartuchoEngramApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val firstRun = remember { FirstRunManager(context) }
    val installer = remember { AssetCartridgeInstaller(context) }
    val history = remember { ChatHistoryManager(context) }
    val downloadManager = remember { ModelDownloadManager(context) }
    val snackbarHostState = remember { SnackbarHostState() }

    var screen by remember { mutableStateOf(if (firstRun.acceptedTerms()) "main" else "language") }
    var pendingOnboardingModel by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingNotice by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(0) }
    val tabBackStack = remember { mutableStateListOf<Int>() }

    fun navigateToTab(target: Int, resetStack: Boolean = false) {
        if (target == tab) return
        if (resetStack) {
            tabBackStack.clear()
            if (target != 0) tabBackStack.add(0)
        } else {
            tabBackStack.add(tab)
        }
        tab = target
    }

    fun navigateBackTab() {
        if (tabBackStack.isNotEmpty()) {
            tab = tabBackStack.removeAt(tabBackStack.lastIndex)
        } else {
            tab = 0
        }
    }

    var engineSettings by remember { mutableStateOf(firstRun.loadEngineSettings()) }
    var appLanguage by remember { mutableStateOf(firstRun.appLanguage()) }
    val appStrings = remember(appLanguage) { AppLocalization.stringsFor(appLanguage) }
    var modelName by remember { mutableStateOf("Sin modelo cargado") }
    var modelPath by remember { mutableStateOf<String?>(null) }
    var modelInfo by remember { mutableStateOf(ModelInfoSnapshot()) }
    var isLoadingModel by remember { mutableStateOf(false) }
    var isOpeningChat by remember { mutableStateOf(false) }
    var loadingLabel by remember { mutableStateOf("Preparando motor local...") }

    var cartridgeName by remember { mutableStateOf("Sin cartucho") }
    var cartridgePath by remember { mutableStateOf<String?>(null) }
    var cartridgeEnabled by remember { mutableStateOf(firstRun.cartridgeEnabled()) }
    var telemetry by remember { mutableStateOf(TelemetrySnapshot()) }

    var localModels by remember { mutableStateOf<List<LocalModelEntry>>(emptyList()) }
    var localImageModels by remember { mutableStateOf<List<File>>(ImageGenManager.listLocalModels(context)) }
    var activeImageModelPath by remember { mutableStateOf<String?>(null) }
    var activeFlow by remember { mutableStateOf<CartuchoFlow?>(null) }
    var localCartridges by remember { mutableStateOf<List<LocalCartridgeEntry>>(emptyList()) }
    var isKyberosDismissed by remember { mutableStateOf(installer.isKyberosDismissed()) }
    var deviceCaps by remember { mutableStateOf(DeviceProbe.inspect(context)) }

    var settingsExpanded by remember { mutableStateOf(false) }
    var showTokenMonitor by remember { mutableStateOf(firstRun.showTokenMonitor()) }
    var showModelSelector by remember { mutableStateOf(false) }
    var showHfSearch by remember { mutableStateOf(false) }

    // Local on-device TTS (0 MB extra, works completely offline)
    val tts = remember {
        var instance: TextToSpeech? = null
        instance = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                instance?.language = Locale("es", "MX")
            }
        }
        instance
    }
    DisposableEffect(Unit) {
        onDispose {
            tts.stop()
            tts.shutdown()
        }
    }

    // Active chat state (persisted in ChatHistoryManager)
    var activeChatId by remember { mutableStateOf(history.newChatId()) }
    val chatMessages = remember { mutableStateListOf<ChatMessage>() }
    var chatHistoryList by remember { mutableStateOf(history.listChats()) }

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)

    suspend fun refreshCatalogsAsync() {
        val (models, cartridges, dismissed) = withContext(Dispatchers.IO) {
            Triple(
                downloadManager.listLocalModels(),
                CartridgeCatalog.listCartridges(context),
                installer.isKyberosDismissed(),
            )
        }
        localModels = models
        localImageModels = withContext(Dispatchers.IO) { ImageGenManager.listLocalModels(context) }
        localCartridges = cartridges
        isKyberosDismissed = dismissed
        downloadManager.markActiveModel(modelPath)
    }

    suspend fun refreshNativeStateAsync() {
        val (info, tel) = withContext(Dispatchers.IO) {
            EngramNative.getModelInfoSafe() to EngramNative.getTelemetrySafe()
        }
        modelInfo = info
        telemetry = tel
    }

    suspend fun showNotice(msg: String) {
        if (screen != "main") {
            pendingNotice = msg
            return
        }
        snackbarHostState.currentSnackbarData?.dismiss()
        snackbarHostState.showSnackbar(msg)
    }

    LaunchedEffect(screen, pendingNotice) {
        val msg = pendingNotice
        if (screen == "main" && msg != null) {
            pendingNotice = null
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg)
        }
    }

    suspend fun activateModel(path: String, displayName: String, settings: EngineSettings = engineSettings): Boolean {
        if (isLoadingModel) return false
        loadingLabel = "Cargando $displayName..."
        isLoadingModel = true
        val safeCtxForDevice = if (deviceCaps.totalRamMb in 1..2200) settings.nCtx.coerceAtMost(512) else settings.nCtx
        return try {
            val res = withContext(Dispatchers.IO) {
                firstRun.setPendingModelLoad(path)
                try {
                    EngramNative.loadModelSafe(path, settings.nThreads, safeCtxForDevice)
                } finally {
                    firstRun.clearPendingModelLoad()
                }
            }
            if (res.success) {
                modelPath = path
                modelName = displayName
                withContext(Dispatchers.IO) { firstRun.saveLastModelPath(path) }
                refreshNativeStateAsync()
                refreshCatalogsAsync()
                isLoadingModel = false
                showNotice("Modelo listo: $displayName (d=${modelInfo.nEmbd}, ctx=${modelInfo.ctxSize})")
                true
            } else {
                refreshNativeStateAsync()
                refreshCatalogsAsync()
                isLoadingModel = false
                showNotice("No se pudo cargar $displayName: ${res.message}")
                false
            }
        } finally {
            isLoadingModel = false
        }
    }

    suspend fun activateCartridge(dirPath: String, displayName: String): Boolean {
        val ok = withContext(Dispatchers.IO) {
            val loaded = EngramNative.nativeLoadCartridge(dirPath)
            if (loaded) EngramNative.nativeSetCartridgeEnabled(cartridgeEnabled)
            loaded
        }
        if (ok) {
            cartridgePath = dirPath
            cartridgeName = displayName
            withContext(Dispatchers.IO) { firstRun.saveLastCartridgePath(dirPath) }
            refreshNativeStateAsync()
            refreshCatalogsAsync()
            val compatNote = if (modelInfo.loaded && !telemetry.cartridgeCompatible) {
                " (incompatible con modelo d=${modelInfo.nEmbd})"
            } else {
                " (${telemetry.cartridgeNumVectors} vecs)"
            }
            showNotice("Cartucho cargado: $displayName$compatNote")
            return true
        } else {
            showNotice("No se pudo abrir el cartucho .engram")
            return false
        }
    }

    // Startup initialization: install built-in Kyberos cartridge + safe auto-load last model & cartridge
    LaunchedEffect(Unit) {
        var crashedModelName: String? = null
        withContext(Dispatchers.IO) {
            downloadManager.cleanupOrphanPartFiles()
            val installed = installer.installIfNeeded()
            val availableCartridges = CartridgeCatalog.listCartridges(context)
            val savedCart = firstRun.lastCartridgePath()?.let { p -> availableCartridges.find { it.path == p } }
            val chosenCart = savedCart ?: availableCartridges.firstOrNull { !it.isBuiltInKyberos || !installer.isKyberosDismissed() }
                ?: installed.firstOrNull()?.let { CartridgeCatalog.inspect(it) }

            if (chosenCart != null) {
                val ok = EngramNative.nativeLoadCartridge(chosenCart.path)
                if (ok) {
                    EngramNative.nativeSetCartridgeEnabled(cartridgeEnabled)
                    withContext(Dispatchers.Main) {
                        cartridgePath = chosenCart.path
                        cartridgeName = chosenCart.name
                    }
                }
            }

            val pendingCrash = firstRun.pendingModelLoad()
            if (pendingCrash != null) {
                firstRun.clearPendingModelLoad()
                firstRun.clearLastModelPath()
                crashedModelName = File(pendingCrash).nameWithoutExtension
            } else {
                val models = downloadManager.listLocalModels()
                val savedModel = firstRun.lastModelPath()?.let { p -> models.find { it.path == p && it.isValidGguf } }
                val chosenModel = savedModel ?: models.firstOrNull { it.isValidGguf }
                if (chosenModel != null) {
                    withContext(Dispatchers.Main) { isLoadingModel = true }
                    firstRun.setPendingModelLoad(chosenModel.path)
                    val res = EngramNative.loadModelSafe(chosenModel.path, engineSettings.nThreads, engineSettings.nCtx)
                    firstRun.clearPendingModelLoad()
                    withContext(Dispatchers.Main) {
                        isLoadingModel = false
                        if (res.success) {
                            modelPath = chosenModel.path
                            modelName = chosenModel.name
                            firstRun.saveLastModelPath(chosenModel.path)
                        }
                    }
                }
            }
        }
        refreshNativeStateAsync()
        refreshCatalogsAsync()
        if (crashedModelName != null) {
            showNotice("La carga anterior de $crashedModelName falló (posible falta de RAM). Prueba n_ctx=512 en Ajustes.")
        }
    }

    // Shared GGUF file picker accessible from Chat, Model Sheet, and Library
    val ggufPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                isLoadingModel = true
                val imported = withContext(Dispatchers.IO) {
                    runCatching { copyUriToPrivate(context, uri, "models", ".gguf") }
                }
                isLoadingModel = false
                imported.onSuccess { file ->
                    if (!ModelDownloadManager.isValidGgufFile(file)) {
                        file.delete()
                        showNotice("El archivo seleccionado no es un modelo GGUF válido")
                    } else {
                        val lower = file.name.lowercase()
                        val isImageGguf = listOf("diffusion", "sd-", "sd_", "sd15", "sd_turbo", "turbo", "flux", "lcm")
                            .any { it in lower }
                        if (isImageGguf) {
                            val target = File(ImageGenManager.modelsDir(context), file.name)
                            withContext(Dispatchers.IO) {
                                file.copyTo(target, overwrite = true)
                                file.delete()
                            }
                            activeImageModelPath = target.absolutePath
                            refreshCatalogsAsync()
                            showNotice("Modelo de imagen listo: ${target.nameWithoutExtension}")
                        } else {
                            activeImageModelPath = null
                            activateModel(file.absolutePath, file.nameWithoutExtension)
                        }
                    }
                }.onFailure { err ->
                    showNotice("Error al importar: ${err.message}")
                }
            }
        }
    }

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Cyan,
            background = Obsidian,
            surface = CardSurface,
            onBackground = TextMain,
            onSurface = TextMain,
        ),
    ) {
    CompositionLocalProvider(LocalAppStrings provides appStrings) {
        when (screen) {
            "language" -> LanguagePickerScreen(
                currentLanguage = appLanguage,
                onLanguageSelected = {
                    appLanguage = it
                    firstRun.saveAppLanguage(it)
                },
                onContinue = {
                    screen = "terms"
                },
            )

            "terms" -> TermsScreen(
                currentLanguage = appLanguage,
                onLanguageChanged = {
                    appLanguage = it
                    firstRun.saveAppLanguage(it)
                },
            ) {
                if (!isOpeningChat) {
                    isOpeningChat = true
                    loadingLabel = "Preparando biblioteca inicial..."
                    firstRun.acceptTerms()
                    val firstLocal = localModels.firstOrNull()
                    if (firstLocal == null) {
                        screen = "download"
                    } else if (localImageModels.isEmpty()) {
                        pendingOnboardingModel = firstLocal.path to firstLocal.name
                        screen = "image_beta"
                    } else {
                        screen = "main"
                    }
                    isOpeningChat = false
                }
            }

            "download" -> FirstModelDownloadScreen(
                manager = downloadManager,
                isOpeningChat = isOpeningChat || isLoadingModel,
                onModelDownloadedAndReady = { path, name ->
                    if (!isOpeningChat && !isLoadingModel) {
                        pendingOnboardingModel = path to name
                        screen = "image_beta"
                    }
                },
                onSkip = {
                    if (!isOpeningChat) {
                        screen = "main"
                    }
                },
            )

            "image_beta" -> ImageBetaSetupScreen(
                llmName = pendingOnboardingModel?.second ?: "Modelo LLM listo",
                isOpeningChat = isOpeningChat || isLoadingModel,
                onStartChat = {
                    val chosen = pendingOnboardingModel
                    if (!isOpeningChat && !isLoadingModel) {
                        scope.launch {
                            isOpeningChat = true
                            loadingLabel = if (chosen != null) "Abriendo chat y cargando ${chosen.second}..." else "Abriendo chat..."
                            try {
                                if (chosen != null) {
                                    activateModel(chosen.first, chosen.second)
                                }
                                screen = "main"
                            } finally {
                                isOpeningChat = false
                            }
                        }
                    }
                },
            )

            else -> {
                BackHandler(enabled = drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                }

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    drawerContent = {
                        ModalDrawerSheet(drawerContainerColor = CardSurface) {
                            HistoryDrawer(
                                chats = chatHistoryList,
                                activeChatId = activeChatId,
                                onChatSelected = { entry ->
                                    activeChatId = entry.id
                                    chatMessages.clear()
                                    chatMessages.addAll(entry.messages)
                                    val isImgChat = entry.modelPath?.startsWith("image:") == true ||
                                        entry.messages.any { !it.imagePath.isNullOrBlank() }
                                    if (isImgChat) {
                                        val savedPath = entry.modelPath?.removePrefix("image:")
                                        activeImageModelPath = savedPath?.takeIf { File(it).exists() }
                                            ?: localImageModels.firstOrNull()?.absolutePath
                                    } else {
                                        activeImageModelPath = null
                                    }
                                    tab = 0
                                    scope.launch { drawerState.close() }
                                },
                                onNewChat = {
                                    activeChatId = history.newChatId()
                                    chatMessages.clear()
                                    tab = 0
                                    scope.launch { drawerState.close() }
                                },
                                onDeleteChat = { id ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { history.deleteChat(id) }
                                        chatHistoryList = withContext(Dispatchers.IO) { history.listChats() }
                                        if (id == activeChatId) {
                                            activeChatId = history.newChatId()
                                            chatMessages.clear()
                                        }
                                    }
                                },
                                onOpenLibrary = {
                                    navigateToTab(2)
                                    scope.launch {
                                        drawerState.close()
                                        refreshCatalogsAsync()
                                        refreshNativeStateAsync()
                                    }
                                },
                                onOpenForge = {
                                    navigateToTab(1)
                                    scope.launch { drawerState.close() }
                                },
                            )
                        }
                    },
                ) {
                    Scaffold(
                        containerColor = Obsidian,
                        contentWindowInsets = WindowInsets.safeDrawing,
                        snackbarHost = {
                            SnackbarHost(hostState = snackbarHostState) { data ->
                                Snackbar(
                                    snackbarData = data,
                                    containerColor = ElevatedSurface,
                                    contentColor = TextMain,
                                    actionColor = Cyan,
                                )
                            }
                        },
                        bottomBar = {
                            CleanBottomBar(
                                selectedTab = tab,
                                onSelectTab = { newTab ->
                                    navigateToTab(newTab, resetStack = true)
                                    if (newTab == 2) {
                                        scope.launch {
                                            refreshCatalogsAsync()
                                            refreshNativeStateAsync()
                                        }
                                    }
                                },
                            )
                        },
                    ) { padding ->
                        Box(
                            Modifier
                                .padding(padding)
                                .fillMaxSize()
                                .background(Obsidian),
                        ) {
                            when (tab) {
                                0 -> if (activeImageModelPath != null) {
                                    // Automatic UI switch: selected model is an Image model -> show ImageGen UI under same header!
                                    val imgName = ImageGenManager.CATALOG
                                        .firstOrNull { File(activeImageModelPath!!).name == it.fileName }?.name
                                        ?: File(activeImageModelPath!!).nameWithoutExtension
                                    Column(modifier = Modifier.fillMaxSize().background(Obsidian)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            IconButton(onClick = {
                                                scope.launch {
                                                    chatHistoryList = withContext(Dispatchers.IO) { history.listChats() }
                                                    drawerState.open()
                                                }
                                            }, modifier = Modifier.size(40.dp)) {
                                                Icon(Icons.Rounded.Menu, contentDescription = "Menú", tint = TextMain)
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f).clickable {
                                                    showModelSelector = true
                                                    scope.launch { refreshCatalogsAsync() }
                                                },
                                            ) {
                                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                    Box(Modifier.size(7.dp).clip(CircleShape).background(Emerald))
                                                    Text(imgName, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                }
                                                Text("Imagen · Toca para cambiar", color = TextMuted, fontSize = 11.sp)
                                            }
                                            IconButton(
                                                onClick = {
                                                    showModelSelector = true
                                                    scope.launch { refreshCatalogsAsync() }
                                                },
                                                modifier = Modifier.size(40.dp),
                                            ) {
                                                Icon(Icons.Rounded.Add, contentDescription = "Agregar modelo", tint = TextMain)
                                            }
                                        }
                                        HorizontalDivider(color = Border, thickness = 0.5.dp)
                                        Box(modifier = Modifier.weight(1f)) {
                                            ImageGenScreen(
                                                deviceCaps = deviceCaps,
                                                historyMessages = chatMessages.toList(),
                                                onSaveTurn = { imgPrompt, imgFile, imgStatus, imgError ->
                                                    val now = System.currentTimeMillis()
                                                    chatMessages.add(ChatMessage("user", imgPrompt, now))
                                                    chatMessages.add(
                                                        ChatMessage(
                                                            role = "assistant",
                                                            text = imgError ?: imgStatus.ifBlank { "Imagen generada" },
                                                            timestamp = now + 1,
                                                            imagePath = imgFile?.absolutePath,
                                                        ),
                                                    )
                                                    val firstUser = chatMessages.firstOrNull { it.role == "user" }?.text ?: "Imagen"
                                                    val entry = ChatEntry(
                                                        id = activeChatId,
                                                        title = firstUser.take(42),
                                                        modelPath = "image:${activeImageModelPath ?: ""}",
                                                        messages = chatMessages.toList(),
                                                        updatedAt = now + 1,
                                                    )
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) { history.saveChat(entry) }
                                                        chatHistoryList = withContext(Dispatchers.IO) { history.listChats() }
                                                    }
                                                },
                                                onNotify = { msg -> scope.launch { showNotice(msg) } },
                                            )
                                        }
                                    }
                                } else ChatScreen(
                                    modelName = modelName,
                                    modelPath = modelPath,
                                    modelInfo = modelInfo,
                                    isLoadingModel = isLoadingModel,
                                    cartridgeName = cartridgeName,
                                    cartridgePath = cartridgePath,
                                    cartridgeEnabled = cartridgeEnabled,
                                    telemetry = telemetry,
                                    messages = chatMessages,
                                    showTokenMonitor = showTokenMonitor,
                                    engineSettings = engineSettings,
                                    onOpenDrawer = {
                                        scope.launch {
                                            chatHistoryList = withContext(Dispatchers.IO) { history.listChats() }
                                            drawerState.open()
                                        }
                                    },
                                    onOpenModelSelector = {
                                        showModelSelector = true
                                        scope.launch { refreshCatalogsAsync() }
                                    },
                                    onOpenLibrary = { tab = 2 },
                                    onToggleCartridge = { enabled ->
                                        cartridgeEnabled = enabled
                                        EngramNative.nativeSetCartridgeEnabled(enabled)
                                        scope.launch {
                                            withContext(Dispatchers.IO) { firstRun.saveCartridgeEnabled(enabled) }
                                            refreshNativeStateAsync()
                                        }
                                    },
                                    onToggleThinking = { enabled ->
                                        val updated = engineSettings.copy(enableThinking = enabled)
                                        engineSettings = updated
                                        firstRun.saveEngineSettings(updated)
                                    },
                                    onSpeakText = { text ->
                                        val clean = PromptBuilder.stripThinking(text)
                                        if (clean.isNotBlank()) {
                                            tts.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "cartucho_tts")
                                        }
                                    },
                                    onStopSpeaking = { tts.stop() },
                                    onNotify = { msg -> scope.launch { showNotice(msg) } },
                                    onOpenSettings = { tab = 3 },
                                    onTelemetryUpdated = { scope.launch { refreshNativeStateAsync() } },
                                    onPersistMessages = {
                                        if (chatMessages.isNotEmpty()) {
                                            val firstUser = chatMessages.firstOrNull { it.role == "user" }?.text ?: "Conversación"
                                            val entry = ChatEntry(
                                                id = activeChatId,
                                                title = firstUser.take(42),
                                                modelPath = modelPath,
                                                messages = chatMessages.toList(),
                                                updatedAt = System.currentTimeMillis(),
                                            )
                                            scope.launch {
                                                withContext(Dispatchers.IO) { history.saveChat(entry) }
                                                chatHistoryList = withContext(Dispatchers.IO) { history.listChats() }
                                            }
                                        }
                                    },
                                    activeFlow = activeFlow,
                                    onClearFlow = { activeFlow = null },
                                )

                                5 -> FlowsScreen(
                                    deviceCaps = deviceCaps,
                                    onUseFlowInChat = { flow ->
                                        activeFlow = flow
                                        activeImageModelPath = null
                                        tab = 0
                                        scope.launch { showNotice("Flujo activo en chat: ${flow.name}") }
                                    },
                                    onOpenImageGen = {
                                        val sdModel = localImageModels.firstOrNull()
                                        if (sdModel != null) {
                                            activeImageModelPath = sdModel.absolutePath
                                            tab = 0
                                        } else {
                                            showModelSelector = true
                                            scope.launch { showNotice("Descarga un modelo de imagen desde el selector +") }
                                        }
                                    },
                                    onNotify = { msg -> scope.launch { showNotice(msg) } },
                                )

                                1 -> ForgeScreen(
                                    modelName = modelName,
                                    modelPath = modelPath,
                                    modelInfo = modelInfo,
                                    onBack = { navigateBackTab() },
                                    onOpenLibrary = { navigateToTab(2) },
                                    onCartuchoReady = { dir, name ->
                                        scope.launch {
                                            activateCartridge(dir, name)
                                        }
                                    },
                                )

                                2 -> LibraryScreen(
                                    onBack = { navigateBackTab() },
                                    downloadManager = downloadManager,
                                    localModels = localModels,
                                    localCartridges = localCartridges,
                                    activeModelPath = modelPath,
                                    modelInfo = modelInfo,
                                    activeCartridgePath = cartridgePath,
                                    isLoadingModel = isLoadingModel,
                                    isKyberosDismissed = isKyberosDismissed,
                                    onDownloadAndActivate = { model ->
                                        scope.launch {
                                            val downloadedPath = downloadManager.download(model)
                                            if (downloadedPath != null) {
                                                activateModel(downloadedPath, model.name)
                                            }
                                        }
                                    },
                                    onActivateModel = { path, name ->
                                        scope.launch { activateModel(path, name) }
                                    },
                                    onDeleteModel = { path ->
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                if (path == modelPath) {
                                                    EngramNative.nativeUnloadModel()
                                                    firstRun.clearLastModelPath()
                                                }
                                                downloadManager.deleteByPath(path)
                                            }
                                            if (path == modelPath) {
                                                modelPath = null
                                                modelName = "Sin modelo cargado"
                                            }
                                            refreshNativeStateAsync()
                                            refreshCatalogsAsync()
                                        }
                                    },
                                    onImportLocalGguf = {
                                        ggufPicker.launch(arrayOf("application/octet-stream", "*/*"))
                                    },
                                    onSearchHuggingFace = {
                                        showHfSearch = true
                                    },
                                    onActivateCartridge = { entry ->
                                        scope.launch { activateCartridge(entry.path, entry.name) }
                                    },
                                    onDeleteCartridge = { entry ->
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                if (entry.path == cartridgePath) {
                                                    EngramNative.nativeUnloadCartridge()
                                                    firstRun.clearLastCartridgePath()
                                                }
                                                if (entry.isBuiltInKyberos) {
                                                    installer.dismissKyberos()
                                                }
                                                CartridgeCatalog.deleteCartridge(entry.path)
                                            }
                                            if (entry.path == cartridgePath) {
                                                cartridgePath = null
                                                cartridgeName = "Sin cartucho"
                                            }
                                            refreshNativeStateAsync()
                                            refreshCatalogsAsync()
                                        }
                                    },
                                    onImportEngramTree = { uri ->
                                        scope.launch {
                                            val copied = withContext(Dispatchers.IO) {
                                                runCatching { copyEngramTreeToPrivate(context, uri) }
                                            }
                                            copied.onSuccess { dir ->
                                                if (CartridgeCatalog.isValidCartridgeDir(dir)) {
                                                    val info = CartridgeCatalog.inspect(dir)
                                                    activateCartridge(info.path, info.name)
                                                } else {
                                                    dir.deleteRecursively()
                                                    snackbarHostState.showSnackbar("La carpeta no contiene manifest.json, index.sqlite, vectors.bin y keys.bin")
                                                }
                                            }.onFailure { err ->
                                                snackbarHostState.showSnackbar("Error importando cartucho: ${err.message}")
                                            }
                                        }
                                    },
                                    onRestoreKyberos = {
                                        scope.launch {
                                            installer.restoreKyberos()
                                            val installed = withContext(Dispatchers.IO) { installer.installIfNeeded() }
                                            refreshCatalogsAsync()
                                            installed.firstOrNull()?.let { dir ->
                                                val info = CartridgeCatalog.inspect(dir)
                                                activateCartridge(info.path, info.name)
                                            }
                                        }
                                    },
                                    onShareCartridge = { entry ->
                                        scope.launch {
                                            val zipRes = withContext(Dispatchers.IO) {
                                                runCatching { CartridgeSharer.zipCartridgeToCache(context, entry.path, entry.name) }
                                            }
                                            zipRes.onSuccess { zipFile ->
                                                CartridgeSharer.shareZip(context, zipFile, entry.name)
                                            }.onFailure { err ->
                                                showNotice("Error al exportar cartucho: ${err.message}")
                                            }
                                        }
                                    },
                                    onOpenImageStudio = { navigateToTab(4) },
                                    deviceCaps = deviceCaps,
                                )

                                4 -> Column(modifier = Modifier.fillMaxSize().background(Obsidian)) {
                                    BackHandler { navigateBackTab() }
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        IconButton(onClick = { navigateBackTab() }) {
                                            Icon(Icons.Rounded.ArrowBack, contentDescription = "Regresar", tint = TextMain)
                                        }
                                        Text("Crear imagen", color = TextMain, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    HorizontalDivider(color = Border, thickness = 0.5.dp)
                                    Box(modifier = Modifier.weight(1f)) {
                                        ImageGenScreen(
                                            deviceCaps = deviceCaps,
                                            onNotify = { msg -> scope.launch { showNotice(msg) } },
                                        )
                                    }
                                }

                                else -> SettingsScreen(
                                    engineSettings = engineSettings,
                                    onSettingsChanged = { newSettings ->
                                        val ctxChanged = newSettings.nCtx != engineSettings.nCtx
                                        engineSettings = newSettings
                                        firstRun.saveEngineSettings(newSettings)
                                        val currentPath = modelPath
                                        if (ctxChanged && currentPath != null) {
                                            scope.launch { activateModel(currentPath, modelName, newSettings) }
                                        }
                                    },
                                    onClose = { navigateBackTab() },
                                    showTokenMonitor = showTokenMonitor,
                                    onTokenMonitorChanged = {
                                        showTokenMonitor = it
                                        firstRun.saveShowTokenMonitor(it)
                                    },
                                    onOpenLibrary = {
                                        navigateToTab(2)
                                        scope.launch {
                                            refreshCatalogsAsync()
                                            refreshNativeStateAsync()
                                        }
                                    },
                                    onOpenForge = { navigateToTab(1) },
                                    currentLanguage = appLanguage,
                                    onLanguageChanged = {
                                        appLanguage = it
                                        firstRun.saveAppLanguage(it)
                                    },
                                )
                            }

                            if (settingsExpanded) {
                                SettingsScreen(
                                    engineSettings = engineSettings,
                                    onSettingsChanged = { newSettings ->
                                        val ctxChanged = newSettings.nCtx != engineSettings.nCtx
                                        engineSettings = newSettings
                                        firstRun.saveEngineSettings(newSettings)
                                        val currentPath = modelPath
                                        if (ctxChanged && currentPath != null) {
                                            scope.launch { activateModel(currentPath, modelName, newSettings) }
                                        }
                                    },
                                    onClose = { settingsExpanded = false },
                                    showTokenMonitor = showTokenMonitor,
                                    onTokenMonitorChanged = {
                                        showTokenMonitor = it
                                        firstRun.saveShowTokenMonitor(it)
                                    },
                                    currentLanguage = appLanguage,
                                    onLanguageChanged = {
                                        appLanguage = it
                                        firstRun.saveAppLanguage(it)
                                    },
                                )
                            }

                            if (showModelSelector) {
                                ModelsSelectorSheet(
                                    models = localModels,
                                    imageModels = localImageModels,
                                    currentModelPath = modelPath,
                                    activeImageModelPath = activeImageModelPath,
                                    onModelSelected = { entry ->
                                        showModelSelector = false
                                        activeImageModelPath = null
                                        scope.launch { activateModel(entry.path, entry.name) }
                                    },
                                    onImageModelSelected = { imgFile ->
                                        showModelSelector = false
                                        activeImageModelPath = imgFile.absolutePath
                                        tab = 0
                                    },
                                    onImportLocal = {
                                        ggufPicker.launch(arrayOf("application/octet-stream", "*/*"))
                                    },
                                    onSearchHuggingFace = {
                                        showHfSearch = true
                                    },
                                    onOpenLibrary = { navigateToTab(2) },
                                    onDismiss = { showModelSelector = false },
                                )
                            }

                            if (showHfSearch) {
                                HuggingFaceSearchDialog(
                                    manager = downloadManager,
                                    onModelDownloaded = { path, name ->
                                        scope.launch {
                                            showNotice("Modelo descargado e importado: $name")
                                            refreshCatalogsAsync()
                                            activateModel(path, name)
                                        }
                                    },
                                    onDismiss = { showHfSearch = false },
                                )
                            }

                            // Blocking loading bar when opening chat or loading a GGUF model to prevent multi-click races
                            if (isOpeningChat || isLoadingModel) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Obsidian.copy(alpha = 0.72f))
                                        .clickable(enabled = true, onClick = {}),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(18.dp),
                                        color = CardSurface,
                                        border = BorderStroke(1.dp, Cyan.copy(alpha = 0.5f)),
                                        modifier = Modifier.padding(28.dp).fillMaxWidth(),
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(20.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                        ) {
                                            Text(
                                                text = loadingLabel,
                                                color = TextMain,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                            )
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                                color = Cyan,
                                                trackColor = Border,
                                            )
                                            Text(
                                                text = "Espera un momento, preparando memoria y contexto...",
                                                color = TextMuted,
                                                fontSize = 12.sp,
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
    }
    }
}

@Composable
private fun CleanBottomBar(
    selectedTab: Int,
    onSelectTab: (Int) -> Unit,
) {
    val strings = LocalAppStrings.current
    val barBg = Color(0xFF161618)
    val inactive = Color(0xFF8E8E93)
    // Only the essential primary destinations.
    val items = listOf(
        Triple(0, strings.navChat, if (selectedTab == 0) Icons.Rounded.ChatBubble else Icons.Rounded.ChatBubbleOutline),
        Triple(5, strings.navFlows, Icons.Rounded.Widgets),
        Triple(3, strings.navSettings, Icons.Rounded.Settings),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(barBg)
            .navigationBarsPadding(),
    ) {
        HorizontalDivider(color = Border, thickness = 0.5.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (idx, label, icon) ->
                val isSelected = selectedTab == idx
                val tint = if (isSelected) TextMain else inactive
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable { onSelectTab(idx) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .width(28.dp)
                            .height(2.dp)
                            .background(if (isSelected) TextMain else Color.Transparent),
                    )
                    Spacer(Modifier.height(6.dp))
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = tint,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        color = tint,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun navItemColors() = NavigationBarItemDefaults.colors(
    selectedIconColor = TextMain,
    selectedTextColor = TextMain,
    indicatorColor = Color.Transparent,
    unselectedIconColor = Color(0xFF8E8E93),
    unselectedTextColor = Color(0xFF8E8E93),
)

@Composable
fun FirstModelDownloadScreen(
    manager: ModelDownloadManager,
    isOpeningChat: Boolean,
    onModelDownloadedAndReady: (String, String) -> Unit,
    onSkip: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val curatedModels = remember {
        manager.catalog.filter {
            it.fileName in setOf(
                "Qwen3.5-2B-Q4_K_M.gguf",
                "Qwen3.5-2B-Heretic.i1-Q4_K_M.gguf",
                "Qwen3.5-0.8B-Q4_K_M.gguf",
                "Dolphin3.0-Llama3.2-1B-Q4_K_M.gguf",
            )
        }
    }
    var selectedModel by remember { mutableStateOf(curatedModels.first()) }
    val model = selectedModel
    val state by manager.state(model).collectAsState()
    val caps = remember { DeviceProbe.inspect(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Obsidian)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Paso 2 de 3 · 100% offline", color = Cyan, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            TextButton(onClick = onSkip, enabled = !isOpeningChat) {
                Text("Omitir", color = Color(0xFFD97757), fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        }
        Text(
            text = "Prepara tu motor de IA local",
            style = MaterialTheme.typography.headlineSmall,
            color = TextMain,
            fontWeight = FontWeight.Bold,
        )
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Tu teléfono detectado", color = Cyan, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Text(
                    "RAM: ${caps.availableRamMb} MB libres / ${caps.totalRamMb} MB · Espacio libre: ${caps.freeStorageMb} MB · ${caps.cpuCores} núcleos",
                    color = TextMain,
                    fontSize = 12.sp,
                )
                Text("Recomendación: ${caps.recommendedTier}", color = Emerald, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            text = "Elige tu modelo inicial (puedes cambiarlo después desde el botón +):",
            style = MaterialTheme.typography.bodySmall,
            color = TextMuted,
            lineHeight = 19.sp,
        )
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            curatedModels.forEach { option ->
                val isSelected = option.fileName == selectedModel.fileName
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) Cyan.copy(alpha = 0.12f) else CardSurface,
                    border = BorderStroke(1.dp, if (isSelected) Cyan else Border),
                    modifier = Modifier.fillMaxWidth().clickable { selectedModel = option },
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(option.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                            StatusBadge(option.category, if (option.category == "Sin censura") Color(0xFFF59E0B) else Cyan)
                        }
                        Text(
                            "~${option.sizeMb} MB · Razonamiento: ${option.reasoningLevel} · ${option.description}",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Cartucho IA también genera imágenes (Beta)", color = Emerald, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Text(
                    "Primero descarga un modelo de texto (LLM). Después, en la biblioteca de modelos podrás descargar los modelos de generación de imágenes Beta.",
                    color = TextMuted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        }
        if (isOpeningChat) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                color = Cyan,
                trackColor = Border,
            )
            Text("Abriendo chat y preparando el modelo...", color = Cyan, fontSize = 12.sp)
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (val s = state) {
                    is ModelDownloadState.NotDownloaded -> {
                        Button(
                            onClick = {
                                scope.launch {
                                    val path = manager.download(model)
                                    if (path != null) onModelDownloadedAndReady(path, model.name)
                                }
                            },
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Descargar ${model.name}", fontWeight = FontWeight.Bold)
                        }
                    }

                    is ModelDownloadState.Downloading -> {
                        val mb = s.downloadedBytes / (1024 * 1024)
                        val totalMb = (s.totalBytes / (1024 * 1024)).coerceAtLeast(model.sizeMb.toLong())
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Obsidian,
                            border = BorderStroke(1.dp, Color(0xFFD97757).copy(alpha = 0.7f)),
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        color = Color(0xFFD97757),
                                        strokeWidth = 2.dp,
                                    )
                                    Text(
                                        "Descargando ${model.name}…",
                                        color = TextMain,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 13.sp,
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { s.percent / 100f },
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                                    color = Color(0xFFD97757),
                                    trackColor = Border,
                                )
                                Text(
                                    "No cierres la app mientras termina la descarga. Al finalizar pasaremos al paso 3 (Imágenes Beta).",
                                    color = TextMuted,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                )
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${s.percent}% · $mb / $totalMb MB", color = TextMain, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = "Cancelar",
                                        color = ErrorRed,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { manager.cancel(model) },
                                    )
                                }
                            }
                        }
                    }

                    is ModelDownloadState.Downloaded -> {
                        Text("Descarga completa y verificada (GGUF).", color = Emerald, fontWeight = FontWeight.SemiBold)
                        Button(
                            onClick = { onModelDownloadedAndReady(s.path, model.name) },
                            enabled = !isOpeningChat,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) {
                            Text(if (isOpeningChat) "Abriendo chat..." else "Cargar modelo y entrar al chat", fontWeight = FontWeight.Bold)
                        }
                    }

                    is ModelDownloadState.Loaded -> {
                        Text("Modelo cargado y listo.", color = Emerald, fontWeight = FontWeight.SemiBold)
                        Button(
                            onClick = { onModelDownloadedAndReady(s.path, model.name) },
                            enabled = !isOpeningChat,
                            modifier = Modifier.fillMaxWidth().height(50.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) {
                            Text(if (isOpeningChat) "Abriendo chat..." else "Entrar al chat", fontWeight = FontWeight.Bold)
                        }
                    }

                    is ModelDownloadState.Error -> {
                        Text(s.message, color = ErrorRed, fontSize = 13.sp)
                        Button(
                            onClick = {
                                scope.launch {
                                    val path = manager.download(model)
                                    if (path != null) onModelDownloadedAndReady(path, model.name)
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) {
                            Text("Reintentar descarga", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        TextButton(onClick = onSkip, enabled = !isOpeningChat, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("Omitir e ir a Biblioteca después", color = TextMuted)
        }
    }
}

@Composable
fun HistoryDrawer(
    chats: List<ChatEntry>,
    activeChatId: String,
    onChatSelected: (ChatEntry) -> Unit,
    onNewChat: () -> Unit,
    onDeleteChat: (String) -> Unit,
    onOpenLibrary: () -> Unit = {},
    onOpenForge: () -> Unit = {},
) {
    Column(
        modifier = Modifier
            .width(300.dp)
            .fillMaxHeight()
            .background(CardSurface)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Conversaciones",
                style = MaterialTheme.typography.titleMedium,
                color = TextMain,
                fontWeight = FontWeight.Bold,
            )
            Button(
                onClick = onNewChat,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Nuevo chat", fontWeight = FontWeight.Bold)
            }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onOpenLibrary() }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                Text("Modelos de IA", color = TextMain, fontSize = 14.sp)
            }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { onOpenForge() }.padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = TextMuted, modifier = Modifier.size(18.dp))
                Text("Cartuchos", color = TextMain, fontSize = 14.sp)
            }
        }
        HorizontalDivider(color = Border)

        if (chats.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Aún no hay chats guardados", color = TextMuted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(chats, key = { it.id }) { entry ->
                    val selected = entry.id == activeChatId
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) Cyan.copy(alpha = 0.12f) else ElevatedSurface,
                        border = BorderStroke(1.dp, if (selected) Cyan else Border),
                        modifier = Modifier.fillMaxWidth().clickable { onChatSelected(entry) },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.title,
                                    color = TextMain,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${entry.messages.size} mensajes",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            IconButton(onClick = { onDeleteChat(entry.id) }) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = ErrorRed)
                            }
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
    modelPath: String?,
    modelInfo: ModelInfoSnapshot,
    isLoadingModel: Boolean,
    cartridgeName: String,
    cartridgePath: String?,
    cartridgeEnabled: Boolean,
    telemetry: TelemetrySnapshot,
    messages: MutableList<ChatMessage>,
    showTokenMonitor: Boolean,
    engineSettings: EngineSettings,
    onOpenDrawer: () -> Unit,
    onOpenModelSelector: () -> Unit,
    onOpenLibrary: () -> Unit,
    onToggleCartridge: (Boolean) -> Unit,
    onToggleThinking: (Boolean) -> Unit,
    onSpeakText: (String) -> Unit,
    onStopSpeaking: () -> Unit,
    onNotify: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onTelemetryUpdated: () -> Unit,
    onPersistMessages: () -> Unit,
    activeFlow: CartuchoFlow? = null,
    onClearFlow: () -> Unit = {},
) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val listState = rememberLazyListState()
    var inputText by remember { mutableStateOf("") }
    var isGenerating by remember { mutableStateOf(false) }
    var monitorExpanded by remember { mutableStateOf(false) }
    var showImageStudio by remember { mutableStateOf(false) }
    var isAgentImageGen by remember { mutableStateOf(false) }
    var agentImgPhase by remember { mutableStateOf("Preparando imagen...") }
    var agentImgFraction by remember { mutableStateOf(0.05f) }
    var agentImgStep by remember { mutableStateOf(0) }
    var agentImgTotal by remember { mutableStateOf(6) }
    var agentImgPreview by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    val ctxForImg = LocalContext.current
    val imgCaps = remember { DeviceProbe.inspect(ctxForImg) }

    suspend fun runInlineImageAgent(imagePrompt: String, responseIdx: Int) {
        val sdModels = withContext(Dispatchers.IO) { ImageGenManager.listLocalModels(ctxForImg) }
        val sdModel = sdModels.firstOrNull()
        val sdBin = withContext(Dispatchers.IO) { ImageGenManager.findSdBinary(ctxForImg) }
        if (sdModel == null || sdBin == null) {
            if (responseIdx < messages.size) {
                messages[responseIdx] = messages[responseIdx].copy(
                    text = "Para generar imágenes sin conexión en el chat, primero descarga **Stable Diffusion 1.5 (Q4_0)** desde el botón **`+`** arriba.",
                )
            }
            isGenerating = false
            isAgentImageGen = false
            onPersistMessages()
            return
        }
        isAgentImageGen = true
        agentImgPhase = "Cargando modelo de imagen..."
        agentImgFraction = 0.05f
        agentImgStep = 0
        agentImgTotal = 6
        agentImgPreview = null
        if (responseIdx < messages.size) {
            messages[responseIdx] = messages[responseIdx].copy(text = "Generando imagen: *$imagePrompt*...")
        }
        val res = ImageGenManager.generate(
            context = ctxForImg,
            modelFile = sdModel,
            prompt = imagePrompt,
            width = 256,
            height = 256,
            steps = 6,
            cfgScale = 7.0f,
            threads = EngineSettings.defaultThreads(),
            onProgress = { p ->
                scope.launch(Dispatchers.Main) {
                    agentImgPhase = p.phase
                    agentImgFraction = p.fraction
                    agentImgStep = p.step
                    agentImgTotal = p.totalSteps.coerceAtLeast(1)
                    val pf = p.previewFile
                    if (pf != null && pf.exists() && pf.length() > 128L) {
                        val bmp = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = pf.readBytes()
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            }.getOrNull()
                        }
                        if (bmp != null) agentImgPreview = bmp
                    }
                }
            },
            onLog = {},
        )
        isAgentImageGen = false
        agentImgPreview = null
        if (responseIdx < messages.size) {
            if (res.success && res.imageFile != null) {
                messages[responseIdx] = messages[responseIdx].copy(
                    text = "Imagen lista (${res.message}) · *$imagePrompt*",
                    imagePath = res.imageFile.absolutePath,
                )
            } else {
                messages[responseIdx] = messages[responseIdx].copy(text = res.message.ifBlank { "No se pudo crear la imagen" })
            }
        }
        isGenerating = false
        onTelemetryUpdated()
        onPersistMessages()
    }

    if (showImageStudio) {
        BackHandler { showImageStudio = false }
        Column(modifier = Modifier.fillMaxSize().background(Obsidian)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { showImageStudio = false }) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Volver al chat", tint = TextMain)
                }
                Text("Volver al chat", color = TextMain, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider(color = Border, thickness = 0.5.dp)
            Box(modifier = Modifier.weight(1f)) {
                ImageGenScreen(deviceCaps = imgCaps, onNotify = onNotify)
            }
        }
        return
    }

    val quickPrompts = remember {
        listOf(
            "Explícame algo difícil de forma sencilla",
            "Ayúdame a redactar un mensaje o correo",
            "¿Qué puedes hacer sin conexión a internet?",
        )
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    fun sendPrompt(rawPrompt: String, compareOnOff: Boolean = false) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty() || isGenerating) return
        if (modelPath == null || !modelInfo.loaded) {
            val directImg = AgentRouter.extractDirectImagePrompt(prompt)
            if (directImg == null) return
        }

        val priorHistory = messages.toList()
        messages.add(ChatMessage("user", prompt, System.currentTimeMillis()))
        messages.add(ChatMessage("assistant", "", System.currentTimeMillis()))
        val responseIdx = messages.lastIndex
        inputText = ""
        isGenerating = true

        // Only direct-route image generation when the user explicitly asks to draw an image
        val directImagePrompt = if (!compareOnOff) AgentRouter.extractDirectImagePrompt(prompt) else null
        if (directImagePrompt != null) {
            scope.launch { runInlineImageAgent(directImagePrompt, responseIdx) }
            return
        }

        scope.launch {
            val activeCartForPrompt = if (cartridgeEnabled && telemetry.cartridgeLoaded) cartridgeName else null
            val flashHit = if ((cartridgeEnabled || compareOnOff) && cartridgePath != null) {
                withContext(Dispatchers.IO) { FlashEngramFacts.retrieve(cartridgePath, prompt) }
            } else {
                FlashFactHit("", 0, 0, 0L)
            }

            if (compareOnOff && telemetry.cartridgeLoaded) {
                val prevEnabled = cartridgeEnabled
                val promptOff = PromptBuilder.buildConversationPrompt(
                    history = emptyList(),
                    latestUserPrompt = prompt,
                    enableThinking = engineSettings.enableThinking,
                    systemProfile = SystemEngramProfile.DIRECTO.id,
                    activeCartridgeName = null,
                    flashContext = null,
                    customPrompt = engineSettings.customPrompt,
                )
                val promptOn = PromptBuilder.buildConversationPrompt(
                    history = emptyList(),
                    latestUserPrompt = prompt,
                    enableThinking = engineSettings.enableThinking,
                    systemProfile = SystemEngramProfile.CARTUCHO.id,
                    activeCartridgeName = cartridgeName,
                    flashContext = flashHit.combinedText.ifBlank { null },
                    customPrompt = engineSettings.customPrompt,
                )
                val (offText, onText, onHits, onGate) = withContext(Dispatchers.IO) {
                    EngramNative.nativeSetCartridgeEnabled(false)
                    val respOff = EngramNative.nativeGenerateStream(
                        promptOff,
                        0.0f,
                        engineSettings.maxTokens.coerceAtMost(128),
                        engineSettings.nThreads,
                        false,
                        NativeGenerationCallback {},
                    )
                    EngramNative.nativeSetCartridgeEnabled(true)
                    val respOn = EngramNative.nativeGenerateStream(
                        promptOn,
                        0.0f,
                        engineSettings.maxTokens.coerceAtMost(128),
                        engineSettings.nThreads,
                        false,
                        NativeGenerationCallback {},
                    )
                    val telAfter = EngramNative.getTelemetrySafe()
                    EngramNative.nativeSetCartridgeEnabled(prevEnabled)
                    arrayOf(respOff.trim(), respOn.trim(), telAfter.hits.toString(), String.format("%.2f", telAfter.lastGate))
                }
                if (responseIdx < messages.size) {
                    messages[responseIdx] = messages[responseIdx].copy(
                        text = "[OFF · Sin cartucho]\n$offText\n\n[ON · $cartridgeName · Dual-Path Flash ${flashHit.lookupUs} µs | hits=$onHits | g_t=$onGate]\n$onText",
                    )
                }
                isGenerating = false
                onTelemetryUpdated()
                onPersistMessages()
                return@launch
            }

            val hasImgTool = withContext(Dispatchers.IO) {
                ImageGenManager.findSdBinary(ctxForImg) != null && ImageGenManager.listLocalModels(ctxForImg).isNotEmpty()
            }
            val lowerModel = modelName.lowercase()
            val isTinyRetroModel = lowerModel.contains("0.5b") ||
                lowerModel.contains("360m") ||
                lowerModel.contains("135m") ||
                lowerModel.contains("smol")
            val formattedPrompt = PromptBuilder.buildConversationPrompt(
                history = priorHistory,
                latestUserPrompt = prompt,
                enableThinking = if (isTinyRetroModel) false else engineSettings.enableThinking,
                systemProfile = if (activeFlow != null) SystemEngramProfile.PROMPT.id else engineSettings.systemProfile,
                activeCartridgeName = activeCartForPrompt,
                flashContext = if (cartridgeEnabled && engineSettings.systemProfile == SystemEngramProfile.CARTUCHO.id) flashHit.combinedText.ifBlank { null } else null,
                customPrompt = activeFlow?.systemPrompt?.ifBlank { null } ?: engineSettings.customPrompt,
                hasImageTool = hasImgTool,
                compactForTinyModel = isTinyRetroModel,
            )

            val tokenBuffer = StringBuilder(if (engineSettings.enableThinking) "<think>\n" else "")
            val bufferLock = Any()
            var lastUiFlush = 0L
            var guardTriggeredReason: String? = null

            val reqMaxTokens = when {
                AgentRouter.isWebPageRequest(prompt) -> maxOf(engineSettings.maxTokens, 640)
                isTinyRetroModel -> 96
                else -> maxOf(engineSettings.maxTokens, 512)
            }
            val finalResult = withContext(Dispatchers.IO) {
                EngramNative.nativeGenerateStream(
                    formattedPrompt,
                    engineSettings.temperature,
                    reqMaxTokens,
                    engineSettings.nThreads,
                    engineSettings.enableThinking,
                    NativeGenerationCallback { piece ->
                        var snapshot: String? = null
                        var stopForLoop = false
                        val now = System.currentTimeMillis()
                        synchronized(bufferLock) {
                            tokenBuffer.append(piece)
                            if (engineSettings.enableThinking && guardTriggeredReason == null) {
                                val check = ThinkingGuard.check(tokenBuffer.toString())
                                if (check.shouldStop) {
                                    guardTriggeredReason = check.reason
                                    stopForLoop = true
                                }
                            }
                            if (now - lastUiFlush >= 65L || stopForLoop) {
                                lastUiFlush = now
                                snapshot = tokenBuffer.toString()
                            }
                        }
                        if (stopForLoop) {
                            EngramNative.nativeStopGeneration()
                        }
                        if (snapshot != null) {
                            val textToShow = snapshot!!
                            scope.launch(Dispatchers.Main) {
                                if (responseIdx < messages.size) {
                                    messages[responseIdx] = messages[responseIdx].copy(text = textToShow)
                                }
                            }
                        }
                    },
                )
            }
            val finalSnapshot = synchronized(bufferLock) { tokenBuffer.toString() }
            var rawText = when {
                finalSnapshot.isNotBlank() -> finalSnapshot
                finalResult.isNotBlank() -> finalResult
                else -> "No se generó respuesta (verifica el modelo en Biblioteca)."
            }

            // If ThinkingGuard stopped a runaway/hallucinating <think> loop, close </think> and force a clean final answer!
            val loopReason = guardTriggeredReason
            if (loopReason != null) {
                val partialThink = splitThinkingContent(rawText).first
                val closedPrefix = "<think>$partialThink\n\n[$loopReason]</think>\n\n"
                if (responseIdx < messages.size) {
                    messages[responseIdx] = messages[responseIdx].copy(text = closedPrefix)
                }
                val forcedAnswerPrompt = buildString {
                    append("<|im_start|>system\nResponde directamente en español de forma clara y concisa. NO uses <think>.<|im_end|>\n")
                    append("<|im_start|>user\n").append(prompt).append("<|im_end|>\n")
                    append("<|im_start|>assistant\n<think>\n\n</think>\n\n")
                }
                val aBuf = StringBuilder(closedPrefix)
                val aLock = Any()
                var aFlush = 0L
                val forcedFinal = withContext(Dispatchers.IO) {
                    EngramNative.nativeGenerateStream(
                        forcedAnswerPrompt,
                        0.2f,
                        220,
                        engineSettings.nThreads,
                        false,
                        NativeGenerationCallback { piece ->
                            var snap: String? = null
                            val now = System.currentTimeMillis()
                            synchronized(aLock) {
                                aBuf.append(piece)
                                if (now - aFlush >= 65L) { aFlush = now; snap = aBuf.toString() }
                            }
                            if (snap != null) {
                                scope.launch(Dispatchers.Main) {
                                    if (responseIdx < messages.size) {
                                        messages[responseIdx] = messages[responseIdx].copy(text = snap!!)
                                    }
                                }
                            }
                        },
                    )
                }
                rawText = synchronized(aLock) { aBuf.toString() }.ifBlank { closedPrefix + forcedFinal }
            }
            // Only trigger tools emitted OUTSIDE <think>...</think> (never accidentally from internal monologue)
            val answerOnly = PromptBuilder.stripThinking(rawText)
            val toolImagePrompt = AgentRouter.extractToolTagPrompt(answerOnly)
            if (toolImagePrompt != null) {
                runInlineImageAgent(toolImagePrompt, responseIdx)
                return@launch
            }
            // Real 2-step Agentic Tool Loop: LLM requested a tool -> run real Android/STEM tool -> feed real result back to LLM!
            val toolCmd = AgentRouter.extractToolTagCommand(answerOnly)
            val toolCalc = AgentRouter.extractToolTagCalc(answerOnly)
            val toolBalance = AgentRouter.extractToolTagBalance(answerOnly)
            val toolSolve = AgentRouter.extractToolTagSolve(answerOnly)
            val toolDerive = AgentRouter.extractToolTagDerive(answerOnly)
            val toolIntegrate = AgentRouter.extractToolTagIntegrate(answerOnly)
            val wantsDevice = AgentRouter.hasDeviceInfoTag(answerOnly)
            if (toolCmd != null || toolCalc != null || toolBalance != null || toolSolve != null || toolDerive != null || toolIntegrate != null || wantsDevice) {
                // Preserve Step 1 thinking chain and emit a distinct <tool_trace> card so tool execution is clearly separated from the final answer
                val prevThink = splitThinkingContent(rawText).first
                val toolLabel = when {
                    toolCmd != null -> "run_cmd: $toolCmd"
                    toolCalc != null -> "calc: $toolCalc"
                    toolBalance != null -> "balance: $toolBalance"
                    toolSolve != null -> "solve: $toolSolve"
                    toolDerive != null -> "derive: $toolDerive"
                    toolIntegrate != null -> "integrate: $toolIntegrate"
                    else -> "device_info"
                }
                val runningHeader = buildString {
                    if (prevThink.isNotEmpty()) append("<think>").append(prevThink).append("</think>")
                    append("<tool_trace>Ejecutando ").append(toolLabel).append("…</tool_trace>")
                }
                if (responseIdx < messages.size) {
                    messages[responseIdx] = messages[responseIdx].copy(text = runningHeader)
                }
                val toolOutput = withContext(Dispatchers.IO) {
                    when {
                        toolCmd != null -> AndroidAgentTools.executeCommand(ctxForImg, toolCmd).output
                        toolCalc != null -> AndroidAgentTools.executeCommand(ctxForImg, "calc $toolCalc").output
                        toolBalance != null -> StemSolverEngine.balanceChemicalEquation(toolBalance)
                        toolSolve != null -> StemSolverEngine.solveEquation(toolSolve)
                        toolDerive != null -> StemSolverEngine.differentiatePolynomial(toolDerive)
                        toolIntegrate != null -> StemSolverEngine.integratePolynomial(toolIntegrate)
                        else -> AndroidAgentTools.inspectDeviceReport(ctxForImg)
                    }
                }
                val doneHeader = buildString {
                    if (prevThink.isNotEmpty()) append("<think>").append(prevThink).append("</think>")
                    append("<tool_trace>").append(toolLabel).append("\n").append(toolOutput.take(600)).append("</tool_trace>")
                }
                if (responseIdx < messages.size) {
                    messages[responseIdx] = messages[responseIdx].copy(text = doneHeader)
                }
                val followUpPrompt = buildString {
                    append("<|im_start|>system\nEres un tutor claro y preciso en español. Usa ÚNICAMENTE el resultado exacto devuelto por la herramienta local. Explica brevemente en máximo 4 líneas y termina siempre con el resultado final completo. Prohibido inventar coeficientes distintos, símbolos '?' o pasos que contradigan la herramienta.<|im_end|>\n")
                    append("<|im_start|>user\n").append(prompt).append("\n\n[Resultado real de herramienta local]:\n").append(toolOutput.take(900)).append("<|im_end|>\n")
                    append("<|im_start|>assistant\n")
                    if (!engineSettings.enableThinking) append("<think>\n\n</think>\n\n")
                }
                val fBuf = StringBuilder(doneHeader)
                val fLock = Any()
                var fFlush = 0L
                val followFinal = withContext(Dispatchers.IO) {
                    EngramNative.nativeGenerateStream(
                        followUpPrompt,
                        0.1f,
                        maxOf(engineSettings.maxTokens, 448).coerceAtMost(512),
                        engineSettings.nThreads,
                        engineSettings.enableThinking,
                        NativeGenerationCallback { piece ->
                            var snap: String? = null
                            val now = System.currentTimeMillis()
                            synchronized(fLock) {
                                fBuf.append(piece)
                                if (now - fFlush >= 65L) { fFlush = now; snap = fBuf.toString() }
                            }
                            if (snap != null) {
                                scope.launch(Dispatchers.Main) {
                                    if (responseIdx < messages.size) {
                                        messages[responseIdx] = messages[responseIdx].copy(text = snap!!)
                                    }
                                }
                            }
                        },
                    )
                }
                val finalAnswer = synchronized(fLock) { fBuf.toString() }.ifBlank { doneHeader + followFinal }
                val strippedFinal = AgentRouter.stripToolTags(finalAnswer)
                val visibleAfterTool = strippedFinal
                    .replace(Regex("""<tool_trace>.*?</tool_trace>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
                    .replace(Regex("""<think>.*?</think>""", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)), "")
                    .trim()
                val guaranteedFinal = if (visibleAfterTool.isBlank()) {
                    // Never leave the user staring at only the tool box — always add a clear direct answer!
                    "$doneHeader\n\nResultado: $toolOutput"
                } else {
                    strippedFinal
                }
                if (responseIdx < messages.size) {
                    messages[responseIdx] = messages[responseIdx].copy(text = guaranteedFinal)
                }
                isGenerating = false
                onTelemetryUpdated()
                onPersistMessages()
                return@launch
            }
            if (responseIdx < messages.size) {
                messages[responseIdx] = messages[responseIdx].copy(text = AgentRouter.stripToolTags(rawText).ifBlank { rawText })
            }
            isGenerating = false
            onTelemetryUpdated()
            onPersistMessages()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        // Executive WhatsApp/Telegram-style top header bar
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IconButton(onClick = onOpenDrawer, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.Menu, contentDescription = "Historial", tint = TextMain)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable(onClick = onOpenModelSelector)
                    .padding(vertical = 4.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(if (modelInfo.loaded) Emerald else Amber),
                    )
                    Text(
                        text = if (isLoadingModel) "Cargando..." else modelName,
                        color = TextMain,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val subtitle = when {
                    !telemetry.cartridgeLoaded -> "Sin memoria externa"
                    !cartridgeEnabled -> "$cartridgeName · desactivado"
                    else -> "$cartridgeName · activo"
                }
                Text(
                    text = subtitle,
                    color = if (cartridgeEnabled && telemetry.cartridgeLoaded) TextMuted else TextMuted.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // One-tap Thinking / Chain-of-Thought pill (right in Chat header!)
            Surface(
                shape = RoundedCornerShape(50),
                color = if (engineSettings.enableThinking) Cyan.copy(alpha = 0.16f) else CardSurface,
                border = BorderStroke(1.dp, if (engineSettings.enableThinking) Cyan else Border),
                modifier = Modifier.clickable { onToggleThinking(!engineSettings.enableThinking) },
            ) {
                Text(
                    text = if (engineSettings.enableThinking) "Pensar ON" else "Pensar",
                    color = if (engineSettings.enableThinking) Cyan else TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                )
            }
            // Global (+) button inside Chat to switch/import/download models
            IconButton(
                onClick = onOpenModelSelector,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Agregar o cambiar modelo", tint = TextMain)
            }
        }
        HorizontalDivider(color = Border, thickness = 0.5.dp)

        val activeProfile = remember(engineSettings.systemProfile) {
            SystemEngramProfile.fromId(engineSettings.systemProfile)
        }
        if (false) {
        val pillColor = TextMuted
        val pillLabel = ""

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                shape = RoundedCornerShape(50),
                color = if (cartridgeEnabled && telemetry.cartridgeLoaded) pillColor.copy(alpha = 0.12f) else CardSurface,
                border = BorderStroke(1.dp, pillColor.copy(alpha = 0.4f)),
                modifier = Modifier.clickable { monitorExpanded = !monitorExpanded },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Rounded.Memory, contentDescription = null, tint = pillColor, modifier = Modifier.size(14.dp))
                    Text(
                        text = pillLabel,
                        color = pillColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                    Icon(
                        imageVector = if (monitorExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = pillColor.copy(alpha = 0.8f),
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            FilterChip(
                selected = engineSettings.enableThinking,
                onClick = { onToggleThinking(!engineSettings.enableThinking) },
                label = {
                    Text(
                        text = if (engineSettings.enableThinking) "Pensar" else "No razonar",
                        fontSize = 12.sp,
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Cyan.copy(alpha = 0.14f),
                    selectedLabelColor = Cyan,
                    containerColor = CardSurface,
                    labelColor = TextMuted,
                ),
                border = FilterChipDefaults.filterChipBorder(
                    enabled = true,
                    selected = engineSettings.enableThinking,
                    borderColor = Border,
                    selectedBorderColor = Cyan.copy(alpha = 0.6f),
                ),
                shape = RoundedCornerShape(50),
            )
        }

        }

        // Expandable technical panel (hidden by default for clean minimalist UI)
        if (monitorExpanded) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "System-Engram: ${activeProfile.label}",
                                color = TextMain,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = if (telemetry.cartridgeLoaded) "$cartridgeName (${telemetry.cartridgeNumVectors} vecs)" else "Sin cartucho externo",
                                color = TextMuted,
                                fontSize = 11.sp,
                            )
                        }
                        Switch(
                            checked = cartridgeEnabled,
                            onCheckedChange = onToggleCartridge,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Obsidian,
                                checkedTrackColor = Cyan,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = Border,
                            ),
                        )
                    }

                    if (telemetry.cartridgeLoaded && modelInfo.loaded) {
                        OutlinedButton(
                            onClick = { sendPrompt(inputText, compareOnOff = true) },
                            enabled = !isGenerating && inputText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(36.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            border = BorderStroke(1.dp, Cyan.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Icon(Icons.Rounded.CompareArrows, contentDescription = null, tint = Cyan, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Comparar respuesta ON vs OFF", color = Cyan, fontSize = 12.sp)
                        }
                    }

                    if (showTokenMonitor) {
                        HorizontalDivider(color = Border)
                        val mappedKb = telemetry.mappedBytes / 1024
                        val cacheKb = telemetry.cacheBytes / 1024
                        Text(
                            text = "${String.format("%.1f", telemetry.tokensPerSec)} tok/s · " +
                                "ctx ${telemetry.ctxUsed}/${if (telemetry.ctxMax > 0) telemetry.ctxMax else engineSettings.nCtx} · " +
                                "g_t=${String.format("%.2f", telemetry.lastGate)}\n" +
                                "hits ${telemetry.hits} · sim ${String.format("%.3f", telemetry.lastSim)} · " +
                                "lookup ${String.format("%.0f", telemetry.lookupUs)} µs · mmap $mappedKb KB\n" +
                                "Flash LRU: ${String.format("%.1f", telemetry.cacheHitRatePct)}% hit · $cacheKb KB · evic ${telemetry.cacheEvictions}",
                            color = TextMuted,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }
        }

        if (isLoadingModel) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = Border)
        }

        // Actionable banner when no model is loaded
        if (!modelInfo.loaded && !isLoadingModel) {
            Spacer(Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Amber.copy(alpha = 0.10f),
                border = BorderStroke(1.dp, Amber.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = Amber)
                    Column(Modifier.weight(1f)) {
                        Text("No hay modelo local activo", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text("Descarga o importa un .gguf en Biblioteca para chatear.", color = TextMuted, fontSize = 12.sp)
                    }
                    TextButton(onClick = onOpenLibrary) {
                        Text("Biblioteca", color = Cyan, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        // Minimalist empty state
        if (messages.isEmpty()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_cartucho_foreground),
                    contentDescription = "Logo Cartucho IA",
                    modifier = Modifier.size(64.dp),
                )
                Spacer(Modifier.height(10.dp))
                Text("¿En qué te puedo ayudar hoy?", color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                Text(
                    "Privado · Funciona sin internet",
                    color = TextMuted,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 22.dp),
                )
                quickPrompts.forEach { sample ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = CardSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp)
                            .clickable(enabled = modelInfo.loaded && !isGenerating) { sendPrompt(sample) },
                    ) {
                        Text(
                            text = sample,
                            color = if (modelInfo.loaded) TextMain else TextMuted,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 6.dp),
            ) {
                items(messages) { msg ->
                    val isLastAssistant = msg.role == "assistant" && msg === messages.lastOrNull()
                    MessageBubble(
                        msg = msg,
                        isStreaming = isGenerating && isLastAssistant,
                        onCopy = {
                            clipboard.setText(AnnotatedString(PromptBuilder.stripThinking(msg.text)))
                            onNotify("Respuesta copiada")
                        },
                        onSpeak = { onSpeakText(msg.text) },
                        onStopSpeak = onStopSpeaking,
                        onRegenerate = if (isLastAssistant && !isGenerating && messages.size >= 2) {
                            {
                                val lastUser = messages.lastOrNull { it.role == "user" }?.text
                                if (lastUser != null) {
                                    messages.removeAt(messages.lastIndex)
                                    val userIdx = messages.indexOfLast { it.role == "user" }
                                    if (userIdx >= 0) messages.removeAt(userIdx)
                                    sendPrompt(lastUser)
                                }
                            }
                        } else null,
                    )
                }
                if (isAgentImageGen) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, Border),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(agentImgPhase, color = TextMain, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${(agentImgFraction * 100f).toInt().coerceIn(0, 100)}%", color = TextMuted, fontSize = 12.sp)
                                }
                                LinearProgressIndicator(
                                    progress = { agentImgFraction.coerceIn(0.02f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                    color = Cyan,
                                    trackColor = Border,
                                )
                                agentImgPreview?.let { bmp ->
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(220.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(ElevatedSurface),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = "Vista previa en vivo",
                                            modifier = Modifier.fillMaxSize(),
                                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = Obsidian.copy(alpha = 0.78f),
                                            modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                                        ) {
                                            Text(
                                                text = if (agentImgStep > 0) "En vivo · Paso $agentImgStep/$agentImgTotal" else "En vivo",
                                                color = Cyan,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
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

        Spacer(Modifier.height(8.dp))

        // Ultra-clean composer row (no duplicate Image button — UI adapts to selected model automatically!)
        if (activeFlow != null) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.Widgets, contentDescription = null, tint = Cyan, modifier = Modifier.size(14.dp))
                        Text("Flujo: ${activeFlow.name}", color = TextMain, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (activeFlow.quickPrompt.isNotBlank()) {
                            Text(
                                text = "Probar",
                                color = Color(0xFF34D399),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { inputText = activeFlow.quickPrompt },
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Quitar flujo",
                            tint = TextMuted,
                            modifier = Modifier.size(16.dp).clickable { onClearFlow() },
                        )
                    }
                }
            }
        }
        HorizontalDivider(color = Border, thickness = 0.5.dp)
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(8.dp),
                maxLines = 4,
                placeholder = {
                    Text(
                        if (modelInfo.loaded) "Mensaje" else "Carga un modelo en Biblioteca",
                        color = TextMuted,
                    )
                },
                colors = darkTextFieldColors(),
            )

            if (isGenerating) {
                FilledIconButton(
                    onClick = {
                        if (isAgentImageGen) {
                            ImageGenManager.stopGeneration()
                            agentImgPhase = "Deteniendo..."
                        } else {
                            EngramNative.nativeStopGeneration()
                        }
                    },
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = ErrorRed, contentColor = TextMain),
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = "Detener")
                }
            } else {
                FilledIconButton(
                    onClick = { sendPrompt(inputText) },
                    enabled = inputText.isNotBlank() && modelInfo.loaded && !isLoadingModel,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = Cyan,
                        contentColor = Obsidian,
                        disabledContainerColor = CardSurface,
                        disabledContentColor = TextMuted,
                    ),
                ) {
                    Icon(Icons.Rounded.Send, contentDescription = "Enviar", modifier = Modifier.size(20.dp))
                }
            }
        }
    }
}

private fun splitThinkingContent(raw: String): Pair<String, String> {
    val startIdx = raw.indexOf("<think>")
    if (startIdx == -1) return "" to raw
    val endIdx = raw.indexOf("</think>", startIdx + 7)
    return if (endIdx == -1) {
        val thinking = raw.substring(startIdx + 7).trim()
        val before = raw.substring(0, startIdx).trim()
        thinking to before
    } else {
        val thinking = raw.substring(startIdx + 7, endIdx).trim()
        val answer = (raw.substring(0, startIdx) + raw.substring(endIdx + 8)).trim()
        thinking to answer
    }
}

private fun splitToolTraceContent(raw: String): Pair<String, String> {
    val startIdx = raw.indexOf("<tool_trace>")
    if (startIdx == -1) return "" to raw
    val endIdx = raw.indexOf("</tool_trace>", startIdx + 12)
    return if (endIdx == -1) {
        raw.substring(startIdx + 12).trim() to raw.substring(0, startIdx).trim()
    } else {
        val trace = raw.substring(startIdx + 12, endIdx).trim()
        val rest = (raw.substring(0, startIdx) + raw.substring(endIdx + 13)).trim()
        trace to rest
    }
}

@Composable
fun MessageBubble(
    msg: ChatMessage,
    isStreaming: Boolean = false,
    onCopy: (() -> Unit)? = null,
    onSpeak: (() -> Unit)? = null,
    onStopSpeak: (() -> Unit)? = null,
    onRegenerate: (() -> Unit)? = null,
) {
    val isUser = msg.role == "user"
    val (thinkingText, afterThink) = remember(msg.text, isUser) {
        if (isUser) "" to msg.text else splitThinkingContent(msg.text)
    }
    val (toolTraceText, answerText) = remember(afterThink, isUser) {
        if (isUser) "" to afterThink else splitToolTraceContent(afterThink)
    }
    var thinkingExpanded by remember { mutableStateOf(true) }
    var toolExpanded by remember { mutableStateOf(true) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
    ) {
        Surface(
            shape = RoundedCornerShape(
                topStart = 16.dp,
                topEnd = 16.dp,
                bottomStart = if (isUser) 16.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 16.dp,
            ),
            color = if (isUser) ElevatedSurface else CardSurface,
            border = BorderStroke(1.dp, if (isUser) Cyan.copy(alpha = 0.35f) else Border),
            modifier = Modifier.widthIn(max = 320.dp),
        ) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                Text(
                    text = if (isUser) "Tú" else "Cartucho IA",
                    color = if (isUser) Cyan else TextMuted,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (!isUser && thinkingText.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    val isStillThinking = isStreaming && answerText.isEmpty()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Obsidian,
                        border = BorderStroke(1.dp, Cyan.copy(alpha = if (isStillThinking) 0.5f else 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { thinkingExpanded = !thinkingExpanded },
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isStillThinking) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            color = Cyan,
                                            strokeWidth = 1.6.dp,
                                        )
                                    }
                                    Text(
                                        text = if (isStillThinking) {
                                            "Razonando en vivo…"
                                        } else {
                                            "Razonamiento (${thinkingText.length} chars)"
                                        },
                                        color = Cyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Icon(
                                    imageVector = if (thinkingExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = Cyan,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (thinkingExpanded) {
                                Spacer(Modifier.height(4.dp))
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = thinkingText,
                                        color = TextMuted,
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!isUser && toolTraceText.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    val isRunningTool = toolTraceText.startsWith("Ejecutando ") && answerText.isEmpty()
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Obsidian,
                        border = BorderStroke(1.dp, (if (isRunningTool) Amber else Emerald).copy(alpha = 0.45f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { toolExpanded = !toolExpanded },
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (isRunningTool) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(12.dp),
                                            color = Amber,
                                            strokeWidth = 1.6.dp,
                                        )
                                    }
                                    Text(
                                        text = if (isRunningTool) "Ejecutando herramienta…" else "Herramienta ejecutada",
                                        color = if (isRunningTool) Amber else Emerald,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Icon(
                                    imageVector = if (toolExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = if (isRunningTool) Amber else Emerald,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            if (toolExpanded) {
                                Spacer(Modifier.height(4.dp))
                                androidx.compose.foundation.text.selection.SelectionContainer {
                                    Text(
                                        text = toolTraceText.replace("**", "").replace("`", ""),
                                        color = TextMuted,
                                        fontSize = 11.sp,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                                        lineHeight = 16.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (!isUser && !msg.imagePath.isNullOrBlank()) {
                    val savedBmp = remember(msg.imagePath) {
                        runCatching {
                            val f = java.io.File(msg.imagePath)
                            if (f.exists() && f.length() > 128L) {
                                val bytes = f.readBytes()
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                            } else null
                        }.getOrNull()
                    }
                    if (savedBmp != null) {
                        Image(
                            bitmap = savedBmp.asImageBitmap(),
                            contentDescription = "Imagen generada",
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 200.dp, max = 320.dp)
                                .clip(RoundedCornerShape(10.dp)),
                            contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                }
                if (isUser) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        Text(
                            text = answerText,
                            color = TextMain,
                            fontSize = 15.sp,
                            lineHeight = 21.sp,
                        )
                    }
                } else {
                    if (answerText.isEmpty()) {
                        if (isStreaming) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(vertical = 4.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    color = Cyan,
                                    strokeWidth = 1.8.dp,
                                )
                                Text(
                                    text = if (thinkingText.isNotEmpty()) {
                                        "Razonando antes de responder…"
                                    } else {
                                        "Cargando y preparando respuesta…"
                                    },
                                    color = TextMuted,
                                    fontSize = 13.sp,
                                )
                            }
                        }
                    } else {
                        MarkdownText(markdown = answerText)
                    }
                }
                if (!isUser && msg.text.isNotBlank() && onCopy != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onCopy, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copiar", tint = TextMuted, modifier = Modifier.size(16.dp))
                        }
                        if (onSpeak != null) {
                            IconButton(onClick = onSpeak, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.VolumeUp, contentDescription = "Leer en voz alta (TTS local)", tint = Cyan, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (onStopSpeak != null) {
                            IconButton(onClick = onStopSpeak, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.VolumeOff, contentDescription = "Detener voz", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                        if (onRegenerate != null) {
                            IconButton(onClick = onRegenerate, modifier = Modifier.size(30.dp)) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "Regenerar", tint = TextMuted, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ForgeScreen(
    modelName: String,
    modelPath: String?,
    modelInfo: ModelInfoSnapshot,
    onBack: () -> Unit = {},
    onOpenLibrary: () -> Unit,
    onCartuchoReady: (String, String) -> Unit,
) {
    BackHandler { onBack() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var documentText by remember { mutableStateOf("") }
    var documentName by remember { mutableStateOf("Ningún documento seleccionado") }
    var cartuchoName by remember { mutableStateOf("mi_manual") }
    var status by remember { mutableStateOf("Selecciona un documento .txt, .md o .pdf para compilar un cartucho.") }
    var isBuilding by remember { mutableStateOf(false) }

    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                status = "Leyendo documento..."
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        val copied = copyUriToPrivate(context, uri, "documents")
                        val text = extractDocumentText(copied)
                        copied.name to text
                    }
                }
                res.onSuccess { (name, text) ->
                    documentName = name
                    documentText = text
                    status = "Documento listo: $name (${text.length} caracteres)"
                }.onFailure { err ->
                    status = "Error al leer documento: ${err.message}"
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Regresar", tint = TextMain)
            }
            Text("Cartuchos", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextMain)
        }
        Text(
            "Convierte tus documentos en memoria offline para el asistente.",
            color = TextMuted,
            fontSize = 13.sp,
        )

        ForgeStep("1", "Documento fuente", documentName)
        OutlinedButton(
            onClick = { documentPicker.launch(arrayOf("text/plain", "text/markdown", "application/pdf", "*/*")) },
            modifier = Modifier.fillMaxWidth(),
            border = BorderStroke(1.dp, Border),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = TextMain),
        ) {
            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Seleccionar .txt, .md o .pdf")
        }

        ForgeStep(
            "2",
            "Modelo objetivo",
            if (modelInfo.loaded) "$modelName · d=${modelInfo.nEmbd} · vocab=${modelInfo.vocabSize}" else "Sin modelo cargado",
        )
        if (!modelInfo.loaded) {
            TextButton(onClick = onOpenLibrary) {
                Text("Ir a Biblioteca para cargar un modelo .gguf", color = Cyan)
            }
        }

        OutlinedTextField(
            value = cartuchoName,
            onValueChange = { cartuchoName = it },
            label = { Text("Nombre del cartucho", color = TextMuted) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = darkTextFieldColors(),
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Border),
        ) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status, color = TextMuted, fontSize = 13.sp)
                if (isBuilding) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = Border)
                }
            }
        }

        Button(
            onClick = {
                if (modelPath == null || !modelInfo.loaded) {
                    status = "Primero carga un modelo .gguf en Biblioteca."
                    return@Button
                }
                if (documentText.isBlank()) {
                    status = "Selecciona un documento válido con texto."
                    return@Button
                }
                val safeName = cartuchoName.trim().ifEmpty { "cartucho" }.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                isBuilding = true
                status = "Compilando cartucho $safeName.engram en el dispositivo..."
                scope.launch {
                    val dir = File(CartridgeCatalog.engramRoot(context), "$safeName.engram").absolutePath
                    val ok = withContext(Dispatchers.IO) {
                        val built = EngramNative.nativeBuildCartridge(
                            documentText,
                            dir,
                            modelName,
                            modelInfo.nEmbd,
                            modelInfo.vocabSize,
                        )
                        if (built) {
                            FlashEngramFacts.writeFacts(dir, documentText)
                        }
                        built
                    }
                    isBuilding = false
                    if (ok) {
                        status = "Cartucho compilado y activado: $safeName.engram"
                        onCartuchoReady(dir, safeName)
                    } else {
                        status = "No se pudo compilar el cartucho (verifica que el texto tenga al menos 4 tokens y que el modelo esté cargado)."
                    }
                }
            },
            enabled = !isBuilding && modelInfo.loaded && documentText.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Cyan,
                contentColor = Obsidian,
                disabledContainerColor = Border,
                disabledContentColor = TextMuted,
            ),
        ) {
            Text(if (isBuilding) "Compilando..." else "Compilar Cartucho .engram", fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun ForgeStep(number: String, title: String, detail: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardSurface,
        border = BorderStroke(1.dp, Border),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.size(28.dp).clip(CircleShape).background(Cyan.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Text(number, color = Cyan, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Column {
                Text(title, color = TextMain, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(detail, color = TextMuted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
fun LibraryScreen(
    onBack: () -> Unit = {},
    downloadManager: ModelDownloadManager,
    localModels: List<LocalModelEntry>,
    localCartridges: List<LocalCartridgeEntry>,
    activeModelPath: String?,
    modelInfo: ModelInfoSnapshot,
    activeCartridgePath: String?,
    isLoadingModel: Boolean,
    isKyberosDismissed: Boolean,
    onDownloadAndActivate: (RecommendedModel) -> Unit,
    onActivateModel: (String, String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onImportLocalGguf: () -> Unit,
    onSearchHuggingFace: () -> Unit = {},
    onActivateCartridge: (LocalCartridgeEntry) -> Unit,
    onDeleteCartridge: (LocalCartridgeEntry) -> Unit,
    onImportEngramTree: (Uri) -> Unit,
    onRestoreKyberos: () -> Unit,
    onShareCartridge: (LocalCartridgeEntry) -> Unit,
    onOpenImageStudio: () -> Unit = {},
    deviceCaps: DeviceCapabilities,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showAddMenu by remember { mutableStateOf(false) }
    var localSdModels by remember { mutableStateOf(ImageGenManager.listLocalModels(context)) }
    var sdDownloadingId by remember { mutableStateOf<String?>(null) }
    var sdProgressLabel by remember { mutableStateOf("") }
    val engramPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) onImportEngramTree(uri)
    }

    val catalogFileNames = remember(downloadManager) { downloadManager.catalog.map { it.fileName }.toSet() }
    val customImportedModels = remember(localModels, catalogFileNames) {
        localModels.filter { File(it.path).name !in catalogFileNames }
    }

    BackHandler { onBack() }

    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 14.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "Regresar", tint = TextMain)
                }
                Text("Modelos de IA", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = TextMain)
            }
            Text(
                "Texto, imagen y multimodal guardados en tu dispositivo.",
                color = TextMuted,
                fontSize = 13.sp,
            )
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, Border),
            ) {
                Text(
                    text = "RAM libre: ${deviceCaps.availableRamMb}/${deviceCaps.totalRamMb} MB · Espacio libre: ${deviceCaps.freeStorageMb} MB",
                    color = Cyan,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
        }

        if (isLoadingModel) {
            item {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = Cyan, trackColor = Border)
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Modelos recomendados", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                TextButton(onClick = onImportLocalGguf) {
                    Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Importar .gguf", color = Cyan, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        items(downloadManager.catalog, key = { it.fileName }) { model ->
            val state by downloadManager.state(model).collectAsState()
            ModelCatalogCard(
                model = model,
                state = state,
                isActive = activeModelPath != null && File(activeModelPath).name == model.fileName,
                deviceCaps = deviceCaps,
                onDownload = { onDownloadAndActivate(model) },
                onUse = { path -> onActivateModel(path, model.name) },
                onDelete = {
                    val path = File(downloadManager.modelsDir(), model.fileName).absolutePath
                    onDeleteModel(path)
                },
                onCancel = { downloadManager.cancel(model) },
            )
        }

        if (customImportedModels.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text("Modelos importados localmente", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            items(customImportedModels, key = { it.path }) { entry ->
                val isActive = entry.path == activeModelPath
                val sizeMb = (entry.sizeBytes / (1024 * 1024)).toInt()
                val ramCheck = deviceCaps.assessModelRam(sizeMb)
                val ramColor = when (ramCheck.status) {
                    RamFitStatus.FITS -> Emerald
                    RamFitStatus.TIGHT -> Amber
                    RamFitStatus.TOO_LARGE -> ErrorRed
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(
                        1.dp,
                        when {
                            isActive -> Cyan
                            ramCheck.status == RamFitStatus.TOO_LARGE -> ErrorRed.copy(alpha = 0.7f)
                            ramCheck.status == RamFitStatus.TIGHT -> Amber.copy(alpha = 0.6f)
                            else -> Border
                        },
                    ),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(entry.name, color = TextMain, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                "$sizeMb MB · GGUF v${if (entry.ggufVersion > 0) entry.ggufVersion else "?"} · ${entry.tensorCount} tensores",
                                color = TextMuted,
                                fontSize = 12.sp,
                            )
                            Text(
                                text = when (ramCheck.status) {
                                    RamFitStatus.FITS -> "✓ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB)"
                                    RamFitStatus.TIGHT -> "⚠ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB)"
                                    RamFitStatus.TOO_LARGE -> "⚠ ${ramCheck.shortBadge} (~${ramCheck.estimatedRamMb} MB req.)"
                                },
                                color = ramColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (isActive) {
                            StatusBadge("Activo", Emerald)
                        } else {
                            Button(
                                onClick = { onActivateModel(entry.path, entry.name) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (ramCheck.status == RamFitStatus.TOO_LARGE) ErrorRed else Cyan,
                                    contentColor = Obsidian,
                                ),
                            ) { Text("Usar", fontWeight = FontWeight.Bold) }
                        }
                        IconButton(onClick = { onDeleteModel(entry.path) }) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = ErrorRed)
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Cartuchos .engram", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                TextButton(onClick = { engramPicker.launch(null) }) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Importar carpeta", color = Cyan, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        if (localCartridges.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, Border),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("No hay cartuchos instalados.", color = TextMuted, fontSize = 13.sp)
                        if (isKyberosDismissed) {
                            OutlinedButton(onClick = onRestoreKyberos, border = BorderStroke(1.dp, Cyan)) {
                                Icon(Icons.Rounded.Restore, contentDescription = null, tint = Cyan)
                                Spacer(Modifier.width(6.dp))
                                Text("Restaurar Kyberos Manual", color = Cyan)
                            }
                        }
                    }
                }
            }
        } else {
            items(localCartridges, key = { it.path }) { cart ->
                val isActive = cart.path == activeCartridgePath
                val compatible = !modelInfo.loaded || cart.hiddenSize == modelInfo.nEmbd
                val kb = (cart.sizeBytes / 1024).coerceAtLeast(1)
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = CardSurface,
                    border = BorderStroke(1.dp, if (isActive) Cyan else Border),
                ) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(cart.name, color = TextMain, fontWeight = FontWeight.Bold)
                                Text(
                                    "d=${cart.hiddenSize} · ${cart.numVectors} vectores · $kb KB",
                                    color = TextMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            if (compatible) {
                                StatusBadge(if (isActive) "Activo" else "Compatible", if (isActive) Emerald else Cyan)
                            } else {
                                StatusBadge("d=${cart.hiddenSize} != ${modelInfo.nEmbd}", Amber)
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!isActive) {
                                Button(
                                    onClick = { onActivateCartridge(cart) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                                ) { Text("Activar", fontWeight = FontWeight.Bold) }
                            }
                            OutlinedButton(
                                onClick = { onShareCartridge(cart) },
                                border = BorderStroke(1.dp, Border),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = null, tint = Cyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Compartir", color = TextMain, fontSize = 12.sp)
                            }
                            TextButton(onClick = { onDeleteCartridge(cart) }) {
                                Text("Eliminar", color = ErrorRed)
                            }
                        }
                    }
                }
            }

            if (isKyberosDismissed) {
                item {
                    OutlinedButton(
                        onClick = onRestoreKyberos,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, Border),
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, tint = Cyan)
                        Spacer(Modifier.width(6.dp))
                        Text("Restaurar Kyberos Manual", color = TextMain)
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Text("Modelos de imagen (offline)", color = TextMain, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        }

        items(ImageGenManager.CATALOG, key = { it.id }) { spec ->
            val downloaded = localSdModels.firstOrNull { it.name == spec.fileName }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = CardSurface,
                border = BorderStroke(1.dp, if (downloaded != null) Emerald.copy(alpha = 0.5f) else Border),
            ) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(spec.name, color = TextMain, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            Text(
                                if (downloaded != null) "Descargado · ~${spec.sizeMb} MB · Listo para crear imágenes"
                                else "~${spec.sizeMb} MB · Imagen offline (SD.cpp)",
                                color = if (downloaded != null) Emerald else TextMuted,
                                fontSize = 12.sp,
                            )
                        }
                        if (downloaded != null) {
                            StatusBadge("Listo", Emerald)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (sdDownloadingId == spec.id) {
                            Text(sdProgressLabel, color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        } else if (downloaded != null) {
                            Button(
                                onClick = onOpenImageStudio,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                            ) {
                                Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Abrir y generar", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    downloaded.delete()
                                    localSdModels = ImageGenManager.listLocalModels(context)
                                },
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Border),
                            ) {
                                Text("Eliminar", color = ErrorRed)
                            }
                        } else {
                            Button(
                                onClick = {
                                    sdDownloadingId = spec.id
                                    sdProgressLabel = "Descargando..."
                                    scope.launch {
                                        val res = ImageGenManager.downloadModel(context, spec) { pct, mb, totalMb ->
                                            sdProgressLabel = "$pct% · $mb / $totalMb MB"
                                        }
                                        sdDownloadingId = null
                                        if (res.isSuccess) {
                                            localSdModels = ImageGenManager.listLocalModels(context)
                                        }
                                    }
                                },
                                enabled = sdDownloadingId == null,
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Descargar", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }

    // Visible Floating Action Button (+) in bottom-right corner
    FloatingActionButton(
        onClick = { showAddMenu = true },
        containerColor = Cyan,
        contentColor = Obsidian,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(end = 18.dp, bottom = 18.dp),
    ) {
        Icon(Icons.Rounded.Add, contentDescription = "Importar o descargar modelo")
    }

    if (showAddMenu) {
        AlertDialog(
            onDismissRequest = { showAddMenu = false },
            containerColor = CardSurface,
            title = { Text("Agregar modelo", color = TextMain, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            showAddMenu = false
                            onSearchHuggingFace()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97757), contentColor = Obsidian),
                    ) {
                        HuggingFaceLogo(size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Buscar en Hugging Face", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            showAddMenu = false
                            onImportLocalGguf()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                    ) {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Importar archivo .gguf", fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            showAddMenu = false
                            onOpenImageStudio()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Border),
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, tint = TextMain, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Ir a Crear imagen", color = TextMain, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showAddMenu = false }) {
                    Text("Cerrar", color = TextMuted)
                }
            },
        )
    }
    }
}

@Composable
fun StatusBadge(text: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.5f)),
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
fun ModelCatalogCard(
    model: RecommendedModel,
    state: ModelDownloadState,
    isActive: Boolean,
    deviceCaps: DeviceCapabilities,
    onDownload: () -> Unit,
    onUse: (String) -> Unit,
    onDelete: () -> Unit,
    onCancel: () -> Unit,
) {
    val ramCheck = remember(model.sizeMb, deviceCaps) { deviceCaps.assessModelRam(model.sizeMb) }
    val ramColor = when (ramCheck.status) {
        RamFitStatus.FITS -> Emerald
        RamFitStatus.TIGHT -> Amber
        RamFitStatus.TOO_LARGE -> ErrorRed
    }
    var showRamWarnDialog by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = CardSurface,
        border = BorderStroke(
            1.dp,
            when {
                isActive -> Cyan
                ramCheck.status == RamFitStatus.TOO_LARGE -> ErrorRed.copy(alpha = 0.7f)
                ramCheck.status == RamFitStatus.TIGHT -> Amber.copy(alpha = 0.55f)
                else -> Border
            },
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(model.name, color = TextMain, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                        StatusBadge(
                            model.category,
                            when (model.category) {
                                "Sin censura" -> Color(0xFFF59E0B)
                                "Rápido" -> Emerald
                                else -> Cyan
                            },
                        )
                    }
                    Text(
                        "~${model.sizeMb} MB · Razonamiento: ${model.reasoningLevel}${if (model.supportsThinking) " (con <think>)" else ""}",
                        color = if (model.reasoningLevel == "Alto") Emerald else TextMuted,
                        fontSize = 11.sp,
                        fontWeight = if (model.reasoningLevel == "Alto") FontWeight.SemiBold else FontWeight.Normal,
                    )
                    Text(
                        text = when (ramCheck.status) {
                            RamFitStatus.FITS -> "✓ ${ramCheck.warningMessage}"
                            RamFitStatus.TIGHT -> "⚠ ${ramCheck.warningMessage}"
                            RamFitStatus.TOO_LARGE -> "⚠ ${ramCheck.warningMessage}"
                        },
                        color = ramColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp,
                    )
                    if (model.description.isNotBlank()) {
                        Text(
                            model.description,
                            color = TextMuted,
                            fontSize = 12.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
                if (state is ModelDownloadState.Loaded || state is ModelDownloadState.Downloaded) {
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Eliminar", tint = ErrorRed)
                    }
                }
            }

            when (val s = state) {
                is ModelDownloadState.NotDownloaded -> Button(
                    onClick = {
                        if (ramCheck.status == RamFitStatus.TOO_LARGE) showRamWarnDialog = true else onDownload()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (ramCheck.status == RamFitStatus.TOO_LARGE) ErrorRed else Cyan,
                        contentColor = Obsidian,
                    ),
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (ramCheck.status == RamFitStatus.TOO_LARGE) "Descargar (no cabe en RAM)" else "Descargar", fontWeight = FontWeight.Bold)
                }

                is ModelDownloadState.Downloading -> {
                    val mb = s.downloadedBytes / (1024 * 1024)
                    val totalMb = (s.totalBytes / (1024 * 1024)).coerceAtLeast(model.sizeMb.toLong())
                    LinearProgressIndicator(
                        progress = { s.percent / 100f },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = Cyan,
                        trackColor = Border,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${s.percent}% · $mb / $totalMb MB", color = TextMuted, fontSize = 12.sp)
                        TextButton(onClick = onCancel) { Text("Cancelar", color = ErrorRed) }
                    }
                }

                is ModelDownloadState.Downloaded -> {
                    if (isActive) {
                        StatusBadge("Activo en memoria", Emerald)
                    } else {
                        Button(
                            onClick = { onUse(s.path) },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                        ) { Text("Cargar modelo", fontWeight = FontWeight.Bold) }
                    }
                }

                is ModelDownloadState.Loaded -> StatusBadge("Activo en memoria", Emerald)

                is ModelDownloadState.Error -> {
                    Text(s.message, color = ErrorRed, fontSize = 12.sp)
                    Button(
                        onClick = onDownload,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian),
                    ) { Text("Reintentar", fontWeight = FontWeight.Bold) }
                }
            }
        }
    }

    if (showRamWarnDialog) {
        AlertDialog(
            onDismissRequest = { showRamWarnDialog = false },
            containerColor = CardSurface,
            title = { Text("Advertencia de RAM", color = ErrorRed, fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "${model.name} (~${model.sizeMb} MB) requiere aprox. ${ramCheck.estimatedRamMb} MB de RAM y tu dispositivo tiene ${ramCheck.availableRamMb} MB libres (${ramCheck.totalRamMb} MB totales).\n\nEs muy probable que Android cierre la app al cargarlo. ¿Quieres descargarlo de todas formas?",
                    color = TextMain,
                    fontSize = 13.sp,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRamWarnDialog = false
                        onDownload()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Obsidian),
                ) { Text("Descargar igual", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { showRamWarnDialog = false }) {
                    Text("Cancelar", color = TextMuted)
                }
            },
        )
    }
}

@Composable
fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan,
    unfocusedBorderColor = Border,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    cursorColor = Cyan,
)
