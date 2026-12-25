package com.v2ray.ang.service

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.v2ray.ang.AppConfig
import com.v2ray.ang.handler.MmkvManager

internal object PhysicalDns {
    fun enabled() = MmkvManager.decodeSettingsBool(AppConfig.PREF_NETWORK_DNS)

    // Capture before VpnService.establish(). Once connected, use NetworkMonitor's upstream.
    fun snapshot(context: Context): List<String> {
        if (!enabled()) return emptyList()
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val network = cm.activeNetwork ?: return emptyList()
        val caps = cm.getNetworkCapabilities(network) ?: return emptyList()
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return emptyList()
        return networkDnsAddresses(cm.getLinkProperties(network)?.dnsServers.orEmpty())
    }
}
