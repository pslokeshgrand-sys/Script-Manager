package com.example.scriptmanager.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.util.AppPreferences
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

            val item = persistNewScript(
                rawName = rawDisplayName,
                content = normalizedContent,
                category = ScriptItem.DEFAULT_CATEGORY,
                description = "",
                useRoot = false,
                isTrusted = false
            )
            Result.success(item)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun createScript(
        rawName: String,
        rawContent: String,
        category: String = ScriptItem.DEFAULT_CATEGORY,
        description: String = "",
        useRoot: Boolean = false
    ): Result<ScriptItem> = withContext(Dispatchers.IO) {
        try {
            val normalizedContent = Formatters.normalizeLineEndings(rawContent)
            val bytes = normalizedContent.toByteArray(StandardCharsets.UTF_8)
            if (bytes.size > MAX_SCRIPT_SIZE_BYTES) {
                return@withContext Result.failure(
                    IOException("Script is too large (max ${Formatters.formatFileSize(MAX_SCRIPT_SIZE_BYTES.toLong())})")
                )
            }
            val item = persistNewScript(
                rawName = rawName,
                content = normalizedContent,
                category = category.ifBlank { ScriptItem.DEFAULT_CATEGORY },
                description = description.trim(),
                useRoot = useRoot,
                isTrusted = false
            )
            Result.success(item)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun persistNewScript(
        rawName: String,
        content: String,
        category: String,
        description: String,
        useRoot: Boolean,
        isTrusted: Boolean
    ): ScriptItem {
        val displayName = Formatters.sanitizeFileName(rawName)
        val id = UUID.randomUUID().toString()
        val storedFileName = "${id}_$displayName"
        val targetFile = File(scriptsDir, storedFileName)

        val normalizedBytes = content.toByteArray(StandardCharsets.UTF_8)
        targetFile.writeBytes(normalizedBytes)
        val defaultPerm = AppPreferences.getDefaultPermission(context)
        applyFilePermissionBits(targetFile, defaultPerm)

        val sha256 = Formatters.sha256Hex(normalizedBytes)
        val riskLevel = ScriptAnalyzer.analyze(content).level

        val item = ScriptItem(
            id = id,
            displayName = displayName,
            storedFileName = storedFileName,
            sizeBytes = normalizedBytes.size.toLong(),
            lineCount = Formatters.countLines(content),
            importedAtMillis = System.currentTimeMillis(),
            isTrusted = isTrusted,
            useRoot = useRoot,
            description = description,
            category = category,
            sha256 = sha256,
            riskLevel = riskLevel,
            permissionMode = defaultPerm,
            mountMaster = AppPreferences.isDefaultMountMaster(context),
            timeoutSeconds = AppPreferences.getDefaultTimeoutSeconds(context)
        )

        updateAndPersist { list -> listOf(item) + list }
        return item
    }

    suspend fun updateScript(
        scriptId: String,
        rawName: String,
        rawContent: String,
        category: String,
        description: String
    ): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val current = getScriptById(scriptId)
                ?: return@withContext Result.failure(IOException("Script not found"))

            val normalizedContent = Formatters.normalizeLineEndings(rawContent)
            val normalizedBytes = normalizedContent.toByteArray(StandardCharsets.UTF_8)
            if (normalizedBytes.size > MAX_SCRIPT_SIZE_BYTES) {
                return@withContext Result.failure(
                    IOException("Script is too large (max ${Formatters.formatFileSize(MAX_SCRIPT_SIZE_BYTES.toLong())})")
                )
            }

            val file = getScriptFile(current)
            file.writeBytes(normalizedBytes)
            applyFilePermissionBits(file, current.permissionMode)

            val newHash = Formatters.sha256Hex(normalizedBytes)
            val contentChanged = current.sha256.isNotEmpty() && current.sha256 != newHash
            val riskLevel = ScriptAnalyzer.analyze(normalizedContent).level
            val cleanName = Formatters.sanitizeFileName(rawName)

            updateAndPersist { list ->
                list.map { item ->
                    if (item.id == scriptId) {
                        item.copy(
                            displayName = cleanName,
                            sizeBytes = normalizedBytes.size.toLong(),
                            lineCount = Formatters.countLines(normalizedContent),
                            category = category.ifBlank { ScriptItem.DEFAULT_CATEGORY },
                            description = description.trim(),
                            sha256 = newHash,
                            riskLevel = riskLevel,
                            isTrusted = if (contentChanged) false else item.isTrusted,
                            integrityMismatch = false
                        )
                    } else {
                        item
                    }
                }
            }
            Result.success(contentChanged)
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
            val bytes = file.readBytes()
            val text = String(bytes, StandardCharsets.UTF_8)
            val actualHash = Formatters.sha256Hex(bytes)
            val risk = ScriptAnalyzer.analyze(text).level

            if (item.sha256.isEmpty()) {
                // Backfill hash for scripts imported before v2.0
                updateAndPersist { list ->
                    list.map {
                        if (it.id == item.id) {
                            it.copy(sha256 = actualHash, riskLevel = risk, integrityMismatch = false)
                        } else {
                            it
                        }
                    }
                }
            } else if (actualHash != item.sha256) {
                // File modified outside the app — revoke trust immediately
                updateAndPersist { list ->
                    list.map {
                        if (it.id == item.id) {
                            it.copy(
                                isTrusted = false,
                                integrityMismatch = true,
                                riskLevel = risk
                            )
                        } else {
                            it
                        }
                    }
                }
            } else if (item.riskLevel != risk || item.integrityMismatch) {
                updateAndPersist { list ->
                    list.map {
                        if (it.id == item.id) {
                            it.copy(riskLevel = risk, integrityMismatch = false)
                        } else {
                            it
                        }
                    }
                }
            }

            Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun acceptIntegrityHash(scriptId: String) = withContext(Dispatchers.IO) {
        val item = getScriptById(scriptId) ?: return@withContext
        val file = getScriptFile(item)
        if (!file.exists()) return@withContext
        val bytes = file.readBytes()
        val text = String(bytes, StandardCharsets.UTF_8)
        val newHash = Formatters.sha256Hex(bytes)
        val risk = ScriptAnalyzer.analyze(text).level
        updateAndPersist { list ->
            list.map {
                if (it.id == scriptId) {
                    it.copy(
                        sha256 = newHash,
                        sizeBytes = bytes.size.toLong(),
                        lineCount = Formatters.countLines(text),
                        riskLevel = risk,
                        integrityMismatch = false
                    )
                } else {
                    it
                }
            }
        }
    }

    suspend fun verifyIntegrityBeforeRun(scriptId: String): Boolean = withContext(Dispatchers.IO) {
        val item = getScriptById(scriptId) ?: return@withContext false
        val file = getScriptFile(item)
        if (!file.exists()) return@withContext false
        if (item.sha256.isEmpty()) return@withContext true
        val actualHash = Formatters.sha256Hex(file.readBytes())
        if (actualHash != item.sha256) {
            updateAndPersist { list ->
                list.map {
                    if (it.id == scriptId) {
                        it.copy(isTrusted = false, integrityMismatch = true)
                    } else {
                        it
                    }
                }
            }
            false
        } else {
            true
        }
    }

    suspend fun setTrusted(scriptId: String, trusted: Boolean) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map {
                if (it.id == scriptId) {
                    it.copy(isTrusted = trusted)
                } else {
                    it
                }
            }
        }
    }

    suspend fun setUseRoot(scriptId: String, useRoot: Boolean) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(useRoot = useRoot) else it }
        }
    }

    suspend fun setPinned(scriptId: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(isPinned = pinned) else it }
        }
    }

    suspend fun setPermissionMode(scriptId: String, mode: String) = withContext(Dispatchers.IO) {
        val cleanMode = RootCommandManager.sanitizePermissionMode(mode) ?: AppPreferences.PERMISSION_700
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(permissionMode = cleanMode) else it }
        }
    }

    suspend fun setDeployedPath(scriptId: String, path: String?) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map { if (it.id == scriptId) it.copy(deployedPath = path?.takeIf { p -> p.isNotBlank() }) else it }
        }
    }

    private fun applyFilePermissionBits(file: File, mode: String) {
        val clean = RootCommandManager.sanitizePermissionMode(mode) ?: AppPreferences.PERMISSION_700
        val u = clean[0].digitToInt()
        val g = clean[1].digitToInt()
        val o = clean[2].digitToInt()
        val otherRead = (g and 4) != 0 || (o and 4) != 0
        val otherWrite = (g and 2) != 0 || (o and 2) != 0
        val otherExec = (g and 1) != 0 || (o and 1) != 0
        file.setReadable((u and 4) != 0, !otherRead)
        file.setWritable((u and 2) != 0, !otherWrite)
        file.setExecutable((u and 1) != 0, !otherExec)
    }

    suspend fun updateExecutionOptions(
        scriptId: String,
        mountMaster: Boolean,
        defaultArgs: String,
        envVars: String,
        workingDir: String,
        timeoutSeconds: Int
    ) = withContext(Dispatchers.IO) {
        updateAndPersist { list ->
            list.map {
                if (it.id == scriptId) {
                    it.copy(
                        mountMaster = mountMaster,
                        defaultArgs = defaultArgs.trim(),
                        envVars = envVars.trim(),
                        workingDir = workingDir.trim(),
                        timeoutSeconds = timeoutSeconds.coerceIn(0, MAX_TIMEOUT_SECONDS)
                    )
                } else {
                    it
                }
            }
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
                        wasStopped = wasStopped,
                        runCount = it.runCount + 1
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

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject().apply {
            put("version", BACKUP_VERSION)
            put("exportedAtMillis", System.currentTimeMillis())
            val array = JSONArray()
            _scripts.value.forEach { item ->
                val file = getScriptFile(item)
                if (!file.exists()) return@forEach
                val content = file.readText(StandardCharsets.UTF_8)
                array.put(
                    JSONObject().apply {
                        put("displayName", item.displayName)
                        put("description", item.description)
                        put("category", item.category)
                        put("useRoot", item.useRoot)
                        put("isPinned", item.isPinned)
                        put("mountMaster", item.mountMaster)
                        put("defaultArgs", item.defaultArgs)
                        put("envVars", item.envVars)
                        put("workingDir", item.workingDir)
                        put("timeoutSeconds", item.timeoutSeconds)
                        put("permissionMode", item.permissionMode)
                        put("content", content)
                    }
                )
            }
            put("scripts", array)
        }
        root.toString(2)
    }

    suspend fun importBackupJson(jsonText: String): Result<Int> = withContext(Dispatchers.IO) {
        try {
            val root = JSONObject(jsonText)
            val array = root.getJSONArray("scripts")
            var importedCount = 0

            val newItems = mutableListOf<ScriptItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val rawName = obj.optString("displayName", "script_$i.sh")
                val rawContent = obj.optString("content", "")
                val normalizedContent = Formatters.normalizeLineEndings(rawContent)
                val bytes = normalizedContent.toByteArray(StandardCharsets.UTF_8)
                if (bytes.size > MAX_SCRIPT_SIZE_BYTES) continue

                val displayName = Formatters.sanitizeFileName(rawName)
                val id = UUID.randomUUID().toString()
                val storedFileName = "${id}_$displayName"
                val targetFile = File(scriptsDir, storedFileName)
                targetFile.writeBytes(bytes)
                targetFile.setReadable(true, true)
                targetFile.setExecutable(true, true)

                val sha256 = Formatters.sha256Hex(bytes)
                val riskLevel = ScriptAnalyzer.analyze(normalizedContent).level

                // Always import restored scripts as untrusted for safety
                newItems.add(
                    ScriptItem(
                        id = id,
                        displayName = displayName,
                        storedFileName = storedFileName,
                        sizeBytes = bytes.size.toLong(),
                        lineCount = Formatters.countLines(normalizedContent),
                        importedAtMillis = System.currentTimeMillis(),
                        isTrusted = false,
                        useRoot = obj.optBoolean("useRoot", false),
                        description = obj.optString("description", ""),
                        category = obj.optString("category", ScriptItem.DEFAULT_CATEGORY)
                            .ifBlank { ScriptItem.DEFAULT_CATEGORY },
                        isPinned = obj.optBoolean("isPinned", false),
                        sha256 = sha256,
                        mountMaster = obj.optBoolean("mountMaster", false),
                        defaultArgs = obj.optString("defaultArgs", ""),
                        envVars = obj.optString("envVars", ""),
                        workingDir = obj.optString("workingDir", ""),
                        timeoutSeconds = obj.optInt("timeoutSeconds", 0).coerceIn(0, MAX_TIMEOUT_SECONDS),
                        riskLevel = riskLevel,
                        permissionMode = RootCommandManager.sanitizePermissionMode(
                            obj.optString("permissionMode", AppPreferences.getDefaultPermission(context))
                        ) ?: AppPreferences.PERMISSION_700
                    )
                )
                importedCount++
            }

            if (newItems.isNotEmpty()) {
                updateAndPersist { list -> newItems + list }
            }
            Result.success(importedCount)
        } catch (e: Exception) {
            Result.failure(e)
        }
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
                    val riskStr = obj.optString("riskLevel", RiskLevel.LOW.name)
                    val riskLevel = runCatching { RiskLevel.valueOf(riskStr) }.getOrDefault(RiskLevel.LOW)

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
                            wasStopped = obj.optBoolean("wasStopped", false),
                            description = obj.optString("description", ""),
                            category = obj.optString("category", ScriptItem.DEFAULT_CATEGORY)
                                .ifBlank { ScriptItem.DEFAULT_CATEGORY },
                            isPinned = obj.optBoolean("isPinned", false),
                            sha256 = obj.optString("sha256", ""),
                            mountMaster = obj.optBoolean("mountMaster", false),
                            defaultArgs = obj.optString("defaultArgs", ""),
                            envVars = obj.optString("envVars", ""),
                            workingDir = obj.optString("workingDir", ""),
                            timeoutSeconds = obj.optInt("timeoutSeconds", 0),
                            riskLevel = riskLevel,
                            runCount = obj.optInt("runCount", 0),
                            integrityMismatch = obj.optBoolean("integrityMismatch", false),
                            permissionMode = RootCommandManager.sanitizePermissionMode(
                                obj.optString("permissionMode", AppPreferences.PERMISSION_700)
                            ) ?: AppPreferences.PERMISSION_700,
                            deployedPath = if (obj.has("deployedPath") && !obj.isNull("deployedPath")) {
                                obj.getString("deployedPath").takeIf { it.isNotBlank() }
                            } else {
                                null
                            }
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
                    put("description", item.description)
                    put("category", item.category)
                    put("isPinned", item.isPinned)
                    put("sha256", item.sha256)
                    put("mountMaster", item.mountMaster)
                    put("defaultArgs", item.defaultArgs)
                    put("envVars", item.envVars)
                    put("workingDir", item.workingDir)
                    put("timeoutSeconds", item.timeoutSeconds)
                    put("riskLevel", item.riskLevel.name)
                    put("runCount", item.runCount)
                    put("integrityMismatch", item.integrityMismatch)
                    put("permissionMode", item.permissionMode)
                    if (item.deployedPath != null) put("deployedPath", item.deployedPath)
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
        private const val MAX_TIMEOUT_SECONDS = 3600
        private const val BACKUP_VERSION = 2
    }
}
