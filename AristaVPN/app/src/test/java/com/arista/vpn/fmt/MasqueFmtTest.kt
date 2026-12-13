package com.arista.vpn.fmt

import com.arista.vpn.AppConfig
import com.arista.vpn.dto.entities.ProfileItem
import com.arista.vpn.enums.EConfigType
import com.arista.vpn.enums.NetworkType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class MasqueFmtTest {

    @Test
    fun parseValidMasqueUriWithFullParameters() {
        val uri = "masque://my-secret-key@masque.example.com:443/?publickey=my-public-key&address=172.16.0.2%2F32&dns=1.1.1.1&alpn=h3&host=masque.example.com&path=%2Fmasque-path&headers=%7B%22HeaderKey%22%3A%22HeaderVal%22%7D#Test%20Masque"
        val profile = MasqueFmt.parse(uri)

        assertNotNull(profile)
        profile!!
        assertEquals(EConfigType.MASQUE, profile.configType)
        assertEquals("masque.example.com", profile.server)
        assertEquals("443", profile.serverPort)
        assertEquals("my-secret-key", profile.secretKey)
        assertEquals("my-public-key", profile.publicKey)
        assertEquals("172.16.0.2/32", profile.localAddress)
        assertEquals("1.1.1.1", profile.remoteDNS)
        assertEquals("h3", profile.alpn)
        assertEquals("masque.example.com", profile.host)
        assertEquals("/masque-path", profile.path)
        assertEquals("""{"HeaderKey":"HeaderVal"}""", profile.headers)
        assertEquals("Test Masque", profile.remarks)
        assertEquals(AppConfig.TLS, profile.security)
        assertEquals(NetworkType.MASQUE.type, profile.network)
        assertEquals(false, profile.insecure)
    }

    @Test
    fun parseDefaultsAlpnToH3WhenOmitted() {
        val uri = "masque://secret@example.com:8443/?publickey=pubkey&address=10.0.0.1"
        val profile = MasqueFmt.parse(uri)

        assertNotNull(profile)
        assertEquals("h3", profile?.alpn)
    }

    @Test
    fun parseAllowsH2Alpn() {
        val uri = "masque://secret@example.com:443/?publickey=pubkey&alpn=h2"
        val profile = MasqueFmt.parse(uri)

        assertNotNull(profile)
        assertEquals("h2", profile?.alpn)
    }

    @Test
    fun parseReturnsNullForUnsupportedAlpn() {
        val uri = "masque://secret@example.com:443/?publickey=pubkey&alpn=h1"
        val profile = MasqueFmt.parse(uri)

        assertNull(profile)
    }

    @Test
    fun parseReturnsNullWhenQueryIsEmpty() {
        val uri = "masque://secret@example.com:443"
        val profile = MasqueFmt.parse(uri)

        assertNull(profile)
    }

    @Test
    fun parseRemarksDefaultsToNoneWhenFragmentIsEmpty() {
        val uri = "masque://secret@example.com:443/?publickey=pubkey"
        val profile = MasqueFmt.parse(uri)

        assertNotNull(profile)
        assertEquals("none", profile?.remarks)
    }

    @Test
    fun masqueUriRoundTrip() {
        val originalProfile = ProfileItem.create(EConfigType.MASQUE).apply {
            server = "masque.example.com"
            serverPort = "443"
            secretKey = "test-secret"
            publicKey = "test-public-key"
            localAddress = "172.16.0.2/32,2606:4700:110:8a36::2/128"
            remoteDNS = "1.1.1.1,8.8.8.8"
            alpn = "h3"
            host = "masque.example.com"
            path = "/masque"
            headers = """{"User-Agent":"TestAgent"}"""
            remarks = "RoundTrip Test"
        }

        val exportedUri = AppConfig.MASQUE + MasqueFmt.toUri(originalProfile)
        val reparsedProfile = MasqueFmt.parse(exportedUri)

        assertNotNull(reparsedProfile)
        reparsedProfile!!
        assertEquals(originalProfile.server, reparsedProfile.server)
        assertEquals(originalProfile.serverPort, reparsedProfile.serverPort)
        assertEquals(originalProfile.secretKey, reparsedProfile.secretKey)
        assertEquals(originalProfile.publicKey, reparsedProfile.publicKey)
        assertEquals(originalProfile.localAddress, reparsedProfile.localAddress)
        assertEquals(originalProfile.remoteDNS, reparsedProfile.remoteDNS)
        assertEquals(originalProfile.alpn, reparsedProfile.alpn)
        assertEquals(originalProfile.host, reparsedProfile.host)
        assertEquals(originalProfile.path, reparsedProfile.path)
        assertEquals(originalProfile.headers, reparsedProfile.headers)
        assertEquals(originalProfile.remarks, reparsedProfile.remarks)
    }
}
