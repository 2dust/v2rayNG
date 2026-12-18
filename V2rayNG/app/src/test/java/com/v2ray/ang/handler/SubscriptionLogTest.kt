package com.v2ray.ang.handler

import android.text.TextUtils
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.Utils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mockObject
import org.mockito.kotlin.whenever
import java.io.IOException

class SubscriptionLogTest {

    @Test
    fun `a failed download logs the group but not its URL`() {
        val logs = logsOf { updateFrom("https://panel.example/secret") }

        assertEquals(2, logs.count { "IOException" in it }) // through the proxy, then directly
        assertTrue(logs.all { GROUP in it }, logs.toString())
    }

    @Test
    fun `a malformed URL is not logged`() {
        val logs = logsOf { updateFrom("panel.example/secret") }

        assertTrue(logs.single().let { GROUP in it && "MalformedURLException" in it }, logs.toString())
    }

    @Test
    fun `request headers that are not an object are not logged`() {
        assertEquals(1, logsOf { JsonUtil.parseHeadersToMap("\"Authorization: secret\"") }.size)
    }

    private fun updateFrom(url: String) {
        InMemoryStorage.clear()
        mockStatic(TextUtils::class.java).use {
            mockObject(Utils, withSettings().defaultAnswer(CALLS_REAL_METHODS)).use {
                doReturn(true).whenever(Utils).isValidUrl(any())
                mockObject(HttpUtil, withSettings().defaultAnswer(CALLS_REAL_METHODS)).use {
                    doAnswer { throw IOException("cannot reach $url") }
                        .whenever(HttpUtil).getUrlContentWithUserAgent(any(), anyOrNull())
                    AngConfigManager.updateConfigViaSub(
                        SubscriptionCache(GROUP, SubscriptionItem(remarks = "name", url = url, allowInsecureUrl = true))
                    )
                }
            }
        }
    }

    /** Returns every log call as text, after checking that none repeats the secret part of the input. */
    private fun logsOf(action: () -> Unit): List<String> = mockObject(LogUtil).use {
        action()
        mockingDetails(LogUtil).invocations.map { call -> call.arguments.joinToString() }
            .onEach { assertFalse("secret" in it, it) }
    }

    private companion object {
        const val GROUP = "group-id"
    }
}
