package com.example.scriptmanager

import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.ui.state.ScriptFilter
import com.example.scriptmanager.viewmodel.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Test

class MainViewModelFilterTest {

    private val sampleScripts = listOf(
        ScriptItem(
            id = "1",
            displayName = "backup_data.sh",
            storedFileName = "1_backup_data.sh",
            sizeBytes = 100L,
            lineCount = 5,
            importedAtMillis = 1L,
            isTrusted = true
        ),
        ScriptItem(
            id = "2",
            displayName = "clean_cache.sh",
            storedFileName = "2_clean_cache.sh",
            sizeBytes = 200L,
            lineCount = 12,
            importedAtMillis = 2L,
            isTrusted = false
        ),
        ScriptItem(
            id = "3",
            displayName = "backup_root.sh",
            storedFileName = "3_backup_root.sh",
            sizeBytes = 300L,
            lineCount = 20,
            importedAtMillis = 3L,
            isTrusted = false,
            useRoot = true
        )
    )

    @Test
    fun filterScripts_returnsAllWhenNoFilter() {
        val result = MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.ALL)
        assertEquals(3, result.size)
    }

    @Test
    fun filterScripts_filtersByTrustState() {
        val trusted = MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.TRUSTED)
        val untrusted = MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.UNTRUSTED)

        assertEquals(listOf("1"), trusted.map { it.id })
        assertEquals(listOf("2", "3"), untrusted.map { it.id })
    }

    @Test
    fun filterScripts_combinesQueryAndFilter() {
        val result = MainViewModel.filterScripts(sampleScripts, "backup", ScriptFilter.UNTRUSTED)
        assertEquals(listOf("3"), result.map { it.id })
    }
}
