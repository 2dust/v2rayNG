package com.arista.vpn.fmt

import com.arista.vpn.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Test

class CustomFmtTest {

    @Test
    fun parseCustomJsonConfig() {
        val json = """
            {
                "remarks": "My Custom Server",
                "outbounds": [
                    {
                        "tag": "proxy",
                        "protocol": "socks",
                        "settings": {
                            "address": "custom.example.com",
                            "port": 1080
                        }
                    }
                ]
            }
        """.trimIndent()

        val profile = CustomFmt.parse(json)

        assertNotNull(profile)
        assertEquals(EConfigType.CUSTOM, profile.configType)
        assertEquals("My Custom Server", profile.remarks)
        assertEquals("custom.example.com", profile.server)
        assertEquals("1080", profile.serverPort)
    }

    @Test
    fun parseEmptyOutboundsDefaultsRemarks() {
        val json = """
            {
                "outbounds": []
            }
        """.trimIndent()
        val profile = CustomFmt.parse(json)

        assertNotNull(profile)
        assertEquals(EConfigType.CUSTOM, profile.configType)
        assertNotNull(profile.remarks)
        assertEquals(null, profile.server)
        assertEquals(null, profile.serverPort)
    }
}
