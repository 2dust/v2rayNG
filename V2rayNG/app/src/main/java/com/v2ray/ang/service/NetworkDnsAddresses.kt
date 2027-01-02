package com.v2ray.ang.service

import java.net.InetAddress

// Xray cannot use scoped link-local addresses without an interface.
internal fun networkDnsAddresses(servers: List<InetAddress>): List<String> =
    servers.distinct().filterNot {
        it.isAnyLocalAddress || it.isLoopbackAddress || it.isMulticastAddress ||
            (it is java.net.Inet6Address && it.isLinkLocalAddress)
    }.mapNotNull { it.hostAddress?.substringBefore('%') }

internal fun directDnsServers(enabled: Boolean, servers: List<String>, manual: () -> List<String>): List<String> =
    if (enabled && servers.isNotEmpty()) servers else manual()
