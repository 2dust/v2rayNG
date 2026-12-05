package com.v2ray.ang.ui

import com.v2ray.ang.R
import com.v2ray.ang.dto.HotspotRoutingSnapshot
import com.v2ray.ang.shizuku.ShizukuTetheringService
import com.v2ray.ang.shizuku.TetheringMode
import com.v2ray.ang.shizuku.TetheringStatusSnapshot
import com.v2ray.ang.shizuku.tetheringTypeBit
import com.v2ray.ang.ui.mobile.ShizukuStatus
import com.v2ray.ang.ui.mobile.TetheringIpMode
import com.v2ray.ang.ui.mobile.TetheringOperation
import com.v2ray.ang.ui.mobile.TetheringProtection
import com.v2ray.ang.ui.mobile.TetheringUiState
import com.v2ray.ang.ui.mobile.downstreamProtection
import com.v2ray.ang.ui.mobile.hotspotStatusRes
import com.v2ray.ang.ui.mobile.ipMode
import com.v2ray.ang.ui.mobile.operationFor
import com.v2ray.ang.ui.mobile.withCoreSnapshot
import com.v2ray.ang.ui.mobile.withServiceConnection
import com.v2ray.ang.ui.mobile.withTetheringStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TetheringUiStateTest {
    @Test
    fun startsRequireARunningVpnAnIdleControlAndKnownTetheringState() {
        val idle = TetheringUiState(serviceConnected = true, activeTetheringTypes = 0)
        val ready = idle.withCoreSnapshot(HotspotRoutingSnapshot(running = true, vpnMode = true))
        assertEquals(TetheringOperation.STARTING_ROUTING, ready.operationFor(TetheringMode.USB))
        assertEquals(TetheringOperation.STARTING_HOTSPOT, ready.operationFor(TetheringMode.HOTSPOT))

        val blocked = listOf(
            ready.withCoreSnapshot(HotspotRoutingSnapshot(running = true, vpnMode = false)),
            ready.withCoreSnapshot(HotspotRoutingSnapshot(running = false, vpnMode = true)),
            ready.copy(operation = TetheringOperation.STARTING_ROUTING),
            ready.copy(activeTetheringTypes = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN),
            ready.withTetheringStatus(null, ipv6Enabled = false),
        )
        for (state in blocked) {
            assertNull(state.operationFor(TetheringMode.USB))
            assertNull(state.operationFor(TetheringMode.HOTSPOT))
        }
    }

    @Test
    fun eitherModeCanBeStoppedWithoutAVpnButCannotBeSwitchedInPlace() {
        val active = TetheringUiState(
            serviceConnected = true, activeTetheringTypes = 0, vpnRunning = true,
            routingState = ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE,
        )
        val usb = active.copy(mode = TetheringMode.USB)
        val hotspot = active.copy(
            mode = TetheringMode.HOTSPOT,
            activeTetheringTypes = tetheringTypeBit(ShizukuTetheringService.TETHERING_TYPE_WIFI),
        )
        assertNull(usb.operationFor(TetheringMode.HOTSPOT))
        assertNull(hotspot.operationFor(TetheringMode.USB))

        val failedUsbStop = usb.copy(vpnRunning = false, routingState = ShizukuTetheringService.ROUTING_STATE_ERROR)
        val failedHotspotStop = hotspot.copy(vpnRunning = false, routingState = ShizukuTetheringService.ROUTING_STATE_ERROR)
        assertEquals(TetheringOperation.STOPPING_ROUTING, failedUsbStop.operationFor(TetheringMode.USB))
        assertEquals(TetheringOperation.STOPPING_HOTSPOT, failedHotspotStop.operationFor(TetheringMode.HOTSPOT))
        assertNull(usb.copy(operation = TetheringOperation.STOPPING_ROUTING).operationFor(TetheringMode.USB))
        val queued = hotspot.copy(
            vpnRunning = false, activeTetheringTypes = 0, hotspotStartQueued = true,
            routingState = ShizukuTetheringService.ROUTING_STATE_WAITING,
        )
        assertEquals(TetheringOperation.STOPPING_HOTSPOT, queued.operationFor(TetheringMode.HOTSPOT))
    }

    @Test
    fun downstreamProtectionRequiresAnObservedMatch() {
        val state = TetheringUiState(
            serviceConnected = true, vpnRunning = true,
            activeTetheringTypes = tetheringTypeBit(ShizukuTetheringService.TETHERING_TYPE_WIFI),
        )
        // An active system hotspot is visible, but it doesn't own the app's controls.
        assertEquals(R.string.shizuku_hotspot_status_enabled_direct, state.hotspotStatusRes())
        assertEquals(TetheringOperation.STARTING_ROUTING, state.operationFor(TetheringMode.USB))
        assertEquals(TetheringOperation.STARTING_HOTSPOT, state.operationFor(TetheringMode.HOTSPOT))

        val expected = listOf(
            Triple(ShizukuTetheringService.ROUTING_STATE_ACTIVE_HEV, true, TetheringProtection.ROUTED),
            Triple(ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE, true, TetheringProtection.ROUTED),
            Triple(ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE, false, TetheringProtection.UNCONFIRMED),
            Triple(ShizukuTetheringService.ROUTING_STATE_WAITING, true, TetheringProtection.WAITING),
            Triple(ShizukuTetheringService.ROUTING_STATE_WAITING, false, TetheringProtection.UNCONFIRMED),
            Triple(ShizukuTetheringService.ROUTING_STATE_ERROR, true, TetheringProtection.UNCONFIRMED),
        )
        for ((routingState, upstreamMatches, protection) in expected) {
            val current = state.copy(routingState = routingState, upstreamMatchesTestTun = upstreamMatches)
            assertEquals(protection, current.downstreamProtection())
            assertEquals(protection.hotspotStatusRes, current.hotspotStatusRes())
        }
    }

    @Test
    fun failedStatusReadPreservesStopButDoesNotClaimProtection() {
        val wifi = tetheringTypeBit(ShizukuTetheringService.TETHERING_TYPE_WIFI)
        val status = TetheringStatusSnapshot(
            routingState = ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE,
            routingDetail = "testtun0 · Lab",
            activeTetheringTypes = wifi,
            ipv6TetheringTypes = wifi,
            warning = ShizukuTetheringService.RESULT_OK,
            mode = TetheringMode.HOTSPOT,
            upstreamMatchesTestTun = true,
        )
        val failed = TetheringUiState(serviceConnected = true, vpnRunning = true)
            .withTetheringStatus(status, ipv6Enabled = true)
            .withTetheringStatus(null, ipv6Enabled = true)

        assertEquals("", failed.routingDetail)
        assertEquals(TetheringProtection.UNCONFIRMED, failed.downstreamProtection())
        assertNull(failed.ipMode(ShizukuTetheringService.TETHERING_TYPE_WIFI))
        assertNull(failed.operationFor(TetheringMode.USB))
        assertEquals(TetheringOperation.STOPPING_HOTSPOT, failed.operationFor(TetheringMode.HOTSPOT))

        val recovered = failed.withTetheringStatus(status, ipv6Enabled = true)
        assertEquals(TetheringProtection.ROUTED, recovered.downstreamProtection())
        val disconnected = recovered.withServiceConnection(false)
        assertTrue(disconnected.vpnRunning)
        assertFalse(disconnected.upstreamMatchesTestTun)
        assertNull(disconnected.mode)
        assertNull(disconnected.operationFor(TetheringMode.HOTSPOT))
    }

    @Test
    fun permissionActionIsAvailableWheneverRunningShizukuHasNotGrantedAccess() {
        assertTrue(ShizukuStatus.PERMISSION_REQUIRED.canRequestPermission)
        assertTrue(ShizukuStatus.PERMISSION_DENIED.canRequestPermission)
        assertFalse(ShizukuStatus.READY.canRequestPermission)
    }

    @Test
    fun reportsTheObservedIpModeForEachActiveDownstream() {
        val wifi = ShizukuTetheringService.TETHERING_TYPE_WIFI
        val usb = ShizukuTetheringService.TETHERING_TYPE_USB
        val state = TetheringUiState(
            activeTetheringTypes = tetheringTypeBit(wifi) or tetheringTypeBit(usb),
            ipv6TetheringTypes = tetheringTypeBit(wifi),
            ipv6Enabled = true,
        )
        assertEquals(TetheringIpMode.DUAL_STACK, state.ipMode(wifi))
        assertEquals(TetheringIpMode.IPV4_ONLY, state.ipMode(usb))
        assertNull(state.copy(ipv6Enabled = false).ipMode(wifi))
        assertNull(state.copy(activeTetheringTypes = tetheringTypeBit(wifi)).ipMode(usb))
        assertNull(state.copy(activeTetheringTypes = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN).ipMode(wifi))
        val unknown = state.copy(ipv6TetheringTypes = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN)
        assertEquals(TetheringIpMode.UNKNOWN, unknown.ipMode(wifi))
    }
}
