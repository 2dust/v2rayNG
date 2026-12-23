package com.v2ray.ang.fmt

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SocksFmtTest {

    @Test
    fun parseValidSocksWithCredentials() {
        val uri = "socks://user:pass@1.2.3.4:1080#MySocks"
        val profile = SocksFmt.parse(uri)

        assertNotNull(profile)
        profile!!
        assertEquals(EConfigType.SOCKS, profile.configType)
        assertEquals("1.2.3.4", profile.server)
        assertEquals("1080", profile.serverPort)
        assertEquals("user", profile.username)
        assertEquals("pass", profile.password)
        assertEquals("MySocks", profile.remarks)
    }

    @Test
    fun parseValidSocksWithoutCredentials() {
        val uri = "socks://1.2.3.4:1080#NoAuth"
        val profile = SocksFmt.parse(uri)

        assertNotNull(profile)
        profile!!
        assertEquals("1.2.3.4", profile.server)
        assertEquals("1080", profile.serverPort)
        assertEquals(null, profile.username)
        assertEquals(null, profile.password)
        assertEquals("NoAuth", profile.remarks)
    }

    @Test
    fun parseInvalidPortReturnsNull() {
        val uri = "socks://1.2.3.4:0"
        val profile = SocksFmt.parse(uri)

        assertNull(profile)
    }

    @Test
    fun socksUriRoundTrip() {
        val original = ProfileItem.create(EConfigType.SOCKS).apply {
            server = "socks.example.com"
            serverPort = "1080"
            username = "admin"
            password = "secretpassword"
            remarks = "Socks RoundTrip"
        }

        val exportedUri = AppConfig.SOCKS + SocksFmt.toUri(original)
        val reparsed = SocksFmt.parse(exportedUri)

        assertNotNull(reparsed)
        reparsed!!
        assertEquals(original.server, reparsed.server)
        assertEquals(original.serverPort, reparsed.serverPort)
        assertEquals(original.username, reparsed.username)
        assertEquals(original.password, reparsed.password)
        assertEquals(original.remarks, reparsed.remarks)
    }
}
