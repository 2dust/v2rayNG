package com.arista.vpn.root

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RootProxyManagerTest {

    @Test
    fun `IPv6 LAN forwarding disables jumbo and TSO`() {
        val config = RootProxyManager.buildHevConfig(null, null, 10808, true, 1500, true)

        assertTrue(config.contains("  offload:\n    jumbo: false\n"))
        assertTrue(config.contains("  multi-queue: true\n"))
        assertTrue(config.contains("    tso: false\n"))
        assertFalse(config.contains("uso:"))
    }

    @Test
    fun `local root keeps default offloads and configured MTU`() {
        val config = RootProxyManager.buildHevConfig(null, null, 10808, true, 8500, false)

        assertFalse(config.contains("offload:"))
        assertTrue(config.contains("  mtu: 8500\n"))
        assertTrue(config.contains("  ipv6:"))
    }

    @Test
    fun `LAN offload guard preserves IPv4 only and quoted authentication`() {
        val config = RootProxyManager.buildHevConfig("user'name", "pa'ss", 10809, false, 1500, true)

        assertTrue(config.contains("  offload:\n    jumbo: false\n"))
        assertFalse(config.contains("tso:"))
        assertFalse(config.contains("  ipv6:"))
        assertTrue(config.contains("  port: 10809\n"))
        assertTrue(config.contains("  username: 'user''name'\n"))
        assertTrue(config.contains("  password: 'pa''ss'\n"))
    }

    @Test
    fun `single quotes are escaped in YAML scalars`() {
        assertEquals("'user''name'", "user'name".toSingleQuotedYamlScalar())
        assertEquals("'pa''''ss'", "pa''ss".toSingleQuotedYamlScalar())
    }

    @Test
    fun `multiline credentials remain inside the YAML scalar`() {
        val credential = "user\nHEVCFG\ntouch /data/local/tmp/injected"

        assertEquals("'user\nHEVCFG\ntouch /data/local/tmp/injected'", credential.toSingleQuotedYamlScalar())
    }

    @Test
    fun `tether DNS bypasses the hijack only without LAN sharing`() {
        val tether = "-m owner --uid-owner 1052 -j RETURN"
        val off = RootProxyManager.buildMangleMarking("iptables", 10100, false, false, emptyList(), false)
        val on = RootProxyManager.buildMangleMarking("iptables", 10100, false, false, emptyList(), true)

        assertTrue(off.indexOf(tether) in 0 until off.indexOf("--dport 53"))
        assertFalse(on.contains(tether))
    }

    @Test
    fun `IPv4 DNS DNAT rewrites all marked port 53 traffic including public carrier DNS`() {
        val script = RootProxyManager.buildDnsDnat(
            "iptables",
            listOf("https://cloudflare-dns.com/dns-query"),
        )

        assertTrue(script.contains("iptables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p udp --dport 53 -j DNAT --to-destination 1.1.1.1"))
        assertTrue(script.contains("iptables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p tcp --dport 53 -j DNAT --to-destination 1.1.1.1"))
        assertFalse(script.contains(" -d "))
    }

    @Test
    fun `IPv4 DNS DNAT uses first configured plain IPv4 remote DNS`() {
        val script = RootProxyManager.buildDnsDnat(
            "iptables",
            listOf("https://dns.google/dns-query", "2606:4700:4700::1111", "8.8.8.8", "1.0.0.1"),
        )

        assertTrue(script.contains("--to-destination 8.8.8.8"))
        assertFalse(script.contains("--to-destination 1.1.1.1"))
        assertFalse(script.contains(" -d "))
    }

    @Test
    fun `IPv6 DNS DNAT falls back when no plain IPv6 remote DNS is configured`() {
        val script = RootProxyManager.buildDnsDnat(
            "ip6tables",
            listOf("https://cloudflare-dns.com/dns-query", "1.1.1.1"),
        )

        assertTrue(script.contains("if ip6tables -t nat -S OUTPUT >/dev/null 2>&1; then"))
        assertTrue(script.contains("ip6tables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p udp --dport 53 -j DNAT --to-destination 2606:4700:4700::1111"))
        assertTrue(script.contains("ip6tables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p tcp --dport 53 -j DNAT --to-destination 2606:4700:4700::1111"))
        assertFalse(script.contains(" -d "))
    }

    @Test
    fun `IPv6 DNS DNAT uses first configured plain IPv6 remote DNS without CIDR filter`() {
        val script = RootProxyManager.buildDnsDnat(
            "ip6tables",
            listOf("8.8.8.8", "2001:4860:4860::8888"),
        )

        assertTrue(script.contains("ip6tables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p udp --dport 53 -j DNAT --to-destination 2001:4860:4860::8888"))
        assertTrue(script.contains("ip6tables -t nat -A CORE_DNS_OUT -m mark --mark 1 -p tcp --dport 53 -j DNAT --to-destination 2001:4860:4860::8888"))
        assertFalse(script.contains(" -d "))
    }

    @Test
    fun `empty remote DNS list falls back to default IPv4 and IPv6 resolvers`() {
        val v4 = RootProxyManager.buildDnsDnat("iptables", emptyList())
        val v6 = RootProxyManager.buildDnsDnat("ip6tables", emptyList())

        assertTrue(v4.contains("--to-destination 1.1.1.1"))
        assertTrue(v6.contains("--to-destination 2606:4700:4700::1111"))
    }

    @Test
    fun `unmarked core and bypassed app DNS stays untouched by mark-scoped DNAT`() {
        val mangle = RootProxyManager.buildMangleMarking(
            cmd = "iptables",
            appUid = 10100,
            perAppEnabled = true,
            bypassApps = true,
            selectedUids = listOf("10200"),
            lanShare = false,
        )
        val dnat = RootProxyManager.buildDnsDnat("iptables", listOf("1.1.1.1"))

        assertTrue(mangle.indexOf("-m owner --uid-owner 10100 -j RETURN") in 0 until mangle.indexOf("--dport 53"))
        assertTrue(mangle.indexOf("-m owner --uid-owner 10200 -j RETURN") in 0 until mangle.indexOf("--dport 53"))
        assertTrue(dnat.contains("-A CORE_DNS_OUT -m mark --mark 1 -p udp --dport 53 -j DNAT"))
        assertTrue(dnat.contains("-A CORE_DNS_OUT -m mark --mark 1 -p tcp --dport 53 -j DNAT"))
    }
}
