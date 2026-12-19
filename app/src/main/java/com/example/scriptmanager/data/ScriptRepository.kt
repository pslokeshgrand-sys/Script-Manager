package com.example.scriptmanager.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.util.Formatters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.UUID

class ScriptRepository(private val context: Context) {

    private val scriptsDir: File = File(context.filesDir, SCRIPTS_DIR_NAME).apply {
        if (!exists()) mkdirs()
    }
    private val metadataFile: File = File(context.filesDir, METADATA_FILE_NAME)

    private val _scripts = MutableStateFlow<List<ScriptItem>>(emptyList())
    val scripts: StateFlow<List<ScriptItem>> = _scripts.asStateFlow()

    init {
        _scripts.value = loadFromDisk()
    }

    fun getScriptById(id: String): ScriptItem? {
        return _scripts.value.firstOrNull { it.id == id }
    }

    fun getScriptFile(item: ScriptItem): File {
        return File(scriptsDir, item.storedFileName)
    }

    suspend fun importFromUri(uri: Uri): Result<ScriptItem> = withContext(Dispatchers.IO) {
        try {
            val rawDisplayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "script.sh"
            val mimeType = context.contentResolver.getType(uri)

            val rawBytes = context.contentResolver.openInputStream(uri)?.use { input ->
                val maxBytes = MAX_SCRIPT_SIZE_BYTES + 1
                val buffer = ByteArray(maxBytes)
                var totalRead = 0
                while (totalRead < maxBytes) {
                    val read = input.read(buffer, totalRead, maxBytes - totalRead)
                    if (read == -1) break
                    totalRead += read
                }
                if (totalRead > MAX_SCRIPT_SIZE_BYTES) {
                    return@withContext Result.failure(
                        IOException("File is too large (max ${Formatters.formatFileSize(MAX_SCRIPT_SIZE_BYTES.toLong())})")
                    )
                }
                buffer.copyOf(totalRead)
            } ?: return@withContext Result.failure(IOException("Unable to open selected file"))

            val normalizedContent = Formatters.normalizeLineEndings(String(rawBytes, StandardCharsets.UTF_8))
            val isShellMime = mimeType == "text/x-shellscript" ||
                mimeType == "application/x-sh" ||
                mimeType == "application/x-shellscript"
            val hasShebang = normalizedContent.startsWith("#!")
            if (!Formatters.isShellScriptName(rawDisplayName) && !isShellMime && !hasShebang) {
                return@withContext Result.failure(
                    IllegalArgumentException("Please select a valid .sh shell script file.")
                )
            }

            val displayName = Formatters.sanitizeFileName(rawDisplayName)
            val id = UUID.randomUUID().toString()
            val storedFileName = "${id}_$displayName"
            val targetFile = File(scriptsDir, storedFileName)

            val normalizedBytes = normalizedContent.toByteArray(StandardCharsets.UTF_8)
            targetFile.writeBytes(normalizedBytes)
            targetFile.setReadable(true, true)
            targetFile.setExecutable(true, true)

            val item = ScriptItem(
                id = id,
                displayName = displayName,
                storedFileName = storedFileName,
                sizeBytes = normalizedBytes.size.toLong(),
                lineCount = Formatters.countLines(normalizedContent),
                importedAtMillis = System.currentTimeMillis(),
                isTrusted = false,
                useRoot = false
            )

            updateAndPersist { list -> listOf(item) + list }
            Result.success(item)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun readScriptContent(item: ScriptItem): Result<String> = withContext(Dispatchers.IO) {
        try {
            val file = getScriptFile(item)
            if (!file.exists()) {
                return@withContext Result.failure(IOException("Script file not found"))
            }
            Result.success(file.readText(StandardCharsets.UTF_8))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun setTrusted(scriptId: String, trusted: Boolean) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(isTrusted = trusted) else it }
        }
    }

    suspend fun setUseRoot(scriptId: String, useRoot: Boolean) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(useRoot = useRoot) else it }
        }
    }

    suspend fun recordExecutionResult(
        scriptId: String,
        exitCode: Int,
        wasStopped: Boolean,
        runAtMillis: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map {
                if (it.id == scriptId) {
                    it.copy(
                        lastRunAtMillis = runAtMillis,
                        lastExitCode = exitCode,
                        wasStopped = wasStopped
                    )
                } else {
                    it
                }
            }
        }
    }

    suspend fun deleteScript(scriptId: String): Boolean = withContext(Dispatchers.IO) {
        val target = getScriptById(scriptId) ?: return@withContext false
        val file = getScriptFile(target)
        if (file.exists()) {
            file.delete()
        }
        updateAndPersist { list -> list.filterNot { it.id == scriptId } }
        true
    }

    @Synchronized
    private fun updateAndPersist(transform: (List<ScriptItem>) -> List<ScriptItem>) {
        val updated = transform(_scripts.value)
        _scripts.value = updated
        saveToDisk(updated)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun loadFromDisk(): List<ScriptItem> {
        if (!metadataFile.exists()) return emptyList()
        return try {
            val array = JSONArray(metadataFile.readText(StandardCharsets.UTF_8))
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val storedName = obj.getString("storedFileName")
                    val file = File(scriptsDir, storedName)
                    if (!file.exists()) continue
                    add(
                        ScriptItem(
                            id = obj.getString("id"),
                            displayName = obj.getString("displayName"),
                            storedFileName = storedName,
                            sizeBytes = obj.optLong("sizeBytes", file.length()),
                            lineCount = obj.optInt("lineCount", 0),
                            importedAtMillis = obj.optLong("importedAtMillis", file.lastModified()),
                            isTrusted = obj.optBoolean("isTrusted", false),
                            useRoot = obj.optBoolean("useRoot", false),
                            lastRunAtMillis = if (obj.has("lastRunAtMillis") && !obj.isNull("lastRunAtMillis")) {
                                obj.getLong("lastRunAtMillis")
                            } else {
                                null
                            },
                            lastExitCode = if (obj.has("lastExitCode") && !obj.isNull("lastExitCode")) {
                                obj.getInt("lastExitCode")
                            } else {
                                null
                            },
                            wasStopped = obj.optBoolean("wasStopped", false)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveToDisk(items: List<ScriptItem>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("displayName", item.displayName)
                    put("storedFileName", item.storedFileName)
                    put("sizeBytes", item.sizeBytes)
                    put("lineCount", item.lineCount)
                    put("importedAtMillis", item.importedAtMillis)
                    put("isTrusted", item.isTrusted)
                    put("useRoot", item.useRoot)
                    if (item.lastRunAtMillis != null) put("lastRunAtMillis", item.lastRunAtMillis)
                    if (item.lastExitCode != null) put("lastExitCode", item.lastExitCode)
                    put("wasStopped", item.wasStopped)
                }
            )
        }
        val tempFile = File(context.filesDir, "$METADATA_FILE_NAME.tmp")
        tempFile.writeText(array.toString(2), StandardCharsets.UTF_8)
        if (!tempFile.renameTo(metadataFile)) {
            metadataFile.writeText(array.toString(2), StandardCharsets.UTF_8)
            tempFile.delete()
        }
    }

    companion object {
        private const val SCRIPTS_DIR_NAME = "scripts"
        private const val METADATA_FILE_NAME = "scripts_metadata.json"
        private const val MAX_SCRIPT_SIZE_BYTES = 2 * 1024 * 1024 // 2 MB
    }
}
