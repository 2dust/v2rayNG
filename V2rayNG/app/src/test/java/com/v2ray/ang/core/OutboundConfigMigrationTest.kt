package com.v2ray.ang.core

import com.google.gson.JsonParser
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.fmt.CustomFmt
import com.v2ray.ang.fmt.CustomOutboundFmt
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class OutboundConfigMigrationTest {
    @Test
    fun legacyVlessAndVmessImportKeepsServerAndMuxSettings() {
        for (protocol in listOf("vless", "vmess")) {
            val (profile, raw) = CustomOutboundFmt.parse(
                """{
                    "tag":"legacy","protocol":"$protocol",
                    "settings":{"vnext":[{"address":"192.0.2.10","port":443,"users":[
                        {"id":"898fe446-1a5d-40ad-bcef-9756e54d59a2","security":"auto","encryption":"none","level":8}
                    ]}]},
                    "mux":{"enabled":true,"concurrency":0,"xudpConcurrency":4,"xudpProxyUDP443":"allow"}
                }"""
            )
            assertEquals("192.0.2.10", profile.server)
            assertEquals("443", profile.serverPort)
            assertEquals("legacy", profile.remarks)
            val outbound = JsonParser.parseString(raw).asJsonObject
            val settings = outbound.getAsJsonObject("settings")
            assertEquals("898fe446-1a5d-40ad-bcef-9756e54d59a2", settings["id"].asString)
            assertEquals(8, settings["level"].asInt)
            assertEquals(JsonParser.parseString("""{"maxInnerConns":128,"xudpMaxInnerConns":4,"xudpProxyUDP443":"allow"}"""),
                settings["multiplex"])
            assertFalse(outbound.has("mux"))
            assertFalse(settings.has("vnext"))
        }
    }

    @Test
    fun legacyServersFoldEndpointCredentialsIntoSettings() {
        val credentials = mapOf(
            "http" to """"users":[{"user":"alice","pass":"example"}]""",
            "socks" to """"users":[{"user":"alice","pass":"example"}]""",
            "trojan" to """"password":"example"""",
            "shadowsocks" to """"method":"aes-128-gcm","password":"example"""",
        )
        for ((protocol, fields) in credentials) {
            val outbound = OutboundConfigMigration.parseOutbound(
                """{"protocol":"$protocol","settings":{"servers":[{"address":"192.0.2.10","port":443,$fields}]}}"""
            )
            val settings = outbound.getAsJsonObject("settings")
            assertFalse(settings.has("servers"))
            assertEquals("192.0.2.10", settings["address"].asString)
            assertEquals(443, settings["port"].asInt)
            val passwordKey = if (protocol == "http" || protocol == "socks") "pass" else "password"
            assertEquals("example", settings[passwordKey].asString)
        }
    }

    @Test
    fun currentFieldsWinAndUnrelatedFieldsStayUnchanged() {
        val outbound = OutboundConfigMigration.parseOutbound(
            """{"protocol":"vless","settings":{"address":"new.example","port":443,
                "vnext":[{"address":"old.example"}],"multiplex":{"maxInnerConns":2},"reverse":{"tag":"rev"}},
                "mux":{"enabled":true,"concurrency":8},"proxySettings":{"tag":"upstream"}}"""
        )
        assertEquals(JsonParser.parseString(
            """{"protocol":"vless","settings":{"address":"new.example","port":443,
                "multiplex":{"maxInnerConns":2},"reverse":{"tag":"rev"}},"proxySettings":{"tag":"upstream"}}"""
        ), outbound)
    }

    @Test
    fun disabledMuxAndUnpooledDirectTrafficNeedNoMultiplex() {
        for (mux in listOf("""{"enabled":false,"concurrency":8}""",
            """{"enabled":true,"concurrency":-1,"xudpConcurrency":-1,"xudpProxyUDP443":"allow"}""")) {
            val outbound = OutboundConfigMigration.parseOutbound(
                """{"protocol":"vmess","settings":{"address":"192.0.2.10","port":443},"mux":$mux}"""
            )
            assertFalse(outbound.has("mux"))
            assertFalse(outbound.getAsJsonObject("settings").has("multiplex"))
        }
    }

    @Test
    fun fullConfigUsesLegacyEndpointForMetadataAndRuntimeWithoutChangingOtherSections() {
        val raw = """{"inbounds":[],"outbounds":[
            {"protocol":"http","settings":{"servers":[{"address":"proxy.example","port":8080}],"headers":{"X-Test":"a"}}},
            {"protocol":"freedom","settings":{"redirect":"localhost:8081"}}
        ],"routing":{"rules":[]}}"""
        val profile = CustomFmt.parse(raw)
        assertEquals("proxy.example", profile.server)
        assertEquals("8080", profile.serverPort)
        val migrated = requireNotNull(OutboundConfigMigration.parseConfig(raw))
        val original = JsonParser.parseString(raw).asJsonObject
        original.getAsJsonArray("outbounds")[0].asJsonObject.add("settings", JsonParser.parseString(
            """{"address":"proxy.example","port":8080,"headers":{"X-Test":"a"}}"""
        ))
        assertEquals(original, migrated)
        assertEquals(migrated, OutboundConfigMigration.parseConfig(migrated.toString()))
    }

    @Test
    fun currentMultiplexSurvivesTypedCustomOutboundAndOnlyXdriveKeepsItForDelayTests() {
        val mux = """{"maxInnerConns":9,"xudpMaxInnerConns":4,"maxReuseTimes":200,"xudpMaxReuseTimes":500}"""
        val raw = """{"tag":"proxy","protocol":"vless","settings":{"address":"localhost","port":443,"multiplex":$mux}}"""
        val outbound = JsonUtil.fromJson(OutboundConfigMigration.parseOutbound(raw), V2rayConfig.OutboundBean::class.java)
        val xdrive = outbound.copy(
            settings = outbound.settings?.copy(),
            streamSettings = V2rayConfig.OutboundBean.StreamSettingsBean(network = "xdrive")
        )
        val config = V2rayConfig(
            log = V2rayConfig.LogBean(), inbounds = arrayListOf(), outbounds = arrayListOf(outbound, xdrive),
            routing = V2rayConfig.RoutingBean("AsIs", rules = arrayListOf())
        )
        assertEquals(JsonParser.parseString(mux), JsonParser.parseString(JsonUtil.toJson(outbound.settings?.multiplex)))
        CoreConfigManager.postProcessForSpeedtest(config)
        assertNull(outbound.settings?.multiplex)
        assertEquals(JsonParser.parseString(mux), JsonParser.parseString(JsonUtil.toJson(xdrive.settings?.multiplex)))
    }

    @Test
    fun freshDefaultIsLiteralButAnExistingDefaultKeepsItsEffectiveLimit() {
        for (legacy in listOf(null, "", "garbage", "32768")) {
            assertEquals("8", OutboundConfigMigration.tcpPreference(legacy))
        }
        assertEquals("128", OutboundConfigMigration.tcpPreference("8"))
        assertEquals("128", OutboundConfigMigration.tcpPreference("0"))
        assertEquals("0", OutboundConfigMigration.tcpPreference("-1"))
        assertEquals("256", OutboundConfigMigration.tcpPreference(" 256 "))
    }

    @Test
    fun legacyTcpLimitsMatchTheReleasedHandlerAndMigrateOnlyOnce() {
        val limits = mapOf(null to 128, -1 to 0, 0 to 128, 8 to 128, 127 to 128, 128 to 128, 129 to 129, 1024 to 1024)
        for ((legacy, expected) in limits) {
            val field = legacy?.let { ""","concurrency":$it""" }.orEmpty()
            val raw = """{"protocol":"vless","settings":{"address":"localhost","port":443},
                "mux":{"enabled":true,"xudpConcurrency":4$field}}"""
            val migrated = OutboundConfigMigration.parseOutbound(raw)
            val mux = migrated.getAsJsonObject("settings").getAsJsonObject("multiplex")
            assertEquals(expected, mux["maxInnerConns"].asInt, "legacy concurrency=$legacy")
            assertEquals(4, mux["xudpMaxInnerConns"].asInt)
            assertEquals(migrated, OutboundConfigMigration.parseOutbound(migrated.toString()))
        }
    }

    @Test
    fun legacyZeroSharesTcpButNoPoolStillEnforcesDefaultUdp443Rejection() {
        for (tcp in listOf(8, -1)) {
            val raw = """{"outbounds":[{"protocol":"vmess","settings":{"address":"localhost","port":443},
                "mux":{"enabled":true,"concurrency":$tcp}}]}"""
            val config = requireNotNull(OutboundConfigMigration.parseConfig(raw))
            val settings = config.getAsJsonArray("outbounds")[0].asJsonObject.getAsJsonObject("settings")
            val expected = if (tcp == 8) {
                """{"maxInnerConns":128,"xudpMaxInnerConns":0,"xudpProxyUDP443":"reject"}"""
            } else {
                """{"maxInnerConns":0,"xudpMaxInnerConns":1,"xudpMaxReuseTimes":1,"xudpProxyUDP443":"reject"}"""
            }
            assertEquals(JsonParser.parseString(expected), settings["multiplex"])
        }
    }

    @Test
    fun numericLimitsFromAnImportedConfigArrayRemainIntegers() {
        val outbound = OutboundConfigMigration.parseOutbound(
            """{"protocol":"vmess","settings":{"address":"localhost","port":443},
                "mux":{"enabled":true,"concurrency":16.0,"xudpConcurrency":-1.0,"xudpProxyUDP443":"reject"}}"""
        )
        assertEquals(
            JsonParser.parseString("""{"maxInnerConns":128,"xudpMaxInnerConns":1,"xudpMaxReuseTimes":1,"xudpProxyUDP443":"reject"}"""),
            outbound.getAsJsonObject("settings")["multiplex"]
        )
    }

    @Test
    fun legacyMuxStillAppliesWhenNativeMultiplexIsNull() {
        val raw = """{"protocol":"vmess","settings":{"address":"localhost","port":443,"multiplex":null},
            "mux":{"enabled":true,"concurrency":8,"xudpConcurrency":-1,"xudpProxyUDP443":"allow"}}"""
        val settings = OutboundConfigMigration.parseOutbound(raw).getAsJsonObject("settings")
        assertEquals(
            JsonParser.parseString("""{"maxInnerConns":128,"xudpMaxInnerConns":1,"xudpMaxReuseTimes":1,"xudpProxyUDP443":"skip"}"""),
            settings["multiplex"]
        )
    }

    @Test
    fun invalidLegacyMuxIsNotSilentlyEnabledOrRounded() {
        for (mux in listOf(
            """{"enabled":"true"}""",
            """{"enabled":true,"concurrency":8.5}""",
            """{"enabled":true,"xudpConcurrency":32768}""",
            """{"enabled":true,"xudpProxyUDP443":"invalid"}""",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                OutboundConfigMigration.parseOutbound("""{"protocol":"vless","settings":{"address":"localhost"},"mux":$mux}""")
            }
        }
    }

    @Test
    fun invalidLegacyEndpointsAndUsersAreNotSilentlyAccepted() {
        for (settings in listOf(
            """{"vnext":[{"users":[{"id":"a"}]}]}""",
            """{"vnext":[{"address":"a.example"},{"address":"b.example"}]}""",
            """{"vnext":[{"address":"a.example","users":[{"id":"a"},{"id":"b"}]}]}""",
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                OutboundConfigMigration.parseOutbound("""{"protocol":"vless","settings":$settings}""")
            }
        }
    }
}
