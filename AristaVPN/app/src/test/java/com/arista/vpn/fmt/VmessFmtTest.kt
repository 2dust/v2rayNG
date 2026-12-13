package com.arista.vpn.fmt

import android.text.TextUtils
import android.util.Base64
import android.util.Log
import com.arista.vpn.AppConfig
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.enums.EConfigType
import com.arista.vpn.util.LogUtil
import com.arista.vpn.util.Utils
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

class VmessFmtTest {

    private lateinit var mockBase64: MockedStatic<Base64>
    private lateinit var mockTextUtils: MockedStatic<TextUtils>
    private lateinit var mockLog: MockedStatic<Log>

    @BeforeEach
    fun setUp() {
        val field = LogUtil::class.java.getDeclaredField("cachedMinPriority")
        field.isAccessible = true
        field.setInt(LogUtil, Log.VERBOSE)

        mockBase64 = mockStatic(Base64::class.java)
        mockBase64.`when`<ByteArray> {
            Base64.decode(Mockito.anyString(), Mockito.anyInt())
        }.thenAnswer { invocation ->
            val input = (invocation.arguments[0] as String).replace('+', '-').replace('/', '_')
            try {
                JavaBase64.getUrlDecoder().decode(input)
            } catch (_: Exception) {
                ByteArray(0)
            }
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

        mockTextUtils = mockStatic(TextUtils::class.java)
        mockTextUtils.`when`<Boolean> { TextUtils.isEmpty(Mockito.any()) }.thenAnswer { invocation ->
            val cs = invocation.arguments[0] as? CharSequence
            cs.isNullOrEmpty()
        }

        mockLog = mockStatic(Log::class.java)
    }

    @AfterEach
    fun tearDown() {
        mockBase64.close()
        mockTextUtils.close()
        mockLog.close()
    }

    @Test
    fun parseBase64VmessJson() {
        val json = """
            {
                "v": "2",
                "ps": "MyVmess",
                "add": "vmess.example.com",
                "port": "443",
                "id": "uuid-1234",
                "aid": "0",
                "scy": "auto",
                "net": "ws",
                "type": "none",
                "host": "vmess.example.com",
                "path": "/vmess",
                "tls": "tls",
                "sni": "vmess.example.com",
                "insecure": "1"
            }
        """.trimIndent()
        val base64Str = AppConfig.VMESS + Utils.encode(json)
        val profile = VmessFmt.parse(base64Str)

        assertNotNull(profile)
        profile!!
        assertEquals(EConfigType.VMESS, profile.configType)
        assertEquals("vmess.example.com", profile.server)
        assertEquals("443", profile.serverPort)
        assertEquals("uuid-1234", profile.password)
        assertEquals("auto", profile.method)
        assertEquals("ws", profile.network)
        assertEquals("vmess.example.com", profile.host)
        assertEquals("/vmess", profile.path)
        assertEquals("tls", profile.security)
        assertEquals("vmess.example.com", profile.sni)
        assertEquals(true, profile.insecure)
        assertEquals("MyVmess", profile.remarks)
    }

    @Test
    fun parseVmessStdUri() {
        val uri = "vmess://uuid-1234@vmess.example.com:443?type=ws&security=tls&path=%2Fws#MyStdVmess"
        val profile = VmessFmt.parse(uri)

        assertNotNull(profile)
        profile!!
        assertEquals(EConfigType.VMESS, profile.configType)
        assertEquals("vmess.example.com", profile.server)
        assertEquals("443", profile.serverPort)
        assertEquals("uuid-1234", profile.password)
        assertEquals("ws", profile.network)
        assertEquals("tls", profile.security)
        assertEquals("/ws", profile.path)
        assertEquals("MyStdVmess", profile.remarks)
    }

    @Test
    fun parseInvalidBase64ReturnsNull() {
        val uri = "vmess://invalid-base64-content!!!"
        val profile = VmessFmt.parse(uri)

        assertNull(profile)
    }

    @Test
    fun vmessRoundTrip() {
        val original = ProfileItem.create(EConfigType.VMESS).apply {
            server = "vmess.example.com"
            serverPort = "443"
            password = "uuid-5678"
            method = "auto"
            network = "ws"
            host = "vmess.example.com"
            path = "/vmess-path"
            security = "tls"
            sni = "vmess.example.com"
            insecure = false
            remarks = "Vmess RoundTrip"
        }

        val exportedBase64 = AppConfig.VMESS + VmessFmt.toUri(original)
        val reparsed = VmessFmt.parse(exportedBase64)

        assertNotNull(reparsed)
        reparsed!!
        assertEquals(original.server, reparsed.server)
        assertEquals(original.serverPort, reparsed.serverPort)
        assertEquals(original.password, reparsed.password)
        assertEquals(original.method, reparsed.method)
        assertEquals(original.network, reparsed.network)
        assertEquals(original.host, reparsed.host)
        assertEquals(original.path, reparsed.path)
        assertEquals(original.security, reparsed.security)
        assertEquals(original.sni, reparsed.sni)
        assertEquals(original.remarks, reparsed.remarks)
    }
}
