package com.v2ray.ang.handler

import android.text.TextUtils
import android.util.Log
import com.v2ray.ang.AppConfig.DEFAULT_SUBSCRIPTION_ID
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.never
import org.mockito.kotlin.verify

class SubscriptionIndexTest {
    private val main = InMemoryStorage.main
    private val profiles = InMemoryStorage.profiles
    private val mainValues = InMemoryStorage.mainValues
    private val subValues = InMemoryStorage.subValues
    private val profileValues = InMemoryStorage.profileValues

    @BeforeEach
    fun prepareStorage() = InMemoryStorage.clear()

    @Test
    fun duplicateIdsKeepTheirFirstPositionWithoutWritingStorage() {
        val stored = """["second","first","second","third","first"]"""
        mainValues["SUB_IDS"] = stored

        assertEquals(listOf("second", "first", "third"), MmkvManager.decodeSubsList())
        assertEquals(stored, mainValues["SUB_IDS"])
        verify(main, never()).encode(any<String>(), any<String>())
    }

    @Test
    fun duplicateIndexEntriesProduceOnlyOneSubscriptionRow() {
        mainValues["SUB_IDS"] = """["b","a","b","a"]"""
        subValues["a"] = JsonUtil.toJson(SubscriptionItem(remarks = "Alpha"))
        subValues["b"] = JsonUtil.toJson(SubscriptionItem(remarks = "Beta"))

        val rows = MmkvManager.decodeSubscriptions()

        assertEquals(listOf("b", "a"), rows.map { it.guid })
        assertEquals(listOf("Beta", "Alpha"), rows.map { it.subscription.remarks })
    }

    @Test
    fun repeatedAndBlankNamesDoNotMergeDifferentSubscriptions() {
        mainValues["SUB_IDS"] = """["a","b","c","d"]"""
        listOf("a" to "Same", "b" to "Same", "c" to "", "d" to " ").forEach { (id, name) ->
            subValues[id] = JsonUtil.toJson(SubscriptionItem(remarks = name))
        }

        assertEquals(listOf("a", "b", "c", "d"), MmkvManager.decodeSubscriptions().map { it.guid })
    }

    @Test
    fun decodedIndexRemainsMutableAndCanBeSavedInANewOrder() {
        mainValues["SUB_IDS"] = """["a","b","a"]"""
        val ids = MmkvManager.decodeSubsList()
        ids.remove("a")
        ids.add(0, "c")
        MmkvManager.encodeSubsList(ids)

        assertEquals("""["c","b"]""", mainValues["SUB_IDS"])
        assertEquals(listOf("c", "b"), MmkvManager.decodeSubsList())
    }

    @Test
    fun missingBlankAndEmptyIndexesRemainEmpty() {
        assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        listOf("", " ", "[]", "null").forEach { stored ->
            mainValues["SUB_IDS"] = stored
            assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        }
    }

    @Test
    fun malformedIndexKeepsTheExistingEmptyFallback() {
        mockStatic(Log::class.java).use {
            mainValues["SUB_IDS"] = "{"
            assertEquals(emptyList<String>(), MmkvManager.decodeSubsList())
        }
    }

    @Test
    fun importWithoutSubscriptionKeepsDefaultGroupAndSelection() {
        val group = "SUB_SERVERS_$DEFAULT_SUBSCRIPTION_ID"
        storeGroup(group, "")

        assertEquals(1 to 0, importLink(""))

        val imported = profileValues.keys.single { it !in setOf("p1", "p2") }
        assertEquals("""["$imported","p1","p2"]""", mainValues[group])
        assertEquals("p2", mainValues["SELECTED_SERVER"])
        verify(profiles, never()).removeValuesForKeys(any())
    }

    @Test
    fun subscriptionUpdateStillReplacesItsProfiles() {
        storeGroup("SUB_SERVERS_a", "a")

        assertEquals(1 to 0, importLink("a"))

        val imported = profileValues.keys.single { it !in setOf("p1", "p2") }
        assertEquals("""["$imported"]""", mainValues["SUB_SERVERS_a"])
        assertEquals(imported, mainValues["SELECTED_SERVER"])
        verify(profiles).removeValuesForKeys(arrayOf("p1", "p2"))
    }

    private fun storeGroup(key: String, subscriptionId: String) {
        mainValues[key] = """["p1","p2"]"""
        mainValues["SELECTED_SERVER"] = "p2"
        listOf("p1", "p2").forEach { guid ->
            val profile = ProfileItem.create(EConfigType.VLESS).apply {
                this.subscriptionId = subscriptionId
                remarks = guid
            }
            profileValues[guid] = JsonUtil.toJson(profile)
        }
    }

    private fun importLink(subscriptionId: String): Pair<Int, Int> =
        mockStatic(Log::class.java).use {
            mockStatic(TextUtils::class.java).use {
                AngConfigManager.importBatchConfig(LINK, subscriptionId, append = false)
            }
        }

    companion object {
        private const val LINK =
            "vless://12345678-1234-1234-1234-1234567890ab@vless.example.com:443?type=tcp&encryption=none#Imported"
    }
}
