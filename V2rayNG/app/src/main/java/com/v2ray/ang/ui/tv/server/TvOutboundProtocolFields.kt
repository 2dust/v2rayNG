package com.v2ray.ang.ui.tv.server

import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.vm.DEFAULT_MASQUE_ALPN

@Composable
internal fun TvOutboundFields.ProtocolFields(state: TvOutboundDraft, fetchFingerprint: () -> Unit) {
    Input(R.string.server_lab_remarks, state.remarks)
    Input(R.string.server_lab_address, state.address)
    Input(R.string.server_lab_port, state.port, numeric = true)

    when (state.configType) {
        EConfigType.VMESS -> {
            Input(R.string.server_lab_id, state.password, announceValue = false)
            Choice(R.string.server_lab_security, state.method, R.array.securitys) { state.method = it }
        }
        EConfigType.VLESS -> {
            Input(R.string.server_lab_id, state.password, announceValue = false)
            Input(R.string.server_lab_encryption, state.encryption, announceValue = false)
            Choice(R.string.server_lab_flow, state.flow, R.array.flows) { state.flow = it }
        }
        EConfigType.SHADOWSOCKS -> {
            Input(R.string.server_lab_id3, state.password, announceValue = false)
            Choice(R.string.server_lab_security, state.method, R.array.ss_securitys) { state.method = it }
        }
        EConfigType.TROJAN -> Input(R.string.server_lab_id3, state.password, announceValue = false)
        EConfigType.SOCKS, EConfigType.HTTP -> {
            Input(R.string.server_lab_security4, state.username)
            Input(R.string.server_lab_id4, state.password, announceValue = false)
            return
        }
        EConfigType.WIREGUARD -> {
            WireGuardFields(state)
            return
        }
        EConfigType.HYSTERIA2 -> {
            HysteriaFields(state, fetchFingerprint)
            return
        }
        EConfigType.MASQUE -> {
            MasqueFields(state)
            SecurityFields(state, fetchFingerprint, masque = true)
            return
        }
        else -> return
    }
    TransportFields(state)
    SecurityFields(state, fetchFingerprint)
}

@Composable
private fun TvOutboundFields.TransportFields(state: TvOutboundDraft) {
    val tcpHeaders = stringArrayResource(R.array.header_type_tcp).toList()
    val kcpHeaders = stringArrayResource(R.array.header_type_kcp_and_quic).toList()
    Choice(R.string.server_lab_network, state.network, R.array.networks) { network ->
        if (network != state.network) {
            val headers = when (network) {
                NetworkType.TCP.type -> tcpHeaders
                NetworkType.KCP.type -> kcpHeaders
                else -> null
            }
            if (headers != null && state.headerType !in headers) state.headerType = "none"
            state.network = network
        }
    }
    when (state.network) {
        NetworkType.TCP.type -> Choice(R.string.server_lab_head_type, state.headerType, tcpHeaders) { state.headerType = it }
        NetworkType.KCP.type -> Choice(R.string.server_lab_head_type, state.headerType, kcpHeaders) { state.headerType = it }
        NetworkType.GRPC.type -> Choice(R.string.server_lab_mode_type, state.mode, R.array.mode_type_grpc) { state.mode = it }
        NetworkType.XHTTP.type -> Choice(R.string.server_lab_xhttp_mode, state.xhttpMode, R.array.xhttp_mode) { state.xhttpMode = it }
        NetworkType.XDRIVE.type -> {
            val services = stringArrayResource(R.array.xdrive_service).toList()
            Choice(R.string.server_lab_xdrive_service, state.xdriveService.ifBlank { services.first() }, services) { state.xdriveService = it }
        }
    }
    if (state.network != NetworkType.XDRIVE.type) {
        val hostLabel = when (state.network) {
            NetworkType.TCP.type, NetworkType.HTTP_UPGRADE.type, NetworkType.XHTTP.type, NetworkType.H2.type -> R.string.server_lab_request_host_http
            NetworkType.WS.type -> R.string.server_lab_request_host_ws
            NetworkType.GRPC.type -> R.string.server_lab_request_host_grpc
            else -> R.string.server_lab_request_host6
        }
        Input(hostLabel, if (state.network == NetworkType.GRPC.type) state.authority else state.host)
    }
    if (state.network != NetworkType.KCP.type) {
        val pathLabel = when (state.network) {
            NetworkType.WS.type -> R.string.server_lab_path_ws
            NetworkType.HTTP_UPGRADE.type -> R.string.server_lab_path_httpupgrade
            NetworkType.XHTTP.type -> R.string.server_lab_path_xhttp
            NetworkType.H2.type -> R.string.server_lab_path_h2
            NetworkType.GRPC.type -> R.string.server_lab_path_grpc
            NetworkType.XDRIVE.type -> R.string.server_lab_xdrive_remote_folder
            else -> R.string.server_lab_path
        }
        Input(pathLabel, if (state.network == NetworkType.GRPC.type) state.serviceName else state.path)
    }
    when (state.network) {
        NetworkType.XHTTP.type -> Input(R.string.server_lab_xhttp_extra, state.xhttpExtra, multiline = true)
        NetworkType.XDRIVE.type -> {
            Input(R.string.server_lab_xdrive_secrets, state.xdriveSecrets, announceValue = false, multiline = true)
            Input(R.string.server_lab_xdrive_extra, state.xdriveExtra, multiline = true)
        }
        NetworkType.KCP.type -> {
            Input(R.string.server_lab_path_kcp, state.seed)
            Input(R.string.server_lab_kcp_mtu, state.kcpMtu, numeric = true)
            Input(R.string.server_lab_kcp_tti, state.kcpTti, numeric = true)
        }
    }
    Input(R.string.server_lab_final_mask, state.finalMask, multiline = true)
    if (state.network == NetworkType.WS.type || state.network == NetworkType.XHTTP.type) {
        Choice(R.string.server_lab_browser_dialer, state.browserDialerMode, R.array.browser_dialer_mode_value) { state.browserDialerMode = it }
    }
}

@Composable
private fun TvOutboundFields.SecurityFields(state: TvOutboundDraft, fetchFingerprint: () -> Unit, masque: Boolean = false) {
    if (masque) {
        Text(stringResource(R.string.server_lab_stream_security), style = MaterialTheme.typography.titleMedium)
    } else {
        Choice(R.string.server_lab_stream_security, state.streamSecurity, R.array.streamsecurityxs) { state.streamSecurity = it }
    }
    if (state.streamSecurity.isBlank()) return

    Input(R.string.server_lab_sni, state.sni)
    if (!masque || state.alpn == "h2") {
        Choice(R.string.server_lab_stream_fingerprint, state.fingerPrint, R.array.streamsecurity_utls) { state.fingerPrint = it }
    }
    when (state.streamSecurity) {
        AppConfig.TLS -> {
            if (!masque) Toggle(R.string.server_lab_allow_insecure, state.allowInsecure) { state.allowInsecure = it }
            Choice(R.string.server_lab_stream_alpn, state.alpn,
                if (masque) listOf("h2", DEFAULT_MASQUE_ALPN) else stringArrayResource(R.array.streamsecurity_alpn).toList()) { state.alpn = it }
            if (!masque) Input(R.string.server_lab_ech_config_list, state.echConfigList, multiline = true)
            Input(R.string.server_lab_verify_peer_cert_by_name, state.verifyPeerCertByName)
            Input(R.string.server_lab_pinned_ca256, state.pinnedCA256)
            Action(R.string.pinned_ca256_action_fetch, onClick = fetchFingerprint)
        }
        AppConfig.REALITY -> {
            Input(R.string.server_lab_public_key, state.publicKey)
            Input(R.string.server_lab_short_id, state.shortId)
            Input(R.string.server_lab_spider_x, state.spiderX)
            Input(R.string.server_lab_mldsa65_verify, state.mldsa65Verify)
        }
    }
}

@Composable
private fun TvOutboundFields.WireGuardFields(state: TvOutboundDraft) {
    Input(R.string.server_lab_secret_key, state.secretKey, announceValue = false)
    Input(R.string.server_lab_public_key, state.publicKey)
    Input(R.string.server_lab_preshared_key, state.preSharedKey, announceValue = false)
    Input(R.string.server_lab_reserved, state.reserved)
    Input(R.string.server_lab_local_address, state.localAddress, supportingText = stringResource(
        R.string.server_lab_local_address_hint, "${AppConfig.WIREGUARD_LOCAL_ADDRESS_V4},${AppConfig.WIREGUARD_LOCAL_ADDRESS_V6}"
    ))
    Input(R.string.server_lab_local_mtu, state.mtu, numeric = true)
    Input(R.string.server_lab_final_mask, state.finalMask, multiline = true)
    Input(R.string.server_lab_remote_dns, state.remoteDNS,
        supportingText = stringResource(R.string.server_lab_remote_dns_hint, AppConfig.WIREGUARD_LOCAL_REMOTE_DNS))
}

@Composable
private fun TvOutboundFields.HysteriaFields(state: TvOutboundDraft, fetchFingerprint: () -> Unit) {
    Input(R.string.server_lab_id3, state.password, announceValue = false)
    val obfs = when {
        state.obfs.equals("gecko", ignoreCase = true) -> "gecko"
        state.minPacketSize.text.isNotEmpty() || state.maxPacketSize.text.isNotEmpty() -> "gecko"
        state.obfs.equals("salamander", ignoreCase = true) -> "salamander"
        state.obfsPassword.text.isNotBlank() && !state.obfs.equals("none", ignoreCase = true) -> "salamander"
        else -> "none"
    }
    Choice(R.string.server_obfs_type, obfs, listOf("none", "salamander", "gecko")) {
        state.obfs = if (it == "none") "" else it
        if (it == "none") state.obfsPassword.clearText()
        if (it != "gecko") {
            state.minPacketSize.clearText()
            state.maxPacketSize.clearText()
        }
    }
    if (obfs != "none") {
        Input(R.string.server_obfs_password, state.obfsPassword, announceValue = false)
        if (obfs == "gecko") {
            Input(R.string.server_lab_min_packet_size, state.minPacketSize, numeric = true)
            Input(R.string.server_lab_max_packet_size, state.maxPacketSize, numeric = true)
        }
    }
    Input(R.string.server_lab_port_hop, state.portHopping)
    Input(R.string.server_lab_port_hop_interval, state.portHoppingInterval)
    Input(R.string.server_lab_bandwidth_down, state.bandwidthDown)
    Input(R.string.server_lab_bandwidth_up, state.bandwidthUp)
    Toggle(R.string.server_lab_allow_insecure, state.allowInsecure) { state.allowInsecure = it }
    Input(R.string.server_lab_sni, state.sni)
    Input(R.string.server_lab_ech_config_list, state.echConfigList, multiline = true)
    Input(R.string.server_lab_pinned_ca256, state.pinnedCA256)
    Input(R.string.server_lab_final_mask, state.finalMask, multiline = true)
    Action(R.string.pinned_ca256_action_fetch, onClick = fetchFingerprint)
}

@Composable
private fun TvOutboundFields.MasqueFields(state: TvOutboundDraft) {
    Input(R.string.server_lab_request_host_masque, state.host)
    Input(R.string.server_lab_path_masque, state.path)
    Input(R.string.sub_setting_request_headers, state.headers, announceValue = false, multiline = true)
    Input(R.string.server_lab_remote_dns, state.remoteDNS,
        supportingText = stringResource(R.string.server_lab_remote_dns_hint, AppConfig.MASQUE_LOCAL_REMOTE_DNS))
    Text(stringResource(R.string.server_lab_masque_warp_settings), style = MaterialTheme.typography.titleMedium)
    Input(R.string.server_lab_local_address, state.localAddress, supportingText = stringResource(
        R.string.server_lab_local_address_hint, "${AppConfig.MASQUE_LOCAL_ADDRESS_V4},${AppConfig.MASQUE_LOCAL_ADDRESS_V6}"
    ))
    Input(R.string.server_lab_masque_warp_private_key, state.secretKey, announceValue = false)
    Input(R.string.server_lab_masque_warp_public_key, state.publicKey)
    Input(R.string.server_lab_final_mask, state.finalMask, multiline = true)
}
