package com.v2ray.ang.ui.mobile

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.v2ray.ang.R
import com.v2ray.ang.dto.HotspotRoutingSnapshot
import com.v2ray.ang.shizuku.ShizukuTetheringService
import com.v2ray.ang.shizuku.TetheringMode
import com.v2ray.ang.shizuku.TetheringStatusSnapshot
import com.v2ray.ang.shizuku.tetheringTypeBit
import com.v2ray.ang.ui.mobile.compose.AppDivider
import com.v2ray.ang.ui.mobile.compose.AppTopBar
import com.v2ray.ang.ui.mobile.compose.PreferenceGroupHeader
import com.v2ray.ang.ui.mobile.compose.SettingsMenuItem
import com.v2ray.ang.ui.mobile.compose.SettingsSwitchItem
import com.v2ray.ang.ui.mobile.compose.verticalScrollbar

internal enum class ShizukuStatus(
    val statusRes: Int,
    val detailsRes: Int?,
) {
    CHECKING(R.string.shizuku_status_checking, null),
    NOT_INSTALLED(R.string.shizuku_status_not_installed, R.string.shizuku_status_open_manager),
    NOT_RUNNING(R.string.shizuku_status_not_running, R.string.shizuku_status_open_manager),
    UNSUPPORTED(R.string.shizuku_status_unsupported, R.string.shizuku_status_update_required),
    PERMISSION_REQUIRED(
        R.string.shizuku_status_permission_required,
        R.string.shizuku_status_permission_hint,
    ),
    PERMISSION_DENIED(
        R.string.shizuku_status_permission_denied,
        R.string.shizuku_status_permission_manage,
    ),
    READY(R.string.shizuku_status_ready, null);

    val canRequestPermission: Boolean
        get() = this == PERMISSION_REQUIRED || this == PERMISSION_DENIED
}

internal enum class TetheringOperation {
    NONE,
    CONNECTING,
    CHECKING,
    STARTING_ROUTING,
    STOPPING_ROUTING,
    STARTING_HOTSPOT,
    STOPPING_HOTSPOT;

    val isToggleInProgress: Boolean
        get() = this == STARTING_ROUTING || this == STOPPING_ROUTING ||
            this == STARTING_HOTSPOT || this == STOPPING_HOTSPOT
}

internal data class TetheringUiState(
    val shizukuStatus: ShizukuStatus = ShizukuStatus.CHECKING,
    val operation: TetheringOperation = TetheringOperation.NONE,
    val routingState: Int = ShizukuTetheringService.ROUTING_STATE_DISABLED,
    val routingDetail: String = "",
    val activeTetheringTypes: Int = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN,
    val ipv6TetheringTypes: Int = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN,
    val ipv6Enabled: Boolean = false,
    val vpnRunning: Boolean = false,
    val serviceConnected: Boolean = false,
    val mode: TetheringMode? = null,
    val upstreamMatchesTestTun: Boolean = false,
    val statusUnavailable: Boolean = false,
    val hotspotStartQueued: Boolean = false,
    val unsafeDownstream: Boolean = false,
) {
    val routingActive: Boolean
        get() = routingState == ShizukuTetheringService.ROUTING_STATE_ACTIVE_HEV ||
            routingState == ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE
    val tetheringStateKnown: Boolean
        get() = activeTetheringTypes >= 0

    fun isDownstreamActive(type: Int): Boolean = tetheringStateKnown && activeTetheringTypes and tetheringTypeBit(type) != 0
}

internal sealed interface ShizukuAction {
    data object RequestPermission : ShizukuAction
    data class Toggle(val mode: TetheringMode) : ShizukuAction
}

internal fun TetheringUiState.withServiceConnection(connected: Boolean): TetheringUiState =
    if (connected) {
        copy(serviceConnected = true)
    } else {
        TetheringUiState(shizukuStatus = shizukuStatus, ipv6Enabled = ipv6Enabled, vpnRunning = vpnRunning)
    }

internal fun TetheringUiState.withCoreSnapshot(snapshot: HotspotRoutingSnapshot): TetheringUiState =
    copy(vpnRunning = snapshot.running && snapshot.vpnMode)

internal fun TetheringUiState.withTetheringStatus(
    status: TetheringStatusSnapshot?,
    ipv6Enabled: Boolean,
): TetheringUiState {
    // Keep the last known switches so a failed read cannot turn a Stop action into Start.
    if (status == null) {
        return copy(
            operation = TetheringOperation.NONE,
            routingDetail = "",
            ipv6TetheringTypes = ShizukuTetheringService.TETHERING_TYPES_UNKNOWN,
            upstreamMatchesTestTun = false,
            statusUnavailable = true,
        )
    }
    return copy(
        operation = TetheringOperation.NONE,
        routingState = status.routingState,
        routingDetail = status.routingDetail,
        activeTetheringTypes = status.activeTetheringTypes,
        ipv6TetheringTypes = status.ipv6TetheringTypes,
        ipv6Enabled = ipv6Enabled,
        mode = status.mode,
        upstreamMatchesTestTun = status.upstreamMatchesTestTun,
        statusUnavailable = false,
        hotspotStartQueued = status.hotspotStartQueued,
        unsafeDownstream = status.warning == ShizukuTetheringService.RESULT_UNSAFE_DOWNSTREAM,
    )
}

internal fun TetheringUiState.operationFor(target: TetheringMode): TetheringOperation? {
    if (!serviceConnected || operation != TetheringOperation.NONE) return null
    // Only the owner can stop a session, even if Android's status or the main VPN is gone.
    if (mode == target) {
        return if (target == TetheringMode.USB) TetheringOperation.STOPPING_ROUTING
        else TetheringOperation.STOPPING_HOTSPOT
    }
    if (mode != null || statusUnavailable || !tetheringStateKnown || !vpnRunning) return null
    return if (target == TetheringMode.USB) TetheringOperation.STARTING_ROUTING
    else TetheringOperation.STARTING_HOTSPOT
}

internal enum class TetheringIpMode(val labelRes: Int) {
    IPV4_ONLY(R.string.shizuku_tethering_ip_mode_ipv4),
    DUAL_STACK(R.string.shizuku_tethering_ip_mode_dual_stack),
    UNKNOWN(R.string.shizuku_tethering_ip_mode_unknown),
}

internal fun TetheringUiState.ipMode(type: Int): TetheringIpMode? {
    if (statusUnavailable || !ipv6Enabled || !isDownstreamActive(type)) return null
    if (ipv6TetheringTypes < 0) return TetheringIpMode.UNKNOWN
    return if (ipv6TetheringTypes and tetheringTypeBit(type) != 0) {
        TetheringIpMode.DUAL_STACK
    } else {
        TetheringIpMode.IPV4_ONLY
    }
}

internal enum class TetheringProtection(val hotspotStatusRes: Int, val usbDetailRes: Int) {
    ROUTED(R.string.shizuku_hotspot_status_enabled, R.string.shizuku_tethering_routed),
    WAITING(R.string.shizuku_hotspot_status_waiting, R.string.shizuku_tethering_traffic_blocked),
    ROUTING_OFF(R.string.shizuku_hotspot_status_enabled_direct, R.string.shizuku_routing_status_disabled),
    UNCONFIRMED(R.string.shizuku_hotspot_status_unconfirmed, R.string.shizuku_tethering_protection_unconfirmed),
}

internal fun TetheringUiState.downstreamProtection(): TetheringProtection = when {
    statusUnavailable -> TetheringProtection.UNCONFIRMED
    upstreamMatchesTestTun && routingActive -> TetheringProtection.ROUTED
    upstreamMatchesTestTun && routingState == ShizukuTetheringService.ROUTING_STATE_WAITING -> TetheringProtection.WAITING
    routingState == ShizukuTetheringService.ROUTING_STATE_DISABLED && mode == null -> TetheringProtection.ROUTING_OFF
    else -> TetheringProtection.UNCONFIRMED
}

internal fun TetheringUiState.usbStatusRes(): Int = when {
    operation == TetheringOperation.CONNECTING -> R.string.shizuku_routing_status_connecting
    operation == TetheringOperation.CHECKING -> R.string.shizuku_routing_status_checking
    operation == TetheringOperation.STARTING_ROUTING -> R.string.shizuku_routing_status_starting
    operation == TetheringOperation.STOPPING_ROUTING -> R.string.shizuku_routing_status_stopping
    !serviceConnected || statusUnavailable -> R.string.shizuku_routing_status_unavailable
    mode == TetheringMode.HOTSPOT -> R.string.shizuku_routing_status_disabled
    routingState == ShizukuTetheringService.ROUTING_STATE_ACTIVE_HEV -> R.string.shizuku_routing_status_hev
    routingState == ShizukuTetheringService.ROUTING_STATE_ACTIVE_NATIVE -> R.string.shizuku_routing_status_native
    routingState == ShizukuTetheringService.ROUTING_STATE_WAITING -> R.string.shizuku_routing_status_waiting
    routingState == ShizukuTetheringService.ROUTING_STATE_ERROR -> R.string.shizuku_routing_status_error
    vpnRunning -> R.string.shizuku_routing_status_disabled
    else -> R.string.shizuku_routing_status_start_v2ray
}

internal fun TetheringUiState.hotspotStatusRes(): Int = when {
    operation == TetheringOperation.CONNECTING -> R.string.shizuku_hotspot_status_connecting
    operation == TetheringOperation.CHECKING -> R.string.shizuku_hotspot_status_checking
    operation == TetheringOperation.STARTING_HOTSPOT -> R.string.shizuku_hotspot_status_starting
    operation == TetheringOperation.STOPPING_HOTSPOT -> R.string.shizuku_hotspot_status_stopping
    !serviceConnected || statusUnavailable -> R.string.shizuku_hotspot_status_unavailable
    isDownstreamActive(ShizukuTetheringService.TETHERING_TYPE_WIFI) -> downstreamProtection().hotspotStatusRes
    hotspotStartQueued -> R.string.shizuku_routing_status_waiting
    mode == TetheringMode.HOTSPOT && routingState == ShizukuTetheringService.ROUTING_STATE_ERROR ->
        R.string.shizuku_routing_status_error
    tetheringStateKnown && mode == null && !vpnRunning -> R.string.shizuku_routing_status_start_v2ray
    tetheringStateKnown -> R.string.shizuku_hotspot_status_disabled
    else -> R.string.shizuku_hotspot_status_unavailable
}

@Composable
internal fun TetheringScreen(
    state: TetheringUiState,
    onBackClick: () -> Unit,
    onAction: (ShizukuAction) -> Unit,
) {
    val scrollState = rememberScrollState()
    val shizukuStatus = state.shizukuStatus
    val canRequestPermission = shizukuStatus.canRequestPermission
    val statusText = stringResource(shizukuStatus.statusRes)
    val routingDetail = if (!state.statusUnavailable && state.routingState == ShizukuTetheringService.ROUTING_STATE_ERROR) {
        stringResource(R.string.shizuku_operation_failed)
    } else {
        state.routingDetail.takeIf { it.isNotBlank() }
    }
    val usbActive = !state.statusUnavailable && state.isDownstreamActive(ShizukuTetheringService.TETHERING_TYPE_USB)
    val usbStatus = if (usbActive) {
        listOfNotNull(
            stringResource(R.string.shizuku_usb_status_enabled),
            stringResource(state.downstreamProtection().usbDetailRes),
            state.ipMode(ShizukuTetheringService.TETHERING_TYPE_USB)?.let { stringResource(it.labelRes) },
        ).joinToString(" · ")
    } else null

    Scaffold(
        topBar = {
            AppTopBar(
                title = stringResource(R.string.title_tethering),
                onBackClick = onBackClick,
                isLoading = state.operation.isToggleInProgress,
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScrollbar(scrollState)
                .verticalScroll(scrollState),
        ) {
            PreferenceGroupHeader(title = stringResource(R.string.shizuku_status_title))
            SettingsMenuItem(
                icon = painterResource(R.drawable.ic_device_hub_24dp),
                title = if (canRequestPermission) stringResource(R.string.shizuku_request_permission) else statusText,
                subtitle = listOfNotNull(
                    statusText.takeIf { canRequestPermission },
                    shizukuStatus.detailsRes?.let { stringResource(it) },
                ).joinToString("\n"),
                onClick = if (canRequestPermission) {
                    { onAction(ShizukuAction.RequestPermission) }
                } else null,
            )
            AppDivider()
            if (state.unsafeDownstream) {
                Text(
                    text = stringResource(R.string.shizuku_tethering_unsafe),
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            }
            SettingsSwitchItem(
                icon = painterResource(R.drawable.ic_routing_24dp),
                title = stringResource(R.string.shizuku_routing_title),
                summary = listOfNotNull(
                    stringResource(state.usbStatusRes()),
                    routingDetail.takeIf { state.mode == TetheringMode.USB }
                        ?: stringResource(R.string.shizuku_routing_summary),
                    usbStatus,
                    stringResource(R.string.shizuku_routing_rules_disclaimer),
                ).joinToString("\n"),
                checked = state.mode == TetheringMode.USB,
                enabled = state.operationFor(TetheringMode.USB) != null,
                onCheckedChange = { onAction(ShizukuAction.Toggle(TetheringMode.USB)) },
                isStatusControl = true,
            )
            SettingsSwitchItem(
                icon = painterResource(R.drawable.ic_wifi_tethering_24dp),
                title = stringResource(R.string.shizuku_hotspot_title),
                summary = listOfNotNull(
                    stringResource(state.hotspotStatusRes()),
                    routingDetail.takeIf { state.mode == TetheringMode.HOTSPOT },
                    state.ipMode(ShizukuTetheringService.TETHERING_TYPE_WIFI)?.let { stringResource(it.labelRes) },
                    stringResource(R.string.shizuku_hotspot_summary),
                ).joinToString("\n"),
                checked = state.mode == TetheringMode.HOTSPOT,
                enabled = state.operationFor(TetheringMode.HOTSPOT) != null,
                onCheckedChange = { onAction(ShizukuAction.Toggle(TetheringMode.HOTSPOT)) },
                isStatusControl = true,
            )
        }
    }
}
