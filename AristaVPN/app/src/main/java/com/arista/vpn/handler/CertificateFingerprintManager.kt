package com.arista.vpn.handler

import com.arista.vpn.AppConfig
import com.arista.vpn.dto.CertSha256Request
import com.arista.vpn.dto.CertSha256Result
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.enums.EConfigType
import com.arista.vpn.util.HttpUtil
import com.arista.vpn.util.JsonUtil
import com.arista.vpn.util.LogUtil
import com.arista.vpn.util.Utils
import com.arista.nativecore.aristacore.Aristacore as NativeCore

object CertificateFingerprintManager {
    private const val TIMEOUT_MS = 5000L

    fun fetchForManualFill(profile: ProfileItem): String? {
        val request = buildRequest(profile) ?: return null
        // alpn can be "h2,http/1.1" so need to split by parts
        val alpn = profile.alpn.orEmpty().split(",").map { it.trim() }
        val useQuic = profile.configType == EConfigType.HYSTERIA2 ||
                (profile.configType == EConfigType.MASQUE && ("h2" !in alpn || "h3" in alpn))
        val result = if (useQuic) {
            fetch("quic", request) { NativeCore.fetchQuicCertSha256(it) }
        } else {
            fetch("tls", request) { NativeCore.fetchTlsCertSha256(it) }
        }

        return result
            ?.takeIf { it.error.isBlank() }
            ?.sha256
            ?.takeIf { it.isNotBlank() }
    }

    internal fun buildRequest(
        profile: ProfileItem,
        resolveAddress: (String) -> String = ::resolveDialAddress,
    ): CertSha256Request? {
        if (!isFetchable(profile)) return null

        val server = profile.server?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val portText = profile.serverPort.orEmpty().trim()
        val port = if (portText.isEmpty()) {
            AppConfig.DEFAULT_PORT
        } else {
            portText.toIntOrNull()?.takeIf { it in 1..65535 } ?: return null
        }

        return CertSha256Request(
            address = resolveAddress(server),
            port = port,
            serverName = inferServerName(profile) ?: server.takeUnless(Utils::isPureIpAddress),
            timeoutMs = TIMEOUT_MS,
        )
    }

    private fun isFetchable(profile: ProfileItem): Boolean {
        return profile.configType == EConfigType.HYSTERIA2 || profile.security == AppConfig.TLS
    }

    private fun fetch(
        type: String,
        request: CertSha256Request,
        fetcher: (String) -> String,
    ): CertSha256Result? {
        return try {
            JsonUtil.fromJsonSafe(fetcher(JsonUtil.toJson(request)), CertSha256Result::class.java)
        } catch (e: UnsatisfiedLinkError) {
            LogUtil.e(AppConfig.TAG, "Fetch $type cert SHA-256 API missing in native core", e)
            null
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Fetch $type cert SHA-256 failed", e)
            null
        }
    }

    private fun resolveDialAddress(server: String): String {
        if (Utils.isPureIpAddress(server) || !Utils.isDomainName(server)) return server

        val preferIpv6 = MmkvManager.decodeSettingsBool(AppConfig.PREF_PREFER_IPV6, false)
        return HttpUtil.resolveHostToIP(server, preferIpv6)
            ?.firstOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: server
    }

    private fun inferServerName(profile: ProfileItem): String? {
        val sni = profile.sni?.trim()?.takeIf { it.isNotEmpty() }
        return sni?.takeUnless { Utils.isPureIpAddress(it) }
    }
}
