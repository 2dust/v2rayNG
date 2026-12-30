package com.v2ray.ang.handler

import android.text.TextUtils
import android.util.Log
import com.tencent.mmkv.MMKV
import com.v2ray.ang.AppConfig.DEFAULT_SUBSCRIPTION_ID
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.MockMakers
import org.mockito.Mockito
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.reset
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever

class SubscriptionIndexTest {
    private val mainValues = mutableMapOf<String, String>()
    private val subValues = mutableMapOf<String, String>()
    private val profileValues = mutableMapOf<String, String>()

    @BeforeEach
    fun prepareStorage() {
        for ((storage, values) in listOf(main to mainValues, subs to subValues, profiles to profileValues)) {
            reset(storage)
            whenever(storage.decodeString(any())).thenAnswer { values[it.getArgument<String>(0)] }
            whenever(storage.encode(any<String>(), any<String>())).thenAnswer {
                values[it.getArgument(0)] = it.getArgument(1)
                true
            }
            whenever(storage.allKeys()).thenAnswer { values.keys.toTypedArray() }
        }
    }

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

        // The inline mock maker cannot stub MMKV's native lock, unlock and removeValuesForKeys.
        private fun nativeSafeMock(): MMKV =
            Mockito.mock(MMKV::class.java, Mockito.withSettings().mockMaker(MockMakers.SUBCLASS))

        private val main: MMKV = nativeSafeMock()
        private val subs: MMKV = mock()
        private val settings: MMKV = mock()
        private val profiles: MMKV = nativeSafeMock()
        private val raws: MMKV = nativeSafeMock()
        private val affiliations: MMKV = nativeSafeMock()

        @BeforeAll
        @JvmStatic
        fun initializeHandles() {
            mockStatic(MMKV::class.java).use {
                it.`when`<MMKV> { MMKV.mmkvWithID("MAIN", MMKV.MULTI_PROCESS_MODE) }.thenReturn(main)
                it.`when`<MMKV> { MMKV.mmkvWithID("SUB", MMKV.MULTI_PROCESS_MODE) }.thenReturn(subs)
                it.`when`<MMKV> { MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE) }.thenReturn(settings)
                it.`when`<MMKV> { MMKV.mmkvWithID("PROFILE_FULL_CONFIG", MMKV.MULTI_PROCESS_MODE) }.thenReturn(profiles)
                it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_RAW", MMKV.MULTI_PROCESS_MODE) }.thenReturn(raws)
                it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_AFF", MMKV.MULTI_PROCESS_MODE) }.thenReturn(affiliations)
                MmkvManager.decodeSubscriptions()
                MmkvManager.decodeSettingsString("test-initialize")
                MmkvManager.decodeServerConfig("test-initialize")
                MmkvManager.decodeServerRaw("test-initialize")
                MmkvManager.decodeServerAffiliationInfo("test-initialize")
            }
        }
    }
}
