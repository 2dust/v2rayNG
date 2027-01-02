package com.v2ray.ang.handler

import android.content.ComponentName
import android.content.pm.PackageManager
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import android.content.pm.PackageManager.DONT_KILL_APP
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

class AppIconManagerTest {
    @Test
    fun legacySwitchRestoresOriginalStateIfDisablingPreviousIconFails() {
        val pm = mock<PackageManager>()
        val previous = mock<ComponentName>()
        val next = mock<ComponentName>()
        val failure = SecurityException()
        whenever(pm.getComponentEnabledSetting(next)).thenReturn(COMPONENT_ENABLED_STATE_DEFAULT)
        doThrow(failure).whenever(pm).setComponentEnabledSetting(previous, COMPONENT_ENABLED_STATE_DISABLED, DONT_KILL_APP)

        val thrown = assertThrows(SecurityException::class.java) {
            AppIconManager.setIconLegacy(pm, enable = next, disable = previous)
        }

        assertSame(failure, thrown)
        val order = inOrder(pm)
        order.verify(pm).setComponentEnabledSetting(next, COMPONENT_ENABLED_STATE_ENABLED, DONT_KILL_APP)
        order.verify(pm).setComponentEnabledSetting(previous, COMPONENT_ENABLED_STATE_DISABLED, DONT_KILL_APP)
        order.verify(pm).setComponentEnabledSetting(next, COMPONENT_ENABLED_STATE_DEFAULT, DONT_KILL_APP)
    }
}
