package com.example.scriptmanager

import com.example.scriptmanager.data.model.RiskLevel
import com.example.scriptmanager.data.model.ScriptItem
import com.example.scriptmanager.ui.state.ScriptFilter
import com.example.scriptmanager.ui.state.ScriptSort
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
            isTrusted = true,
            category = "Backup",
            description = "Copies user files",
            riskLevel = RiskLevel.LOW
        ),
        ScriptItem(
            id = "2",
            displayName = "clean_cache.sh",
            storedFileName = "2_clean_cache.sh",
            sizeBytes = 200L,
            lineCount = 12,
            importedAtMillis = 2L,
            isTrusted = false,
            isPinned = true,
            category = "Cleanup",
            riskLevel = RiskLevel.MEDIUM
        ),
        ScriptItem(
            id = "3",
            displayName = "backup_root.sh",
            storedFileName = "3_backup_root.sh",
            sizeBytes = 300L,
            lineCount = 20,
            importedAtMillis = 3L,
            isTrusted = false,
            useRoot = true,
            category = "System",
            riskLevel = RiskLevel.HIGH
        )
    )

    @Test
    fun filterScripts_returnsAllWithPinnedFirst() {
        val result = MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.ALL)
        assertEquals(listOf("2", "3", "1"), result.map { it.id })
    }

    @Test
    fun filterScripts_filtersByTrustPinnedAndRoot() {
        assertEquals(listOf("1"), MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.TRUSTED).map { it.id })
        assertEquals(listOf("2", "3"), MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.UNTRUSTED).map { it.id })
        assertEquals(listOf("2"), MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.PINNED).map { it.id })
        assertEquals(listOf("3"), MainViewModel.filterScripts(sampleScripts, "", ScriptFilter.ROOT).map { it.id })
    }

    @Test
    fun filterScripts_searchesNameCategoryAndDescription() {
        assertEquals(listOf("3"), MainViewModel.filterScripts(sampleScripts, "backup", ScriptFilter.UNTRUSTED).map { it.id })
        assertEquals(listOf("1"), MainViewModel.filterScripts(sampleScripts, "copies", ScriptFilter.ALL).map { it.id })
        assertEquals(listOf("2"), MainViewModel.filterScripts(sampleScripts, "cleanup", ScriptFilter.ALL).map { it.id })
    }

    @Test
    fun filterAndSortScripts_sortsByRiskAndName() {
        val byRisk = MainViewModel.filterAndSortScripts(sampleScripts, "", ScriptFilter.ALL, ScriptSort.RISK)
        assertEquals(listOf("2", "3", "1"), byRisk.map { it.id })

        val byName = MainViewModel.filterAndSortScripts(sampleScripts, "", ScriptFilter.ALL, ScriptSort.NAME)
        assertEquals(listOf("2", "1", "3"), byName.map { it.id })
    }
}
