package com.v2ray.ang

import android.util.Base64
import com.v2ray.ang.util.Utils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.mockito.Mockito.mockStatic
import java.util.Base64 as JavaBase64

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class UtilsTest {

    @Test
    fun test_parseInt() {
        assertEquals(Utils.parseInt("1234"), 1234)
    }

    @Test
    fun test_isIpAddress() {
        assertFalse(Utils.isIpAddress("114.113.112.266"))
        assertFalse(Utils.isIpAddress("666.666.666.666"))
        assertFalse(Utils.isIpAddress("256.0.0.0"))
        assertFalse(Utils.isIpAddress("::ffff:127.0.0.0.1"))
        assertFalse(Utils.isIpAddress("baidu.com"))
        assertFalse(Utils.isIpAddress(""))

        assertTrue(Utils.isIpAddress("127.0.0.1"))
        assertTrue(Utils.isIpAddress("127.0.0.1:80"))
        assertTrue(Utils.isIpAddress("0.0.0.0/0"))
        assertTrue(Utils.isIpAddress("::1"))
        assertTrue(Utils.isIpAddress("[::1]:80"))
        assertTrue(Utils.isIpAddress("2605:2700:0:3::4713:93e3"))
        assertTrue(Utils.isIpAddress("[2605:2700:0:3::4713:93e3]:80"))
        assertTrue(Utils.isIpAddress("::ffff:192.168.173.22"))
        assertTrue(Utils.isIpAddress("[::ffff:192.168.173.22]:80"))
        assertTrue(Utils.isIpAddress("1::"))
        assertTrue(Utils.isIpAddress("::"))
        assertTrue(Utils.isIpAddress("::/0"))
        assertTrue(Utils.isIpAddress("10.24.56.0/24"))
        assertTrue(Utils.isIpAddress("2001:4321::1"))
        assertTrue(Utils.isIpAddress("240e:1234:abcd:12::6666"))
        assertTrue(Utils.isIpAddress("240e:1234:abcd:12::/64"))
    }

    @Test
    fun test_IsIpInCidr() {
        assertTrue(Utils.isIpInCidr("192.168.1.1", "192.168.1.0/24"))
        assertTrue(Utils.isIpInCidr("192.168.1.254", "192.168.1.0/24"))
        assertFalse(Utils.isIpInCidr("192.168.2.1", "192.168.1.0/24"))

        assertTrue(Utils.isIpInCidr("10.0.0.0", "10.0.0.0/8"))
        assertTrue(Utils.isIpInCidr("10.255.255.255", "10.0.0.0/8"))
        assertFalse(Utils.isIpInCidr("11.0.0.0", "10.0.0.0/8"))

        assertFalse(Utils.isIpInCidr("invalid-ip", "192.168.1.0/24"))
        assertFalse(Utils.isIpInCidr("192.168.1.1", "invalid-cidr"))
    }

    @Test
    fun test_decode_urlSafeBatchWithoutPadding() {
        val text = (1..20).joinToString("\n") { i ->
            "trojan://password@192.0.2.$i:443?allowInsecure=1&peer=example.com#$i"
        } + "\n"
        val encoded = JavaBase64.getUrlEncoder().withoutPadding().encodeToString(text.toByteArray())
        assertTrue(encoded.contains('-') || encoded.contains('_'))
        assertFalse(encoded.contains('+'))
        assertFalse(encoded.contains('/'))

        withAndroidBase64 {
            assertEquals(text, Utils.decode(encoded))
        }
    }

    @Test
    fun test_decode_standardAlphabet() {
        val text = "aes-256-gcm:s3cret+pass/word"
        val encoded = JavaBase64.getEncoder().withoutPadding().encodeToString(text.toByteArray())
        withAndroidBase64 {
            assertEquals(text, Utils.decode(encoded))
        }
    }

    @Test
    fun test_decode_promotionUrl() {
        withAndroidBase64 {
            assertEquals(
                "https://9.234456.xyz/abc.html",
                Utils.decode("aHR0cHM6Ly85LjIzNDQ1Ni54eXovYWJjLmh0bWw=")
            )
        }
    }

    @Test
    fun test_decode_mixedAlphabetIsLeftToTheCaller() {
        withAndroidBase64 {
            assertEquals("", Utils.decode("trojan://password@hyphen-host.example/path"))
            assertEquals("", Utils.decode(null))
            assertEquals("", Utils.decode(""))
        }
    }

    /**
     * Reproduces android.util.Base64: the standard alphabet skips '-' and '_' instead of
     * rejecting them, and the URL-safe alphabet skips '+' and '/'.
     */
    private fun withAndroidBase64(block: () -> Unit) {
        val mockBase64 = mockStatic(Base64::class.java)
        try {
            mockBase64.`when`<ByteArray> {
                Base64.decode(Mockito.anyString(), Mockito.anyInt())
            }.thenAnswer { invocation ->
                val input = invocation.arguments[0] as String
                val flags = invocation.arguments[1] as Int
                val urlSafe = (flags and Base64.URL_SAFE) != 0
                val filtered = if (urlSafe) {
                    input.filter { it != '+' && it != '/' }
                } else {
                    input.filter { it != '-' && it != '_' }
                }
                val decoder = if (urlSafe) JavaBase64.getUrlDecoder() else JavaBase64.getDecoder()
                decoder.decode(padBase64(filtered))
            }
            block()
        } finally {
            mockBase64.close()
        }
    }

    private fun padBase64(text: String): String {
        val stripped = text.trimEnd('=')
        val remainder = stripped.length % 4
        return if (remainder == 0) stripped else stripped + "=".repeat(4 - remainder)
    }

}