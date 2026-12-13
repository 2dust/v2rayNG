package com.v2ray.ang.ui.settings

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import com.v2ray.ang.R
import com.v2ray.ang.vm.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

class SettingsViewModelTest {
    @Test
    fun muxEditorAcceptsZeroForBothLimitsAndMinusOneOnlyForXudp() {
        val viewModel = spy(SettingsViewModel(mock()))
        doNothing().whenever(viewModel).toastError(R.string.title_pref_mux_concurrency)
        doNothing().whenever(viewModel).toastError(R.string.title_pref_mux_xudp_concurrency)
        for (xudp in listOf(false, true)) {
            assertEquals("0", viewModel.validateMuxConcurrency(" 0 ", xudp))
            assertEquals("1024", viewModel.validateMuxConcurrency("1024", xudp))
            assertNull(viewModel.validateMuxConcurrency("1025", xudp))
            assertNull(viewModel.validateMuxConcurrency("-2", xudp))
            assertNull(viewModel.validateMuxConcurrency("abc", xudp))
        }
        assertNull(viewModel.validateMuxConcurrency("-1", xudp = false))
        assertEquals("-1", viewModel.validateMuxConcurrency("-1", xudp = true))
    }

    @Test
    fun vpnSettingsVisibilityFollowsActivityAvailability() = runBlocking(Dispatchers.IO) {
        val packageManager = mock<PackageManager>()
        val application = mock<Application>()
        whenever(application.packageManager).thenReturn(packageManager)
        var activity: ComponentName? = null

        mockConstruction(Intent::class.java) { intent, context ->
            assertEquals(listOf(Settings.ACTION_VPN_SETTINGS), context.arguments())
            whenever(intent.resolveActivity(packageManager)).thenAnswer { activity }
        }.use {
            val viewModel = SettingsViewModel(application)
            assertFalse(viewModel.systemVpnSettingsAvailable.value)
            viewModel.refreshSystemVpnSettingsAvailability()
            assertFalse(viewModel.systemVpnSettingsAvailable.value)

            activity = mock<ComponentName>()
            viewModel.refreshSystemVpnSettingsAvailability()
            assertTrue(viewModel.systemVpnSettingsAvailable.value)

            activity = null
            viewModel.refreshSystemVpnSettingsAvailability()
            assertFalse(viewModel.systemVpnSettingsAvailable.value)
        }
    }
}
