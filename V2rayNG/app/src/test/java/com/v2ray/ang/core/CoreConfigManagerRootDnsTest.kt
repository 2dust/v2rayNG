package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreConfigManagerRootDnsTest {

    private fun baseConfig(rules: ArrayList<V2rayConfig.RoutingBean.RulesBean>): V2rayConfig {
        return V2rayConfig(
            log = V2rayConfig.LogBean(),
            inbounds = arrayListOf(V2rayConfig.InboundBean(tag = "socks", port = 10808, protocol = "socks")),
            outbounds = arrayListOf(
                V2rayConfig.OutboundBean(tag = AppConfig.TAG_PROXY, protocol = "vmess"),
                V2rayConfig.OutboundBean(tag = AppConfig.TAG_DIRECT, protocol = AppConfig.PROTOCOL_DIRECT),
            ),
            routing = V2rayConfig.RoutingBean(domainStrategy = "AsIs", rules = rules),
        )
    }

    @Test
    fun `root mode adds socks dns-out rule before geoip direct rules`() {
        val geoipCnRule = V2rayConfig.RoutingBean.RulesBean(
            outboundTag = AppConfig.TAG_DIRECT,
            ip = listOf("ext:${AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT}:cn"),
        )
        val config = baseConfig(arrayListOf(geoipCnRule))

        CoreConfigManager.configureRootModeDns(config, rootMode = true)

        assertEquals("dns-out", config.routing.rules[0].outboundTag)
        assertEquals("53", config.routing.rules[0].port)
        assertEquals(listOf("socks"), config.routing.rules[0].inboundTag)
        assertTrue(config.outbounds.any { it.protocol == "dns" && it.tag == "dns-out" })
    }

    @Test
    fun `root mode still adds socks dns-out rule when a tun dns-out rule already exists`() {
        val tunDnsRule = V2rayConfig.RoutingBean.RulesBean(
            inboundTag = arrayListOf("tun"),
            outboundTag = "dns-out",
            port = "53",
        )
        val geoipCnRule = V2rayConfig.RoutingBean.RulesBean(
            outboundTag = AppConfig.TAG_DIRECT,
            ip = listOf("ext:${AppConfig.GEOIP_ONLY_CN_PRIVATE_DAT}:cn"),
        )
        val config = baseConfig(arrayListOf(tunDnsRule, geoipCnRule))

        CoreConfigManager.configureRootModeDns(config, rootMode = true)

        assertTrue(
            config.routing.rules.any {
                it.outboundTag == "dns-out" && it.port == "53" && it.inboundTag?.contains("socks") == true
            }
        )
        assertEquals("dns-out", config.routing.rules[0].outboundTag)
        assertEquals(listOf("socks"), config.routing.rules[0].inboundTag)
    }

    @Test
    fun `non-root mode does not inject root dns-out rule`() {
        val config = baseConfig(arrayListOf())

        CoreConfigManager.configureRootModeDns(config, rootMode = false)

        assertTrue(config.routing.rules.isEmpty())
    }
}
