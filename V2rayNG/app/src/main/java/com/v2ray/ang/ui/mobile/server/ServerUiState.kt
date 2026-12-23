package com.v2ray.ang.ui.mobile.server

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.DEFAULT_PORT
import com.v2ray.ang.AppConfig.MASQUE_LOCAL_ADDRESS_V4
import com.v2ray.ang.AppConfig.MASQUE_LOCAL_ADDRESS_V6
import com.v2ray.ang.AppConfig.MASQUE_LOCAL_REMOTE_DNS
import com.v2ray.ang.AppConfig.REALITY
import com.v2ray.ang.AppConfig.WIREGUARD_LOCAL_ADDRESS_V4
import com.v2ray.ang.AppConfig.WIREGUARD_LOCAL_ADDRESS_V6
import com.v2ray.ang.AppConfig.WIREGUARD_LOCAL_MTU
import com.v2ray.ang.AppConfig.WIREGUARD_LOCAL_REMOTE_DNS
import com.v2ray.ang.AppConfig.XDRIVE_SERVICE_GOOGLE_DRIVE
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.extension.nullIfBlank
import com.v2ray.ang.util.JsonUtil

class ServerUiState(
    configType: EConfigType,
    remarks: String = "",
    address: String = "",
    port: String = DEFAULT_PORT.toString(),
    password: String = "",
    method: String = "",
    flow: String = "",
    encryption: String = "",
    username: String = "",
    muxEnabled: Boolean = false,
    muxMaxInnerConns: Int = AppConfig.DEFAULT_MUX_MAX_INNER_CONNS.toInt(),
    muxXudpMaxInnerConns: Int = AppConfig.DEFAULT_MUX_XUDP_MAX_INNER_CONNS.toInt(),
    muxXudpProxyUDP443: String = "",
    muxMaxReuseTimes: Int? = null,
    muxXudpMaxReuseTimes: Int? = null,
    secretKey: String = "",
    publicKey: String = "",
    preSharedKey: String = "",
    reserved: String = "0,0,0",
    localAddress: String = if (configType == EConfigType.MASQUE) "$MASQUE_LOCAL_ADDRESS_V4,$MASQUE_LOCAL_ADDRESS_V6" else "$WIREGUARD_LOCAL_ADDRESS_V4,$WIREGUARD_LOCAL_ADDRESS_V6",
    mtu: String = WIREGUARD_LOCAL_MTU,
    obfs: String = "",
    remoteDNS: String = if (configType == EConfigType.MASQUE) MASQUE_LOCAL_REMOTE_DNS else WIREGUARD_LOCAL_REMOTE_DNS,
    obfsPassword: String = "",
    minPacketSize: String = "",
    maxPacketSize: String = "",
    portHopping: String = "",
    portHoppingInterval: String = "",
    bandwidthDown: String = "",
    bandwidthUp: String = "",
    network: String = NetworkType.TCP.type,
    headerType: String = "none",
    mode: String = "",
    xhttpMode: String = "",
    serviceName: String = "",
    authority: String = "",
    host: String = "",
    path: String = "",
    headers: String = "",
    xhttpExtra: String = "",
    xdriveService: String = "",
    xdriveSecrets: String = "",
    xdriveExtra: String = "",
    finalMask: String = "",
    seed: String = "",
    kcpMtu: String = "",
    kcpTti: String = "",
    browserDialerMode: String = "",
    streamSecurity: String = "",
    sni: String = "",
    allowInsecure: Boolean = false,
    fingerPrint: String = "",
    alpn: String = "",
    publicKeyReality: String = "",
    shortId: String = "",
    spiderX: String = "",
    mldsa65Verify: String = "",
    echConfigList: String = "",
    verifyPeerCertByName: String = "",
    pinnedCA256: String = "",
    isFetchingCert: Boolean = false
) {
    var configType by mutableStateOf(configType)
    var remarks by mutableStateOf(remarks)
    var address by mutableStateOf(address)
    var port by mutableStateOf(port)
    var password by mutableStateOf(password)
    var method by mutableStateOf(method)
    var flow by mutableStateOf(flow)
    var encryption by mutableStateOf(encryption)
    var username by mutableStateOf(username)
    var muxEnabled by mutableStateOf(muxEnabled)
    var muxMaxInnerConns by mutableStateOf(muxMaxInnerConns)
    var muxXudpMaxInnerConns by mutableStateOf(muxXudpMaxInnerConns)
    var muxXudpProxyUDP443 by mutableStateOf(muxXudpProxyUDP443)
    var muxMaxReuseTimes by mutableStateOf(muxMaxReuseTimes)
    var muxXudpMaxReuseTimes by mutableStateOf(muxXudpMaxReuseTimes)
    var secretKey by mutableStateOf(secretKey)
    var publicKey by mutableStateOf(publicKey)
    var preSharedKey by mutableStateOf(preSharedKey)
    var reserved by mutableStateOf(reserved)
    var localAddress by mutableStateOf(localAddress)
    var mtu by mutableStateOf(mtu)
    var remoteDNS by mutableStateOf(remoteDNS)
    var obfs by mutableStateOf(obfs)
    var obfsPassword by mutableStateOf(obfsPassword)
    var minPacketSize by mutableStateOf(minPacketSize)
    var maxPacketSize by mutableStateOf(maxPacketSize)
    var portHopping by mutableStateOf(portHopping)
    var portHoppingInterval by mutableStateOf(portHoppingInterval)
    var bandwidthDown by mutableStateOf(bandwidthDown)
    var bandwidthUp by mutableStateOf(bandwidthUp)
    var network by mutableStateOf(network)
    var headerType by mutableStateOf(headerType)
    var mode by mutableStateOf(mode)
    var xhttpMode by mutableStateOf(xhttpMode)
    var serviceName by mutableStateOf(serviceName)
    var authority by mutableStateOf(authority)
    var host by mutableStateOf(host)
    var path by mutableStateOf(path)
    var headers by mutableStateOf(headers)
    var xhttpExtra by mutableStateOf(xhttpExtra)
    var xdriveService by mutableStateOf(xdriveService)
    var xdriveSecrets by mutableStateOf(xdriveSecrets)
    var xdriveExtra by mutableStateOf(xdriveExtra)
    var finalMask by mutableStateOf(finalMask)
    var seed by mutableStateOf(seed)
    var kcpMtu by mutableStateOf(kcpMtu)
    var kcpTti by mutableStateOf(kcpTti)
    var browserDialerMode by mutableStateOf(browserDialerMode)
    var streamSecurity by mutableStateOf(streamSecurity)
    var sni by mutableStateOf(sni)
    var allowInsecure by mutableStateOf(allowInsecure)
    var fingerPrint by mutableStateOf(fingerPrint)
    var alpn by mutableStateOf(alpn)
    var publicKeyReality by mutableStateOf(publicKeyReality)
    var shortId by mutableStateOf(shortId)
    var spiderX by mutableStateOf(spiderX)
    var mldsa65Verify by mutableStateOf(mldsa65Verify)
    var echConfigList by mutableStateOf(echConfigList)
    var verifyPeerCertByName by mutableStateOf(verifyPeerCertByName)
    var pinnedCA256 by mutableStateOf(pinnedCA256)
    var isFetchingCert by mutableStateOf(isFetchingCert)

    var isRemarksError by mutableStateOf(false)
    var isAddressError by mutableStateOf(false)
    var isPortError by mutableStateOf(false)
    var isPasswordError by mutableStateOf(false)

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
            remarks = remarks,
            server = address,
            serverPort = port,
            password = password,
            method = when {
                isVmess || isShadowsocks -> method
                isVless -> encryption
                else -> null
            },
            flow = if (isVless) flow else null,
            username = if (isSocksOrHttp) username else null,
            muxEnabled = muxEnabled,
            muxMaxInnerConns = muxMaxInnerConns,
            muxXudpMaxInnerConns = muxXudpMaxInnerConns,
            muxXudpProxyUDP443 = muxXudpProxyUDP443,
            muxMaxReuseTimes = muxMaxReuseTimes,
            muxXudpMaxReuseTimes = muxXudpMaxReuseTimes,
            secretKey = if (isWireguard || isMasque) secretKey else null,
            publicKey = when {
                isWireguard || isMasque -> publicKey
                streamSecurity == REALITY -> publicKeyReality
                else -> null
            },
            preSharedKey = if (isWireguard) preSharedKey else null,
            reserved = if (isWireguard) reserved else null,
            localAddress = if (isWireguard || isMasque) localAddress else null,
            mtu = if (isWireguard) mtu.toIntOrNull() else null,
            remoteDNS = if (isWireguard || isMasque) remoteDNS else null,
            obfs = if (isHysteria2) obfs.nullIfBlank() else null,
            obfsPassword = if (isHysteria2) obfsPassword else null,
            minPacketSize = if (isHysteria2) minPacketSize.nullIfBlank() else null,
            maxPacketSize = if (isHysteria2) maxPacketSize.nullIfBlank() else null,
            portHopping = if (isHysteria2) portHopping else null,
            portHoppingInterval = if (isHysteria2) portHoppingInterval else null,
            bandwidthDown = if (isHysteria2) bandwidthDown else null,
            bandwidthUp = if (isHysteria2) bandwidthUp else null,
            network = network,
            headerType = headerType,
            mode = mode.nullIfBlank(),
            xhttpMode = xhttpMode.nullIfBlank(),
            serviceName = serviceName.nullIfBlank(),
            authority = authority.nullIfBlank(),
            host = host,
            path = path,
            headers = if (isMasque) headers.nullIfBlank() else null,
            xhttpExtra = if (network == NetworkType.XHTTP.type) xhttpExtra.nullIfBlank() else null,
            xdriveService = if (isXdrive) xdriveService.ifBlank { XDRIVE_SERVICE_GOOGLE_DRIVE } else null,
            xdriveSecrets = if (isXdrive) xdriveSecrets.nullIfBlank() else null,
            xdriveExtra = if (isXdrive) xdriveExtra.nullIfBlank() else null,
            finalMask = finalMask.nullIfBlank(),
            seed = seed.nullIfBlank(),
            kcpMtu = kcpMtu.toIntOrNull(),
            kcpTti = kcpTti.toIntOrNull(),
            browserDialerMode = if (network in listOf(NetworkType.WS.type, NetworkType.XHTTP.type)) {
                browserDialerMode.nullIfBlank()
            } else {
                null
            },
            security = streamSecurity,
            sni = sni,
            insecure = allowInsecure,
            fingerPrint = fingerPrint,
            alpn = alpn,
            shortId = shortId,
            spiderX = spiderX,
            mldsa65Verify = mldsa65Verify,
            echConfigList = echConfigList,
            verifyPeerCertByName = verifyPeerCertByName,
            pinnedCA256 = pinnedCA256
        )
    }

    // Preserve temporarily hidden fields without changing what a permanent save writes.
    private fun draftSnapshot() = toProfileItem(ProfileItem.create(configType)).also { draft ->
        if (draft.publicKey == null) draft.publicKey = publicKeyReality
        draft.xhttpExtra = xhttpExtra
        draft.xdriveService = xdriveService
        draft.xdriveSecrets = xdriveSecrets
        draft.xdriveExtra = xdriveExtra
        draft.browserDialerMode = browserDialerMode
    }

    companion object {
        fun fromProfileItem(
            initialConfig: ProfileItem
        ): ServerUiState =
            ServerUiState(
                configType = initialConfig.configType,
                remarks = initialConfig.remarks,
                address = initialConfig.server ?: "",
                port = initialConfig.serverPort ?: DEFAULT_PORT.toString(),
                password = initialConfig.password ?: "",
                method = initialConfig.method ?: "",
                flow = initialConfig.flow ?: "",
                encryption = initialConfig.method ?: "",
                username = initialConfig.username ?: "",
                muxEnabled = initialConfig.muxEnabled == true,
                muxMaxInnerConns = initialConfig.muxMaxInnerConns ?: AppConfig.DEFAULT_MUX_MAX_INNER_CONNS.toInt(),
                muxXudpMaxInnerConns = initialConfig.muxXudpMaxInnerConns ?: AppConfig.DEFAULT_MUX_XUDP_MAX_INNER_CONNS.toInt(),
                muxXudpProxyUDP443 = initialConfig.muxXudpProxyUDP443
                    ?.takeIf { it == "reject" || it == "allow" || it == "skip" }.orEmpty(),
                muxMaxReuseTimes = initialConfig.muxMaxReuseTimes,
                muxXudpMaxReuseTimes = initialConfig.muxXudpMaxReuseTimes,
                secretKey = initialConfig.secretKey ?: "",
                publicKey = initialConfig.publicKey ?: "",
                preSharedKey = initialConfig.preSharedKey ?: "",
                reserved = initialConfig.reserved ?: "0,0,0",
                localAddress = initialConfig.localAddress ?: "",
                mtu = initialConfig.mtu?.toString() ?: WIREGUARD_LOCAL_MTU,
                remoteDNS = initialConfig.remoteDNS ?: "",
                obfs = initialConfig.obfs ?: "",
                obfsPassword = initialConfig.obfsPassword ?: "",
                minPacketSize = initialConfig.minPacketSize ?: "",
                maxPacketSize = initialConfig.maxPacketSize ?: "",
                portHopping = initialConfig.portHopping ?: "",
                portHoppingInterval = initialConfig.portHoppingInterval ?: "",
                bandwidthDown = initialConfig.bandwidthDown ?: "",
                bandwidthUp = initialConfig.bandwidthUp ?: "",
                network = initialConfig.network ?: NetworkType.TCP.type,
                headerType = initialConfig.headerType ?: "none",
                mode = initialConfig.mode ?: "",
                xhttpMode = initialConfig.xhttpMode ?: "",
                serviceName = initialConfig.serviceName ?: "",
                authority = initialConfig.authority ?: "",
                host = initialConfig.host ?: "",
                path = initialConfig.path ?: "",
                headers = initialConfig.headers ?: "",
                xhttpExtra = initialConfig.xhttpExtra ?: "",
                xdriveService = initialConfig.xdriveService ?: "",
                xdriveSecrets = initialConfig.xdriveSecrets ?: "",
                xdriveExtra = initialConfig.xdriveExtra ?: "",
                finalMask = initialConfig.finalMask ?: "",
                seed = initialConfig.seed ?: "",
                kcpMtu = initialConfig.kcpMtu?.toString() ?: "",
                kcpTti = initialConfig.kcpTti?.toString() ?: "",
                browserDialerMode = initialConfig.browserDialerMode ?: "",
                streamSecurity = initialConfig.security ?: "",
                sni = initialConfig.sni ?: "",
                allowInsecure = initialConfig.insecure == true,
                fingerPrint = initialConfig.fingerPrint ?: "",
                alpn = initialConfig.alpn ?: "",
                publicKeyReality = initialConfig.publicKey ?: "",
                shortId = initialConfig.shortId ?: "",
                spiderX = initialConfig.spiderX ?: "",
                mldsa65Verify = initialConfig.mldsa65Verify ?: "",
                echConfigList = initialConfig.echConfigList ?: "",
                verifyPeerCertByName = initialConfig.verifyPeerCertByName ?: "",
                pinnedCA256 = initialConfig.pinnedCA256 ?: ""
            )

        fun from(
            initialConfig: ProfileItem
        ): ServerUiState = fromProfileItem(initialConfig)

        // ProfileItem stores these three text inputs as integers, losing empty or unfinished values.
        val Saver = listSaver<ServerUiState, String>(
            save = { listOf(JsonUtil.toJson(it.draftSnapshot()), it.mtu, it.kcpMtu, it.kcpTti) },
            restore = { (json, mtuText, kcpMtuText, kcpTtiText) ->
                JsonUtil.fromJsonSafe(json, ProfileItem::class.java)?.let { profile ->
                    fromProfileItem(profile).apply {
                        mtu = mtuText
                        kcpMtu = kcpMtuText
                        kcpTti = kcpTtiText
                    }
                }
            }
        )
    }
}
