package com.v2ray.ang.ui.tv.server

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.mapSaver
import androidx.compose.runtime.setValue
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.DEFAULT_PORT
import com.v2ray.ang.AppConfig.REALITY
import com.v2ray.ang.AppConfig.WIREGUARD_LOCAL_MTU
import com.v2ray.ang.AppConfig.XDRIVE_SERVICE_GOOGLE_DRIVE
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.vm.DEFAULT_MASQUE_ALPN

/** TV form state; validation and persistence take a profile, not Compose state. */
internal class TvOutboundDraft(initialConfig: ProfileItem) {
    val configType = initialConfig.configType
    val remarks = TextFieldState(initialConfig.remarks)
    val address = TextFieldState(initialConfig.server ?: "")
    val port = TextFieldState(initialConfig.serverPort ?: DEFAULT_PORT.toString())
    val password = TextFieldState(initialConfig.password ?: "")
    var method by mutableStateOf(initialConfig.method ?: "")
    var flow by mutableStateOf(initialConfig.flow ?: "")
    val encryption = TextFieldState(initialConfig.method ?: "")
    val username = TextFieldState(initialConfig.username ?: "")
    val secretKey = TextFieldState(initialConfig.secretKey ?: "")
    val publicKey = TextFieldState(initialConfig.publicKey ?: "")
    val preSharedKey = TextFieldState(initialConfig.preSharedKey ?: "")
    val reserved = TextFieldState(initialConfig.reserved ?: "0,0,0")
    val localAddress = TextFieldState(initialConfig.localAddress ?: "")
    val mtu = TextFieldState(initialConfig.mtu?.toString() ?: WIREGUARD_LOCAL_MTU)
    val remoteDNS = TextFieldState(initialConfig.remoteDNS ?: "")
    var obfs by mutableStateOf(initialConfig.obfs ?: "")
    val obfsPassword = TextFieldState(initialConfig.obfsPassword ?: "")
    val minPacketSize = TextFieldState(initialConfig.minPacketSize ?: "")
    val maxPacketSize = TextFieldState(initialConfig.maxPacketSize ?: "")
    val portHopping = TextFieldState(initialConfig.portHopping ?: "")
    val portHoppingInterval = TextFieldState(initialConfig.portHoppingInterval ?: "")
    val bandwidthDown = TextFieldState(initialConfig.bandwidthDown ?: "")
    val bandwidthUp = TextFieldState(initialConfig.bandwidthUp ?: "")
    var network by mutableStateOf(initialConfig.network ?: NetworkType.TCP.type)
    var headerType by mutableStateOf(initialConfig.headerType ?: "none")
    var mode by mutableStateOf(initialConfig.mode ?: "")
    var xhttpMode by mutableStateOf(initialConfig.xhttpMode ?: "")
    val serviceName = TextFieldState(initialConfig.serviceName ?: "")
    val authority = TextFieldState(initialConfig.authority ?: "")
    val host = TextFieldState(initialConfig.host ?: "")
    val path = TextFieldState(initialConfig.path ?: "")
    val headers = TextFieldState(initialConfig.headers ?: "")
    val xhttpExtra = TextFieldState(initialConfig.xhttpExtra ?: "")
    var xdriveService by mutableStateOf(initialConfig.xdriveService ?: "")
    val xdriveSecrets = TextFieldState(initialConfig.xdriveSecrets ?: "")
    val xdriveExtra = TextFieldState(initialConfig.xdriveExtra ?: "")
    val finalMask = TextFieldState(initialConfig.finalMask ?: "")
    val seed = TextFieldState(initialConfig.seed ?: "")
    val kcpMtu = TextFieldState(initialConfig.kcpMtu?.toString() ?: "")
    val kcpTti = TextFieldState(initialConfig.kcpTti?.toString() ?: "")
    var browserDialerMode by mutableStateOf(initialConfig.browserDialerMode ?: "")
    var streamSecurity by mutableStateOf(if (configType == EConfigType.MASQUE) AppConfig.TLS else initialConfig.security.orEmpty())
    val sni = TextFieldState(initialConfig.sni ?: "")
    var allowInsecure by mutableStateOf(configType != EConfigType.MASQUE && initialConfig.insecure == true)
    var fingerPrint by mutableStateOf(initialConfig.fingerPrint ?: "")
    var alpn by mutableStateOf(initialConfig.alpn.orEmpty().ifBlank { if (configType == EConfigType.MASQUE) DEFAULT_MASQUE_ALPN else "" })
    val shortId = TextFieldState(initialConfig.shortId ?: "")
    val spiderX = TextFieldState(initialConfig.spiderX ?: "")
    val mldsa65Verify = TextFieldState(initialConfig.mldsa65Verify ?: "")
    val echConfigList = TextFieldState(initialConfig.echConfigList ?: "")
    val verifyPeerCertByName = TextFieldState(initialConfig.verifyPeerCertByName ?: "")
    val pinnedCA256 = TextFieldState(initialConfig.pinnedCA256 ?: "")

    fun toProfileItem(initialConfig: ProfileItem): ProfileItem {
        val isVmess = configType == EConfigType.VMESS
        val isVless = configType == EConfigType.VLESS
        val isShadowsocks = configType == EConfigType.SHADOWSOCKS
        val isSocksOrHttp = configType == EConfigType.SOCKS || configType == EConfigType.HTTP
        val isWireguard = configType == EConfigType.WIREGUARD
        val isMasque = configType == EConfigType.MASQUE
        val isHysteria2 = configType == EConfigType.HYSTERIA2
        val isXdrive = network == NetworkType.XDRIVE.type

        return initialConfig.copy(
            configType = configType,
            remarks = remarks.text.toString(),
            server = address.text.toString(),
            serverPort = port.text.toString(),
            password = password.text.toString(),
            method = when {
                isVmess || isShadowsocks -> method
                isVless -> encryption.text.toString()
                else -> null
            },
            flow = if (isVless) flow else null,
            username = if (isSocksOrHttp) username.text.toString() else null,
            secretKey = if (isWireguard || isMasque) secretKey.text.toString() else null,
            publicKey = if (isWireguard || isMasque || streamSecurity == REALITY) publicKey.text.toString() else null,
            preSharedKey = if (isWireguard) preSharedKey.text.toString() else null,
            reserved = if (isWireguard) reserved.text.toString() else null,
            localAddress = if (isWireguard || isMasque) localAddress.text.toString() else null,
            mtu = if (isWireguard) mtu.text.toString().toIntOrNull() else null,
            remoteDNS = if (isWireguard || isMasque) remoteDNS.text.toString() else null,
            obfs = if (isHysteria2) obfs.nullIfBlank() else null,
            obfsPassword = if (isHysteria2) obfsPassword.text.toString() else null,
            minPacketSize = if (isHysteria2) minPacketSize.text.toString().nullIfBlank() else null,
            maxPacketSize = if (isHysteria2) maxPacketSize.text.toString().nullIfBlank() else null,
            portHopping = if (isHysteria2) portHopping.text.toString() else null,
            portHoppingInterval = if (isHysteria2) portHoppingInterval.text.toString() else null,
            bandwidthDown = if (isHysteria2) bandwidthDown.text.toString() else null,
            bandwidthUp = if (isHysteria2) bandwidthUp.text.toString() else null,
            network = network,
            headerType = headerType,
            mode = mode.nullIfBlank(),
            xhttpMode = xhttpMode.nullIfBlank(),
            serviceName = serviceName.text.toString().nullIfBlank(),
            authority = authority.text.toString().nullIfBlank(),
            host = host.text.toString(),
            path = path.text.toString(),
            headers = if (isMasque) headers.text.toString().nullIfBlank() else null,
            xhttpExtra = if (network == NetworkType.XHTTP.type) xhttpExtra.text.toString().nullIfBlank() else null,
            xdriveService = if (isXdrive) xdriveService.ifBlank { XDRIVE_SERVICE_GOOGLE_DRIVE } else null,
            xdriveSecrets = if (isXdrive) xdriveSecrets.text.toString().nullIfBlank() else null,
            xdriveExtra = if (isXdrive) xdriveExtra.text.toString().nullIfBlank() else null,
            finalMask = finalMask.text.toString().nullIfBlank(),
            seed = seed.text.toString().nullIfBlank(),
            kcpMtu = kcpMtu.text.toString().toIntOrNull(),
            kcpTti = kcpTti.text.toString().toIntOrNull(),
            browserDialerMode = if (network == NetworkType.WS.type || network == NetworkType.XHTTP.type) {
                browserDialerMode.nullIfBlank()
            } else {
                null
            },
            security = streamSecurity,
            sni = sni.text.toString(),
            insecure = allowInsecure,
            fingerPrint = fingerPrint,
            alpn = alpn,
            shortId = shortId.text.toString(),
            spiderX = spiderX.text.toString(),
            mldsa65Verify = mldsa65Verify.text.toString(),
            echConfigList = echConfigList.text.toString(),
            verifyPeerCertByName = verifyPeerCertByName.text.toString(),
            pinnedCA256 = pinnedCA256.text.toString()
        )
    }

    companion object {
        // A configuration change is not a save: keep raw numbers and temporarily inactive fields.
        val Saver = mapSaver<TvOutboundDraft>(
            save = { draft ->
                mapOf(
                    "profile" to JsonUtil.toJson(draft.toProfileItem(ProfileItem.create(draft.configType))),
                    "mtu" to draft.mtu.text.toString(),
                    "kcpMtu" to draft.kcpMtu.text.toString(),
                    "kcpTti" to draft.kcpTti.text.toString(),
                    "publicKey" to draft.publicKey.text.toString(),
                    "xhttpExtra" to draft.xhttpExtra.text.toString(),
                    "xdriveService" to draft.xdriveService,
                    "xdriveSecrets" to draft.xdriveSecrets.text.toString(),
                    "xdriveExtra" to draft.xdriveExtra.text.toString(),
                    "browserDialerMode" to draft.browserDialerMode
                )
            },
            restore = { saved ->
                JsonUtil.fromJsonSafe(saved["profile"] as String, ProfileItem::class.java)?.let { profile ->
                    TvOutboundDraft(profile).apply {
                        mtu.setTextAndPlaceCursorAtEnd(saved["mtu"] as String)
                        kcpMtu.setTextAndPlaceCursorAtEnd(saved["kcpMtu"] as String)
                        kcpTti.setTextAndPlaceCursorAtEnd(saved["kcpTti"] as String)
                        publicKey.setTextAndPlaceCursorAtEnd(saved["publicKey"] as String)
                        xhttpExtra.setTextAndPlaceCursorAtEnd(saved["xhttpExtra"] as String)
                        xdriveService = saved["xdriveService"] as String
                        xdriveSecrets.setTextAndPlaceCursorAtEnd(saved["xdriveSecrets"] as String)
                        xdriveExtra.setTextAndPlaceCursorAtEnd(saved["xdriveExtra"] as String)
                        browserDialerMode = saved["browserDialerMode"] as String
                    }
                }
            }
        )
    }
}
