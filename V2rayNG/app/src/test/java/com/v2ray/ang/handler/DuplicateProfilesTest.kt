package com.v2ray.ang.handler

import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.enums.EConfigType
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class DuplicateProfilesTest {

    @Test
    fun `same settings with different names keep only the first in list order`() {
        val servers = listOf(
            server("z-first", remarks = "Newest", addedTime = 3L),
            server("other", host = "other.example"),
            server("a-second", remarks = "Oldest", addedTime = 1L),
            server("third", remarks = "Third", subscriptionId = "another-group"),
        )

        assertEquals(listOf("a-second", "third"), DuplicateProfiles.findDuplicates(servers))
    }

    @Test
    fun `different connection settings or protocols are not duplicates`() {
        val servers = listOf(
            server("base"),
            server("password", password = "different"),
            server("protocol", type = EConfigType.TROJAN),
        )

        assertEquals(emptyList<String>(), DuplicateProfiles.findDuplicates(servers))
    }

    @Test
    fun `custom configs policy groups and proxy chains are never duplicates`() {
        val servers = listOf(
            EConfigType.CUSTOM,
            EConfigType.CUSTOM_OUTBOUND,
            EConfigType.POLICYGROUP,
            EConfigType.PROXYCHAIN,
        ).flatMap { type -> listOf(server("$type-1", type = type), server("$type-2", type = type)) }

        assertEquals(emptyList<String>(), DuplicateProfiles.findDuplicates(servers))
    }

    private fun server(
        guid: String,
        type: EConfigType = EConfigType.VLESS,
        remarks: String = "Same",
        host: String = "host.example",
        password: String = "secret",
        addedTime: Long = 0L,
        subscriptionId: String = "group",
    ) = ServersCache(
        guid = guid,
        profile = ProfileItem(
            configType = type,
            remarks = remarks,
            server = host,
            serverPort = "443",
            password = password,
            addedTime = addedTime,
            subscriptionId = subscriptionId,
        ),
    )
}
