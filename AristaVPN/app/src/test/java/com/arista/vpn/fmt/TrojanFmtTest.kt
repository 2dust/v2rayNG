package com.arista.vpn.fmt

import com.arista.vpn.AppConfig
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.enums.EConfigType
import com.arista.vpn.enums.NetworkType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class TrojanFmtTest {

    @Test
    fun parseTrojanWithQueryParams() {
        val uri = "trojan://my-password@trojan.example.com:443?type=ws&security=tls&sni=trojan.example.com&host=trojan.example.com&path=%2Fws#MyTrojan"
        val profile = TrojanFmt.parse(uri)

        assertNotNull(profile)
        assertEquals(EConfigType.TROJAN, profile.configType)
        assertEquals("trojan.example.com", profile.server)
        assertEquals("443", profile.serverPort)
        assertEquals("my-password", profile.password)
        assertEquals("ws", profile.network)
        assertEquals("tls", profile.security)
        assertEquals("trojan.example.com", profile.sni)
        assertEquals("trojan.example.com", profile.host)
        assertEquals("/ws", profile.path)
        assertEquals("MyTrojan", profile.remarks)
    }

    @Test
    fun parseTrojanWithoutQueryParams() {
        val uri = "trojan://password@trojan.example.com:443"
        val profile = TrojanFmt.parse(uri)

        assertNotNull(profile)
        assertEquals("trojan.example.com", profile.server)
        assertEquals("443", profile.serverPort)
        assertEquals("password", profile.password)
        assertEquals(NetworkType.TCP.type, profile.network)
        assertEquals(AppConfig.TLS, profile.security)
        assertEquals(false, profile.insecure)
        assertEquals("none", profile.remarks)
    }

    @Test
    fun trojanUriRoundTrip() {
        val original = ProfileItem.create(EConfigType.TROJAN).apply {
            server = "trojan.example.com"
            serverPort = "443"
            password = "test-password"
            network = "ws"
            security = "tls"
            sni = "trojan.example.com"
            path = "/trojan-ws"
            remarks = "Trojan RoundTrip"
        }

        val exportedUri = AppConfig.TROJAN + TrojanFmt.toUri(original)
        val reparsed = TrojanFmt.parse(exportedUri)

        assertNotNull(reparsed)
        assertEquals(original.server, reparsed.server)
        assertEquals(original.serverPort, reparsed.serverPort)
        assertEquals(original.password, reparsed.password)
        assertEquals(original.network, reparsed.network)
        assertEquals(original.security, reparsed.security)
        assertEquals(original.sni, reparsed.sni)
        assertEquals(original.path, reparsed.path)
        assertEquals(original.remarks, reparsed.remarks)
    }
}
