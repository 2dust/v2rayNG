package com.arista.vpn.core

import com.arista.vpn.AppConfig
import com.arista.vpn.dto.AristaConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CoreConfigManagerRootDnsTest {

    private fun baseConfig(rules: ArrayList<AristaConfig.RoutingBean.RulesBean>): AristaConfig {
        return AristaConfig(
            log = AristaConfig.LogBean(),
            inbounds = arrayListOf(AristaConfig.InboundBean(tag = "socks", port = 10808, protocol = "socks")),
            outbounds = arrayListOf(
                AristaConfig.OutboundBean(tag = AppConfig.TAG_PROXY, protocol = "vmess"),
                AristaConfig.OutboundBean(tag = AppConfig.TAG_DIRECT, protocol = "freedom"),
            ),
            routing = AristaConfig.RoutingBean(domainStrategy = "AsIs", rules = rules),
        )
    }

    @Test
    fun `root mode adds socks dns-out rule before geoip direct rules`() {
        val geoipCnRule = AristaConfig.RoutingBean.RulesBean(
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
        val tunDnsRule = AristaConfig.RoutingBean.RulesBean(
            inboundTag = arrayListOf("tun"),
            outboundTag = "dns-out",
            port = "53",
        )
        val geoipCnRule = AristaConfig.RoutingBean.RulesBean(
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
