package com.v2ray.ang.handler

import com.tencent.mmkv.MMKV
import org.mockito.MockMakers
import org.mockito.Mockito
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.reset
import org.mockito.kotlin.whenever

/** Backs the real [MmkvManager] with maps. One per JVM, because MmkvManager keeps its first storage handles. */
internal object InMemoryStorage {
    val mainValues = mutableMapOf<String, String>()
    val subValues = mutableMapOf<String, String>()
    val profileValues = mutableMapOf<String, String>()
    private val affiliationValues = mutableMapOf<String, String>()
    private val waitingUpdateValues = mutableMapOf<String, String>()

    // The inline mock maker cannot stub MMKV's native lock, unlock and removeValuesForKeys.
    private fun nativeSafeMock(): MMKV =
        Mockito.mock(MMKV::class.java, Mockito.withSettings().mockMaker(MockMakers.SUBCLASS))

    val main: MMKV = nativeSafeMock()
    val profiles: MMKV = nativeSafeMock()
    private val subs: MMKV = mock()
    private val settings: MMKV = mock()
    private val raws: MMKV = nativeSafeMock()
    private val affiliations: MMKV = nativeSafeMock()
    private val waitingUpdates: MMKV = nativeSafeMock()

    init {
        mockStatic(MMKV::class.java).use {
            it.`when`<MMKV> { MMKV.mmkvWithID("MAIN", MMKV.MULTI_PROCESS_MODE) }.thenReturn(main)
            it.`when`<MMKV> { MMKV.mmkvWithID("SUB", MMKV.MULTI_PROCESS_MODE) }.thenReturn(subs)
            it.`when`<MMKV> { MMKV.mmkvWithID("SETTING", MMKV.MULTI_PROCESS_MODE) }.thenReturn(settings)
            it.`when`<MMKV> { MMKV.mmkvWithID("PROFILE_FULL_CONFIG", MMKV.MULTI_PROCESS_MODE) }.thenReturn(profiles)
            it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_RAW", MMKV.MULTI_PROCESS_MODE) }.thenReturn(raws)
            it.`when`<MMKV> { MMKV.mmkvWithID("SERVER_AFF", MMKV.MULTI_PROCESS_MODE) }.thenReturn(affiliations)
            it.`when`<MMKV> { MMKV.mmkvWithID("WAITING_UPDATE", MMKV.MULTI_PROCESS_MODE) }.thenReturn(waitingUpdates)
            MmkvManager.decodeSubscriptions()
            MmkvManager.decodeSettingsString("test-initialize")
            MmkvManager.decodeServerConfig("test-initialize")
            MmkvManager.decodeServerRaw("test-initialize")
            MmkvManager.decodeServerAffiliationInfo("test-initialize")
            MmkvManager.decodeWaitingUpdate("test-initialize")
        }
    }

    fun clear() {
        val storages = listOf(
            main to mainValues,
            subs to subValues,
            profiles to profileValues,
            affiliations to affiliationValues,
            waitingUpdates to waitingUpdateValues,
        )
        for ((storage, values) in storages) {
            values.clear()
            reset(storage)
            whenever(storage.decodeString(any())).thenAnswer { values[it.getArgument<String>(0)] }
            whenever(storage.encode(any<String>(), any<String>())).thenAnswer {
                values[it.getArgument(0)] = it.getArgument(1)
                true
            }
            whenever(storage.remove(any())).thenAnswer {
                values.remove(it.getArgument<String>(0))
                storage
            }
            whenever(storage.allKeys()).thenAnswer { values.keys.toTypedArray() }
        }
    }
}
