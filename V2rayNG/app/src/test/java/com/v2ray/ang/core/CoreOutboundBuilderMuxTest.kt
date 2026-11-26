package com.v2ray.ang.core

import com.google.gson.JsonObject
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.enums.NetworkType
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CoreOutboundBuilderMuxTest {

    private fun profile(configType: EConfigType = EConfigType.VMESS) =
        ProfileItem.create(configType).apply {
            remarks = "mux"
            server = "1.2.3.4"
            serverPort = "443"
            password = "uuid"
            method = if (configType == EConfigType.VMESS) "auto" else "none"
        }

    private fun mux(profile: ProfileItem): JsonObject? {
        val outbound = requireNotNull(CoreOutboundBuilder.convert(profile))
        return JsonUtil.parseString(JsonUtil.toJson(outbound))
            ?.getAsJsonObject("settings")
            ?.getAsJsonObject("multiplex")
    }

    @Test
    fun enabledMuxUsesRenamedPoolFields() {
        val mux = requireNotNull(mux(profile().apply { muxEnabled = true }))

        assertEquals(8, mux["maxInnerConns"].asInt)
        assertEquals(8, mux["xudpMaxInnerConns"].asInt)
        assertFalse(mux.has("concurrency"))
        assertFalse(mux.has("xudpConcurrency"))
        assertFalse(mux.has("xudpProxyUDP443"))
    }

    @Test
    fun profilePoolSizesAndReuseLimitsAreWritten() {
        val mux = requireNotNull(
            mux(
                profile().apply {
                    muxEnabled = true
                    muxMaxInnerConns = 16
                    muxXudpMaxInnerConns = 0
                    muxXudpProxyUDP443 = "allow"
                    muxMaxReuseTimes = 64
                    muxXudpMaxReuseTimes = 0
                }
            )
        )

        assertEquals(16, mux["maxInnerConns"].asInt)
        assertEquals(0, mux["xudpMaxInnerConns"].asInt)
        assertEquals("allow", mux["xudpProxyUDP443"].asString)
        assertEquals(64, mux["maxReuseTimes"].asInt)
        assertEquals(0, mux["xudpMaxReuseTimes"].asInt)
    }

    @Test
    fun vlessVisionFlowOnlyConfiguresXudpPool() {
        val mux = requireNotNull(
            mux(
                profile(EConfigType.VLESS).apply {
                    muxEnabled = true
                    flow = "xtls-rprx-vision"
                    muxMaxReuseTimes = 64
                }
            )
        )

        assertFalse(mux.has("maxInnerConns"))
        assertFalse(mux.has("maxReuseTimes"))
        assertEquals(8, mux["xudpMaxInnerConns"].asInt)
    }

    @Test
    fun disabledMuxAndXhttpOmitMultiplex() {
        assertNull(mux(profile()))

        val xhttp = profile().apply {
            muxEnabled = true
            network = NetworkType.XHTTP.type
        }
        assertNull(mux(xhttp))
    }

    @Test
    fun xdriveAlwaysEnablesMuxAndDropsInvalidUdp443Policy() {
        val mux = requireNotNull(
            mux(
                profile(EConfigType.VLESS).apply {
                    network = NetworkType.XDRIVE.type
                    xdriveService = "google-drive"
                    muxEnabled = false
                    muxMaxInnerConns = 0
                    muxXudpProxyUDP443 = "skip"
                    muxMaxReuseTimes = 32
                }
            )
        )

        assertEquals(8, mux["maxInnerConns"].asInt)
        assertFalse(mux.has("xudpProxyUDP443"))
        assertEquals(32, mux["maxReuseTimes"].asInt)
    }
}
