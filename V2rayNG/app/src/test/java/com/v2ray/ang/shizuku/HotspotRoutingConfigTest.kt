package com.v2ray.ang.shizuku

import com.google.gson.JsonParser
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.HotspotRoutingSnapshot
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayOutputStream
import java.io.ObjectOutputStream

class HotspotRoutingConfigTest {

    @Test
    fun nativeEngineKeepsOnlyTheTunInbound() {
        val runningConfig = """
            {
              "inbounds": [
                {"tag": "socks", "protocol": "socks"},
                {"tag": "tun", "protocol": "tun"}
              ],
              "outbounds": [{"tag": "proxy", "protocol": "freedom"}],
              "dns": {"servers": [
                {"address": "192.0.2.53", "domains": ["domain:example.com"], "finalQuery": true},
                "https://dns.example/dns-query"
              ]},
              "routing": {"domainStrategy": "AsIs"}
            }
        """.trimIndent()
        val config = HotspotRoutingConfig.engineContentFromSnapshot(HotspotRoutingSnapshot(running = true, vpnMode = true), runningConfig)

        val expected = JsonParser.parseString(runningConfig).asJsonObject
        expected.getAsJsonArray("inbounds").remove(0)
        assertEquals(expected, JsonParser.parseString(config))
    }

    @Test
    fun hevEngineUsesTheRunningSnapshotSettings() {
        val snapshot = HotspotRoutingSnapshot(
            running = true,
            vpnMode = true,
            useHev = true,
            socksPort = 10808,
            socksUsername = "user",
            socksPassword = "password",
            mtu = 1500,
            hevTcpTimeoutSeconds = 5,
            hevUdpTimeoutSeconds = 7,
            hevLogLevel = "warn",
        )
        val config = HotspotRoutingConfig.engineContentFromSnapshot(snapshot, "")

        assertTrue(config.contains("port: 10808"))
        assertTrue(config.contains("username: 'user'"))
        assertTrue(config.contains("password: 'password'"))
        val broadcast = ByteArrayOutputStream()
        ObjectOutputStream(broadcast).use { it.writeObject(snapshot) }
        assertFalse(broadcast.toString("ISO-8859-1").contains("password"))
        assertTrue(config.contains("tcp-read-write-timeout: 5000"))
        assertTrue(config.contains("udp-read-write-timeout: 7000"))
        assertTrue(config.contains("log-level: 'warn'"))
        assertFalse(config.contains("  ipv6:"))

        val dualStack = HotspotRoutingConfig.engineContentFromSnapshot(snapshot.copy(ipv6Enabled = true), "")
        assertTrue(dualStack.contains("  ipv6: '${AppConfig.SHIZUKU_TUN_ADDR_V6.substringBefore('/')}'"))
    }
}
