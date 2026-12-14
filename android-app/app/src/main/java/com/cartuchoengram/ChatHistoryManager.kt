package com.cartuchoengram

import android.content.Context
import com.cartuchoengram.nativebridge.EngramNative
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class ChatMessage(val role: String, val text: String, val timestamp: Long)

data class ChatEntry(val id: String, val title: String, val modelPath: String?, val messages: List<ChatMessage>, val updatedAt: Long)

class ChatHistoryManager(private val context: Context) {
    private val historyDir = File(context.filesDir, "chats").apply { mkdirs() }

    fun listChats(): List<ChatEntry> {
        return historyDir.listFiles()
            ?.filter { it.extension == "json" }
            ?.mapNotNull { loadChat(it.nameWithoutExtension) }
            ?.sortedByDescending { it.updatedAt } ?: emptyList()
    }

    fun loadChat(id: String): ChatEntry? {
        val file = File(historyDir, "$id.json")
        if (!file.exists()) return null
        return try {
            val json = JSONObject(file.readText())
            val jsonArray = json.getJSONArray("messages")
            val messages = (0 until jsonArray.length()).map { i ->
                val o = jsonArray.getJSONObject(i)
                ChatMessage(o.getString("role"), o.getString("text"), o.getLong("ts"))
            }
            ChatEntry(
                id = json.getString("id"),
                title = json.getString("title"),
                modelPath = json.optString("model_path", null).takeIf { it.isNotEmpty() },
                messages = messages,
                updatedAt = json.getLong("updatedAt")
            )
        } catch (_: Exception) { null }
    }

    suspend fun saveChat(entry: ChatEntry) = withContext(Dispatchers.IO) {
        val file = File(historyDir, "${entry.id}.json")
        val json = JSONObject().apply {
            put("id", entry.id)
            put("title", entry.title)
            put("model_path", entry.modelPath ?: JSONObject.NULL)
            val arr = JSONArray()
            entry.messages.forEach { m ->
                arr.put(JSONObject(mapOf("role" to m.role, "text" to m.text, "ts" to m.timestamp)))
            }
            put("messages", arr)
            put("updatedAt", entry.updatedAt)
        }
        file.writeText(json.toString(2))
    }

    fun deleteChat(id: String) {
        File(historyDir, "$id.json").delete()
    }

    fun newChatId(): String = System.currentTimeMillis().toString()
}