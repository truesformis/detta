package com.detta.app.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class HistoryItem(
    val id: Long,
    val text: String,
    val timestamp: Long,
    val modelName: String,
    val durationMs: Long,
    val language: String? = null,
)

/**
 * Cronologia delle trascrizioni: resta solo sul telefono, in un file JSON
 * nella cartella privata dell'app (come Handy, che salva in locale).
 */
object HistoryStore {
    private const val FILE_NAME = "history.json"
    private const val MAX_ITEMS = 200

    private lateinit var file: File
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _items = MutableStateFlow<List<HistoryItem>>(emptyList())
    val items: StateFlow<List<HistoryItem>> = _items.asStateFlow()

    fun init(context: Context) {
        file = File(context.applicationContext.filesDir, FILE_NAME)
        scope.launch {
            _items.value = readFromDisk()
        }
    }

    fun add(item: HistoryItem) {
        val current = _items.value
        val nextId = maxOf(System.currentTimeMillis(), (current.firstOrNull()?.id ?: 0L) + 1L)
        val list = (listOf(item.copy(id = nextId)) + current).take(MAX_ITEMS)
        _items.value = list
        scope.launch { persist(list) }
    }

    fun delete(id: Long) {
        val list = _items.value.filterNot { it.id == id }
        _items.value = list
        scope.launch { persist(list) }
    }

    fun clear() {
        _items.value = emptyList()
        scope.launch { persist(emptyList()) }
    }

    private fun readFromDisk(): List<HistoryItem> {
        if (!::file.isInitialized || !file.isFile) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val o = array.optJSONObject(i) ?: continue
                    val text = o.optString("text")
                    if (text.isBlank()) continue
                    add(
                        HistoryItem(
                            id = o.optLong("id", i.toLong()),
                            text = text,
                            timestamp = o.optLong("timestamp", 0L),
                            modelName = o.optString("modelName", ""),
                            durationMs = o.optLong("durationMs", 0L),
                            language = o.optString("language").takeIf { it.isNotBlank() && it != "null" },
                        ),
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persist(list: List<HistoryItem>) {
        if (!::file.isInitialized) return
        try {
            val array = JSONArray()
            for (item in list) {
                array.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("text", item.text)
                        .put("timestamp", item.timestamp)
                        .put("modelName", item.modelName)
                        .put("durationMs", item.durationMs)
                        .put("language", item.language ?: JSONObject.NULL),
                )
            }
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeText(array.toString())
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(array.toString())
                tmp.delete()
            }
        } catch (_: Exception) {
        }
    }
}
