package com.arista.vpn.fmt

import com.arista.vpn.AppConfig
import com.arista.vpn.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CustomOutboundFmtTest {

    @Test
    fun parseCustomOutboundJson() {
        val json = """
            {
                "tag": "my-outbound-tag",
                "protocol": "freedom",
                "settings": {}
            }
        """.trimIndent()

        val result = CustomOutboundFmt.parse(json)
        val profile = result.first
        val rawOutbound = result.second

        assertNotNull(profile)
        assertEquals(EConfigType.CUSTOM_OUTBOUND, profile.configType)
        assertEquals("my-outbound-tag", profile.remarks)
        assertTrue(rawOutbound.contains(""""tag": "${AppConfig.TAG_PROXY}""""))
    }

    @Test
    fun parseEmptyOutboundJson() {
        val json = "{}"
        val result = CustomOutboundFmt.parse(json)
        val profile = result.first
        val rawOutbound = result.second

        assertNotNull(profile)
        assertEquals(EConfigType.CUSTOM_OUTBOUND, profile.configType)
        assertNotNull(profile.remarks)
        assertTrue(rawOutbound.contains(""""tag": "${AppConfig.TAG_PROXY}""""))
    }
}
