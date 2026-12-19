package com.example.scriptmanager.data

import android.content.Context
import com.example.scriptmanager.data.model.ExecutionRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.charset.StandardCharsets

class ExecutionHistoryRepository(private val context: Context) {

    private val historyFile: File = File(context.filesDir, HISTORY_FILE_NAME)

    private val _records = MutableStateFlow<List<ExecutionRecord>>(emptyList())
    val records: StateFlow<List<ExecutionRecord>> = _records.asStateFlow()

    init {
        _records.value = loadFromDisk()
    }

    suspend fun addRecord(record: ExecutionRecord) = withContext(Dispatchers.IO) {
        val trimmed = record.copy(
            logPreview = if (record.logPreview.length > MAX_LOG_PREVIEW_CHARS) {
                record.logPreview.take(MAX_LOG_PREVIEW_CHARS) + "\n… [log truncated in history]"
            } else {
                record.logPreview
            }
        )
        updateAndPersist { list ->
            (listOf(trimmed) + list).take(MAX_RECORDS)
        }
    }

    suspend fun clearForScript(scriptId: String) = withContext(Dispatchers.IO) {
        updateAndPersist { list -> list.filterNot { it.scriptId == scriptId } }
    }

    suspend fun clearAll() = withContext(Dispatchers.IO) {
        updateAndPersist { emptyList() }
    }

    @Synchronized
    private fun updateAndPersist(transform: (List<ExecutionRecord>) -> List<ExecutionRecord>) {
        val updated = transform(_records.value)
        _records.value = updated
        saveToDisk(updated)
    }

    private fun loadFromDisk(): List<ExecutionRecord> {
        if (!historyFile.exists()) return emptyList()
        return try {
            val array = JSONArray(historyFile.readText(StandardCharsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        ExecutionRecord(
                            id = obj.getString("id"),
                            scriptId = obj.getString("scriptId"),
                            scriptName = obj.optString("scriptName", "script.sh"),
                            startedAtMillis = obj.optLong("startedAtMillis", 0L),
                            durationMillis = obj.optLong("durationMillis", 0L),
                            exitCode = obj.optInt("exitCode", -1),
                            asRoot = obj.optBoolean("asRoot", false),
                            wasStopped = obj.optBoolean("wasStopped", false),
                            timedOut = obj.optBoolean("timedOut", false),
                            args = obj.optString("args", ""),
                            logPreview = obj.optString("logPreview", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveToDisk(items: List<ExecutionRecord>) {
        val array = JSONArray()
        items.forEach { r ->
            array.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("scriptId", r.scriptId)
                    put("scriptName", r.scriptName)
                    put("startedAtMillis", r.startedAtMillis)
                    put("durationMillis", r.durationMillis)
                    put("exitCode", r.exitCode)
                    put("asRoot", r.asRoot)
                    put("wasStopped", r.wasStopped)
                    put("timedOut", r.timedOut)
                    put("args", r.args)
                    put("logPreview", r.logPreview)
                }
            )
        }
        val tempFile = File(context.filesDir, "$HISTORY_FILE_NAME.tmp")
        tempFile.writeText(array.toString(), StandardCharsets.UTF_8)
        if (!tempFile.renameTo(historyFile)) {
            historyFile.writeText(array.toString(), StandardCharsets.UTF_8)
            tempFile.delete()
        }
    }

    companion object {
        private const val HISTORY_FILE_NAME = "execution_history.json"
        private const val MAX_RECORDS = 100
        private const val MAX_LOG_PREVIEW_CHARS = 8_000
    }
}
