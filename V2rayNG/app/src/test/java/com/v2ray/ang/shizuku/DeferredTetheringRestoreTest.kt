package com.v2ray.ang.shizuku

import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.RESULT_OK
import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.RESULT_ROUTING_FAILED
import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.RESULT_STOP_UNCONFIRMED
import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.RESULT_UNPROTECTED_UPSTREAM
import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.TETHERING_TYPE_USB
import com.v2ray.ang.shizuku.ShizukuTetheringService.Companion.TETHERING_TYPE_WIFI
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class DeferredTetheringRestoreTest {
    @Test
    fun unknownSnapshotEventuallyFailsOnlyTheStillPendingTypes() {
        val wifi = tetheringTypeBit(TETHERING_TYPE_WIFI)
        val usb = tetheringTypeBit(TETHERING_TYPE_USB)
        val retry = DeferredTetheringRestore(attemptsLeft = 3)
        assertNull(retry.finishOrRetry(null, pendingTypes = wifi or usb))
        assertNull(retry.finishOrRetry(null, pendingTypes = wifi or usb))
        assertEquals(usb, retry.finishOrRetry(null, pendingTypes = usb))
        assertEquals(0, DeferredTetheringRestore(1).finishOrRetry(failedTypes = 0, pendingTypes = wifi))
    }

    @Test
    fun exhaustedInitialHotspotRestorationRollsBackOnlyWhenWifiFailed() {
        val wifi = tetheringTypeBit(TETHERING_TYPE_WIFI)
        val usb = tetheringTypeBit(TETHERING_TYPE_USB)
        val exhausted = DeferredTetheringRestore(attemptsLeft = 1)
        val failed = checkNotNull(exhausted.finishOrRetry(null, wifi))
        assertEquals(RESULT_ROUTING_FAILED, initialHotspotFailure(failed, RESULT_OK, 0))
        assertEquals(RESULT_UNPROTECTED_UPSTREAM, initialHotspotFailure(wifi, RESULT_OK, wifi))
        assertEquals(RESULT_STOP_UNCONFIRMED, initialHotspotFailure(wifi, RESULT_STOP_UNCONFIRMED, wifi))
        assertNull(initialHotspotFailure(usb, RESULT_OK, usb))
    }
}
