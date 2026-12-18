package com.v2ray.ang.vm

import com.v2ray.ang.AngApplication
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.InMemoryStorage
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SubscriptionUpdater
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.mockObject
import org.mockito.kotlin.never
import org.mockito.kotlin.spy
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class UpdateIntervalTest {

    @BeforeEach
    fun setUp() {
        InMemoryStorage.clear()
        AngApplication.application = mock()
    }

    @Test
    fun `a new group updates every hour and a saved one keeps its own settings`() {
        MmkvManager.encodeSubscription("saved", SubscriptionItem(remarks = "a"))
        val model = SubEditViewModel(AngApplication.application)

        val new = model.loadSubscription("")
        assertTrue(new.autoUpdate)
        assertEquals(60L, new.updateInterval)

        val saved = model.loadSubscription("saved")
        assertFalse(saved.autoUpdate)
        assertEquals(1440L, saved.updateInterval)
    }

    @Test
    fun `changing the default moves only the groups that use it`() {
        MmkvManager.encodeSubscription("default", SubscriptionItem(autoUpdate = true, updateInterval = 60))
        MmkvManager.encodeSubscription("own", SubscriptionItem(autoUpdate = true, updateInterval = 360))
        MmkvManager.encodeSubscription("off", SubscriptionItem(autoUpdate = false, updateInterval = 60))

        mockObject(SubscriptionUpdater, withSettings().defaultAnswer(CALLS_REAL_METHODS)).use {
            doNothing().whenever(SubscriptionUpdater).syncOne(any(), any())
            SubscriptionUpdater.changeDefaultInterval(60, 30)

            verify(SubscriptionUpdater).syncOne(any(), eq("default"))
            verify(SubscriptionUpdater, never()).syncOne(any(), eq("own"))
            verify(SubscriptionUpdater, never()).syncOne(any(), eq("off"))
        }
        assertEquals(
            listOf(30L, 360L, 60L),
            listOf("default", "own", "off").map { MmkvManager.decodeSubscription(it)!!.updateInterval }
        )
    }

    @Test
    fun `an interval below 15 minutes is rejected`() {
        val model = spy(SettingsViewModel(AngApplication.application))
        doNothing().whenever(model).toastError(any<Int>())

        listOf("", "abc", "14", "-60", "99999999999").forEach { assertNull(model.changeUpdateInterval(it)) }
        verify(model, times(5)).toastError(R.string.toast_invalid_update_interval)
    }
}
