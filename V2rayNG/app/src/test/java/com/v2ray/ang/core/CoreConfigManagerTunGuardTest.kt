package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CoreConfigManagerTunGuardTest {

    private val tunDnsRule = V2rayConfig.RoutingBean.RulesBean(
        inboundTag = arrayListOf("tun"),
        outboundTag = "dns-out",
        port = "53",
    )
    private val userProxyRule = V2rayConfig.RoutingBean.RulesBean(
        outboundTag = AppConfig.TAG_PROXY,
        ip = listOf("0.0.0.0/0"),
    )

    private fun baseConfig(): V2rayConfig {
        return V2rayConfig(
            log = V2rayConfig.LogBean(),
            inbounds = arrayListOf(
                V2rayConfig.InboundBean(tag = "socks", port = 10808, protocol = "socks"),
                V2rayConfig.InboundBean(tag = "tun", port = 0, protocol = "tun"),
            ),
            outbounds = arrayListOf(
                V2rayConfig.OutboundBean(tag = AppConfig.TAG_PROXY, protocol = "vless"),
                V2rayConfig.OutboundBean(tag = AppConfig.TAG_DIRECT, protocol = "freedom"),
                V2rayConfig.OutboundBean(tag = AppConfig.TAG_BLOCKED, protocol = "blackhole"),
            ),
            routing = V2rayConfig.RoutingBean(
                domainStrategy = "AsIs",
                rules = arrayListOf(tunDnsRule, userProxyRule),
            ),
        )
    }

    @Test
    fun `guard blocks tun connections of unidentified apps before dns and user rules`() {
        val config = baseConfig()

        CoreConfigManager.configureTunUnidentifiedAppGuard(config, enabled = true)

        assertEquals(
            V2rayConfig.RoutingBean.RulesBean(
                inboundTag = listOf("tun"),
                // XrayProcessFinder reports INVALID_UID, which Xray matches as the name "-1".
                process = listOf("-1"),
                outboundTag = AppConfig.TAG_BLOCKED,
            ),
            config.routing.rules.first()
        )
        assertEquals(listOf(tunDnsRule, userProxyRule), config.routing.rules.drop(1))
    }

    @Test
    fun `disabled guard leaves routing unchanged`() {
        val config = baseConfig()

        CoreConfigManager.configureTunUnidentifiedAppGuard(config, enabled = false)

        assertEquals(listOf(tunDnsRule, userProxyRule), config.routing.rules)
    }
}
