package com.arista.vpn.fmt

import android.util.Base64
import com.arista.vpn.AppConfig
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.enums.EConfigType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.Mockito.mockStatic
import java.util.Base64 as JavaBase64

class SocksFmtTest {

    private lateinit var mockBase64: MockedStatic<Base64>

    @BeforeEach
    fun setUp() {
        mockBase64 = mockStatic(Base64::class.java)
        mockBase64.`when`<ByteArray> {
            Base64.decode(Mockito.anyString(), Mockito.anyInt())
        }.thenAnswer { invocation ->
            val input = (invocation.arguments[0] as String).replace('+', '-').replace('/', '_')
            JavaBase64.getUrlDecoder().decode(input)
        }
        mockBase64.`when`<String> {
            Base64.encodeToString(Mockito.any(), Mockito.anyInt())
        }.thenAnswer { invocation ->
            val input = invocation.arguments[0] as ByteArray
            val flags = invocation.arguments[1] as Int
            val encoder = if ((flags and Base64.URL_SAFE) != 0) {
                JavaBase64.getUrlEncoder()
            } else {
                JavaBase64.getEncoder()
            }
            val result = encoder.encodeToString(input)
            if ((flags and Base64.NO_WRAP) != 0) {
                result.replace("\r", "").replace("\n", "")
            } else {
                result
            }
        }
    }

    @AfterEach
    fun tearDown() {
        mockBase64.close()
    }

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
