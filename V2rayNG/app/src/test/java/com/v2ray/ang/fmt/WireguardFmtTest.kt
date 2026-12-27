package com.v2ray.ang.fmt

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class WireguardFmtTest {

    @Test
    fun parseWireguardUriWithQueryParams() {
        val uri = "wireguard://my-private-key@wg.example.com:51820/?publickey=my-public-key&address=10.0.0.2%2F32&mtu=1420&dns=1.1.1.1&reserved=1%2C2%2C3#MyWireguard"
        val profile = WireguardFmt.parse(uri)

        assertNotNull(profile)
        profile!!
        assertEquals(EConfigType.WIREGUARD, profile.configType)
        assertEquals("wg.example.com", profile.server)
        assertEquals("51820", profile.serverPort)
        assertEquals("my-private-key", profile.secretKey)
        assertEquals("my-public-key", profile.publicKey)
        assertEquals("10.0.0.2/32", profile.localAddress)
        assertEquals(1420, profile.mtu)
        assertEquals("1.1.1.1", profile.remoteDNS)
        assertEquals("1,2,3", profile.reserved)
        assertEquals("MyWireguard", profile.remarks)
    }

    @Test
    fun parseWireguardUriWithoutQueryParamsReturnsNull() {
        val uri = "wireguard://private-key@wg.example.com:51820"
        val profile = WireguardFmt.parse(uri)

        assertNull(profile)
    }

    @Test
    fun parseWireguardConfFile() {
        val confContent = """
            [Interface]
            PrivateKey = conf-private-key
            Address = 10.0.0.3/32, 2001:db8::3/128
            DNS = 1.1.1.1, 8.8.8.8
            MTU = 1360

            [Peer]
            PublicKey = conf-public-key
            Endpoint = wg.example.com:51820
            Reserved = 0,0,0
        """.trimIndent()

        val profile = WireguardFmt.parseWireguardConfFile(confContent)

        assertNotNull(profile)
        assertEquals(EConfigType.WIREGUARD, profile.configType)
        assertEquals("conf-private-key", profile.secretKey)
        assertEquals("conf-public-key", profile.publicKey)
        assertEquals("wg.example.com", profile.server)
        assertEquals("51820", profile.serverPort)
        assertEquals("10.0.0.3/32, 2001:db8::3/128", profile.localAddress)
        assertEquals("1.1.1.1, 8.8.8.8", profile.remoteDNS)
        assertEquals(1360, profile.mtu)
        assertEquals("0,0,0", profile.reserved)
    }

    @Test
    fun parseWireguardConfFileKeepsRepeatedAddressesAndStripsInlineComments() {
        val confContent = """
            [Interface]
            PrivateKey = aaa= # my key
            Address = 10.0.0.2/32
            Address = fd00::2/128
            DNS = 1.1.1.1
            DNS = 8.8.8.8 # backup
            [Peer]
            PublicKey = bbb=
            Endpoint = h.com:51820
        """.trimIndent()

        val profile = WireguardFmt.parseWireguardConfFile(confContent)

        assertEquals("aaa=", profile.secretKey)
        assertEquals("10.0.0.2/32,fd00::2/128", profile.localAddress)
        assertEquals("1.1.1.1,8.8.8.8", profile.remoteDNS)
        assertEquals("bbb=", profile.publicKey)
        assertEquals("h.com", profile.server)
        assertEquals("51820", profile.serverPort)
    }

    @Test
    fun wireguardUriRoundTrip() {
        val original = ProfileItem.create(EConfigType.WIREGUARD).apply {
            server = "wg.example.com"
            serverPort = "51820"
            secretKey = "test-secret-key"
            publicKey = "test-public-key"
            localAddress = "10.0.0.5/32"
            remoteDNS = "1.1.1.1"
            mtu = 1420
            reserved = "0,0,0"
            remarks = "Wireguard RoundTrip"
        }

        val exportedUri = AppConfig.WIREGUARD + WireguardFmt.toUri(original)
        val reparsed = WireguardFmt.parse(exportedUri)

        assertNotNull(reparsed)
        reparsed!!
        assertEquals(original.server, reparsed.server)
        assertEquals(original.serverPort, reparsed.serverPort)
        assertEquals(original.secretKey, reparsed.secretKey)
        assertEquals(original.publicKey, reparsed.publicKey)
        assertEquals(original.localAddress, reparsed.localAddress)
        assertEquals(original.remoteDNS, reparsed.remoteDNS)
        assertEquals(original.mtu, reparsed.mtu)
        assertEquals(original.reserved, reparsed.reserved)
        assertEquals(original.remarks, reparsed.remarks)
    }
}
