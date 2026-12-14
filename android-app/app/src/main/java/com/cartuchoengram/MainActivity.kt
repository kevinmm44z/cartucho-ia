package com.cartuchoengram

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
        setContent { CartuchoEngramApp() }
    }
}

@Composable
fun CartuchoEngramApp() {
    var tab by remember { mutableStateOf(0) }
    var cartridgeEnabled by remember { mutableStateOf(true) }
    var modelName by remember { mutableStateOf("Qwen-0.5B") }
    var cartridgeName by remember { mutableStateOf("Manual") }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Cyan,
        background = Obsidian,
        surface = Surface,
        onBackground = TextMain,
        onSurface = TextMain
    )) {
        Scaffold(
            containerColor = Obsidian,
            bottomBar = {
                NavigationBar(containerColor = Surface) {
                    listOf("Chat", "Forja", "Biblioteca").forEachIndexed { i, label ->
                        NavigationBarItem(
                            selected = tab == i,
                            onClick = { tab = i },
                            icon = { Text(listOf("C", "F", "B")[i], fontWeight = FontWeight.Bold, fontSize = 12.sp) },
                            label = { Text(label, fontSize = 12.sp) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedTextColor = Cyan,
                                selectedIconColor = Cyan,
                                indicatorColor = Border,
                                unselectedTextColor = TextMuted
                            )
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.padding(padding).fillMaxSize().background(Obsidian)) {
                when (tab) {
                    0 -> ChatScreen(modelName, cartridgeName, cartridgeEnabled) { cartridgeEnabled = it }
                    1 -> ForgeScreen()
                    else -> LibraryScreen()
                }
            }
        }
    }
}

@Composable
fun ChatScreen(modelName: String, cartridgeName: String, enabled: Boolean, onEnabled: (Boolean) -> Unit) {
    var message by remember { mutableStateOf("") }
    val messages = remember { mutableStateListOf("Bienvenido a CARTUCHO-ENGRAM") }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("Modelo: $modelName")
            Pill("Cartucho: $cartridgeName")
            Spacer(Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = onEnabled)
        }
        Text(
            if (enabled) "mmap 2.3 MiB · 11 hits · g_t 0.86" else "Cartucho OFF · inferencia base",
            color = if (enabled) Cyan else TextMuted,
            fontSize = 12.sp,
            modifier = Modifier.padding(vertical = 8.dp)
        )
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(messages) { text -> MessageBubble(text, enabled) }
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
            Button(onClick = {
                if (message.isNotBlank()) {
                    messages += message
                    message = ""
                }
            }, colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) {
                Text("Enviar")
            }
        }
    }
}

@Composable
fun MessageBubble(text: String, enabled: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, Border)
        ) {
            Column(Modifier.padding(14.dp)) {
                Text(text, color = TextMain, fontSize = 15.sp)
                if (enabled) Text("⚡ memoria Flash", color = Cyan, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

@Composable
fun ForgeScreen() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Forja", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        ForgeStep("1", "Seleccionar documento", "PDF, Markdown o texto")
        ForgeStep("2", "Modelo objetivo", "Selecciona un archivo .gguf")
        ForgeStep("3", "Nombre del cartucho", "manual-nucleo.engram")
        Button(onClick = {}, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Cyan, contentColor = Obsidian)) {
            Text("Compilar Cartucho .engram")
        }
    }
}

@Composable
fun ForgeStep(number: String, title: String, detail: String) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface, border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(number, color = Cyan, fontWeight = FontWeight.Bold)
            Column { Text(title, color = TextMain, fontWeight = FontWeight.Bold); Text(detail, color = TextMuted, fontSize = 13.sp) }
        }
    }
}

@Composable
fun LibraryScreen() {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Biblioteca", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = TextMain)
        Text("Modelos .gguf", color = TextMain, fontWeight = FontWeight.Bold)
        LibraryCard("Qwen-0.5B", "d=896 · 0.5B", true)
        Text("Cartuchos .engram", color = TextMain, fontWeight = FontWeight.Bold)
        LibraryCard("Manual Kyberos", "663 vectores · 2.34 MiB", true)
    }
}

@Composable
fun LibraryCard(title: String, detail: String, compatible: Boolean) {
    Surface(shape = RoundedCornerShape(14.dp), color = Surface, border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Column { Text(title, color = TextMain, fontWeight = FontWeight.Bold); Text(detail, color = TextMuted, fontSize = 13.sp) }
            Text(if (compatible) "Compatible" else "Incompatible", color = if (compatible) Cyan else Error, fontSize = 12.sp)
        }
    }
}

@Composable
fun Pill(text: String) {
    Surface(shape = RoundedCornerShape(50), color = Surface, border = androidx.compose.foundation.BorderStroke(1.dp, Border)) {
        Text(text, color = TextMain, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp))
    }
}

@Composable
fun darkTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Cyan,
    unfocusedBorderColor = Border,
    focusedTextColor = TextMain,
    unfocusedTextColor = TextMain,
    cursorColor = Cyan
)
