package com.arista.vpn.ui.userasset

import android.app.Application
import com.arista.vpn.AppConfig
import com.arista.vpn.dto.entities.AssetUrlCache
import com.arista.vpn.dto.entities.AssetUrlItem
import com.arista.vpn.vm.UserAssetViewModel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import java.io.File
import java.nio.file.Files

class UserAssetViewModelTest {
    private val viewModel = UserAssetViewModel(mock(Application::class.java))

    @Test
    fun builtInIdentitySurvivesReloadAndSourceChange() {
        val first = viewModel.buildAssetList(null, "first/source")
        val reloaded = viewModel.buildAssetList(emptyList(), "second/source")

        assertEquals(3, first.size)
        assertEquals(first.size, first.map { it.guid }.distinct().size)
        assertEquals(first.map { it.guid }, reloaded.map { it.guid })
        assertTrue(reloaded.all { it.assetUrl.locked == true })
        assertEquals(
            AppConfig.GEOIP_ONLY_CN_PRIVATE_URL,
            reloaded.single { it.assetUrl.remarks == AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT }.assetUrl.url,
        )
    }

    @Test
    fun savedAssetKeepsItsIdentityAndReplacesMatchingBuiltIn() {
        val saved = AssetUrlCache("saved-guid", AssetUrlItem(AppConfig.GEOSITE_DAT, "https://example.invalid/geosite.dat"))
        val custom = AssetUrlCache("custom-guid", AssetUrlItem("custom.dat", "file"))
        val builtIns = viewModel.buildAssetList(emptyList(), "source")
        val rows = viewModel.buildAssetList(listOf(saved, custom), "source")

        assertEquals(4, rows.size)
        assertEquals(saved, rows.single { it.assetUrl.remarks == saved.assetUrl.remarks })
        assertEquals(custom, rows.single { it.guid == custom.guid })
        assertEquals(
            builtIns.filter { it.assetUrl.remarks != AppConfig.GEOSITE_DAT }.map { it.guid },
            rows.filter { it.assetUrl.locked == true }.map { it.guid },
        )
    }

    @Test
    fun replaceAssetFileMovesTempFileIntoPlace() {
        val dir = Files.createTempDirectory("aristavpn-asset-").toFile()
        try {
            val temp = File(dir, "asset_temp").apply { writeText("new") }
            val target = File(dir, "asset")

            assertTrue(viewModel.replaceAssetFile(temp, target))
            assertEquals("new", target.readText())
            assertFalse(temp.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun replaceAssetFileReportsFailureAndRemovesTempFile() {
        val dir = Files.createTempDirectory("aristavpn-asset-").toFile()
        try {
            val temp = File(dir, "asset_temp").apply { writeText("new") }
            val target = File(File(dir, "missing"), "asset")

            assertFalse(viewModel.replaceAssetFile(temp, target))
            assertFalse(temp.exists())
            assertFalse(target.exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun downloadGeoFilesUpdatesDownloadingItemStateAndResets() {
        val dir = Files.createTempDirectory("aristavpn-asset-test-").toFile()
        try {
            val progressItems = mutableListOf<String>()
            val downloadingStates = mutableListOf<String?>()
            runBlocking {
                viewModel.downloadGeoFiles(dir, 0) { remarks ->
                    progressItems.add(remarks)
                    downloadingStates.add(viewModel.uiState.value.downloadingItem)
                }
            }
            assertEquals(viewModel.uiState.value.assets.map { it.assetUrl.remarks }, progressItems)
            assertEquals(progressItems, downloadingStates)
            assertEquals(null, viewModel.uiState.value.downloadingItem)
        } finally {
            dir.deleteRecursively()
        }
    }
}
