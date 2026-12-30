package com.v2ray.ang.fmt

import android.text.TextUtils
import android.util.Log
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.Base64Util
import com.v2ray.ang.util.LogUtil
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockedStatic
import org.mockito.Mockito
import org.mockito.Mockito.mockStatic

class VmessFmtTest {

    private lateinit var mockTextUtils: MockedStatic<TextUtils>
    private lateinit var mockLog: MockedStatic<Log>

    @BeforeEach
    fun setUp() {
        val field = LogUtil::class.java.getDeclaredField("cachedMinPriority")
        field.isAccessible = true
        field.setInt(LogUtil, Log.VERBOSE)

        mockTextUtils = mockStatic(TextUtils::class.java)
        mockTextUtils.`when`<Boolean> { TextUtils.isEmpty(Mockito.any()) }.thenAnswer { invocation ->
            val cs = invocation.arguments[0] as? CharSequence
            cs.isNullOrEmpty()
        }

        mockLog = mockStatic(Log::class.java)
    }

    @AfterEach
    fun tearDown() {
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
        val base64Str = AppConfig.VMESS + Base64Util.encode(json)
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
