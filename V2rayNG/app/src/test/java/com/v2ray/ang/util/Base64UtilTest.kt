package com.v2ray.ang.util

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.io.encoding.Base64

class Base64UtilTest {

    @Test
    fun test_decode_urlSafeBatchWithoutPadding() {
        val text = (1..20).joinToString("\n") { i ->
            "trojan://password@192.0.2.$i:443?allowInsecure=1&peer=example.com#$i"
        } + "\n"
        val encoded = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)
            .encode(text.encodeToByteArray())
        assertTrue(encoded.contains('-') || encoded.contains('_'))
        assertFalse(encoded.contains('+'))
        assertFalse(encoded.contains('/'))
        assertEquals(text, Base64Util.decode(encoded))
    }

    @Test
    fun test_decode_standardAlphabet() {
        val text = "aes-256-gcm:s3cret+pass/word"
        val encoded = Base64Util.encode(text, removePadding = true)
        assertEquals(text, Base64Util.decode(encoded))
        assertEquals(text, Base64Util.decode(Base64Util.encode(text, removePadding = false)))
    }

    @Test
    fun test_decode_withWhitespaceBomAndExtraPadding() {
        val text = "https://9.234456.xyz/abc.html"
        val encoded = "aHR0cHM6Ly85LjIzNDQ1Ni54eXovYWJjLmh0bWw="
        assertEquals(text, Base64Util.decode(encoded))
        assertEquals(text, Base64Util.decode("\uFEFF  aHR0cHM6Ly85\r\nLjIzNDQ1Ni54eXovYWJjLmh0bWw=  "))
        assertEquals(text, Base64Util.decode("${encoded}=="))
    }

    @Test
    fun test_decode_invalidInputReturnsEmpty() {
        assertEquals("", Base64Util.decode("trojan://password@hyphen-host.example/path"))
        assertEquals("", Base64Util.decode("abc+def-ghi_jkl/"))
        assertEquals("", Base64Util.decode(null))
        assertEquals("", Base64Util.decode(""))
        assertEquals("", Base64Util.decode("   \r\n  "))
        assertEquals("", Base64Util.decode("\uFEFF"))
        assertEquals("", Base64Util.decode("==="))
    }
}
