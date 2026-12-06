package com.v2ray.ang.service

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HevTunnelConfigTest {

    @Test
    fun escapesCredentialsAndOmitsAbsentFields() {
        val parameters = HevTunnelParameters(
            mtu = 1500,
            ipv4 = "10.0.0.1",
            ipv6 = "fc00::1",
            socksPort = 10808,
            socksUsername = "o'connor",
            socksPassword = "p'ass",
            settings = HevTunnelSettings(5, 7, "w'arn"),
        )

        val yaml = HevTunnelConfig.build(parameters)
        assertTrue(yaml.contains("  address: '127.0.0.1'\n"))
        assertTrue(yaml.contains("username: 'o''connor'"))
        assertTrue(yaml.contains("password: 'p''ass'"))
        assertTrue(yaml.contains("log-level: 'w''arn'"))

        val ipv4Only = HevTunnelConfig.build(parameters.copy(ipv6 = null, socksUsername = null, socksPassword = null))
        assertFalse(ipv4Only.contains("ipv6:"))
        assertFalse(ipv4Only.contains("username:"))
    }
}
