package com.arista.vpn.handler

import com.arista.vpn.util.Utils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DnsServerListTest {

    private val isIpOrCoreDns: (String) -> Boolean = { Utils.isPureIpAddress(it) || Utils.isCoreDNSAddress(it) }

    @Test
    fun keepsEntriesSeparatedByCommaAndSpace() {
        assertEquals(
            listOf("223.5.5.5", "119.29.29.29"),
            SettingsManager.parseDnsServers("223.5.5.5, 119.29.29.29", isIpOrCoreDns)
        )
    }

    @Test
    fun trimsSurroundingWhitespaceForUrlsAndIps() {
        assertEquals(
            listOf("https://dns.google/dns-query", "1.1.1.1"),
            SettingsManager.parseDnsServers(" https://dns.google/dns-query ,\t1.1.1.1 ", isIpOrCoreDns)
        )
    }

    @Test
    fun dropsBlankAndInvalidEntries() {
        assertEquals(
            listOf("8.8.8.8"),
            SettingsManager.parseDnsServers("8.8.8.8,, not-a-dns", isIpOrCoreDns)
        )
        assertEquals(emptyList<String>(), SettingsManager.parseDnsServers(" , ", isIpOrCoreDns))
    }

    @Test
    fun vpnDnsOnlyAcceptsPureIpAddresses() {
        assertEquals(
            listOf("1.1.1.1", "2606:4700:4700::1111"),
            SettingsManager.parseDnsServers("1.1.1.1, https://x.test, 2606:4700:4700::1111") { Utils.isPureIpAddress(it) }
        )
    }
}
