package com.v2ray.ang.vm

import android.webkit.URLUtil
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.Utils
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.mockObject
import org.mockito.kotlin.whenever

class SubscriptionConfigLinksTest {

    @Test
    fun `blank lines spaces and repeated links are ignored`() {
        val item = SubscriptionItem(configLinks = "  https://a.example/1 \r\n\n \t\nhttps://b.example/2\nhttps://a.example/1\n")

        assertEquals(listOf("https://a.example/1", "https://b.example/2"), item.configLinkList())
    }

    @Test
    fun `a group can be updated with links or Optional URL`() {
        assertFalse(SubscriptionItem(configLinks = " \n").hasUpdateSource())
        assertTrue(SubscriptionItem(configLinks = "https://a.example/1").hasUpdateSource())
        assertTrue(SubscriptionItem(url = "https://a.example/1").hasUpdateSource())
        assertTrue(SubscriptionItem(configLinks = "https://a.example/1").hasConfigLinks())
        assertFalse(SubscriptionItem(url = "https://a.example/1", configLinks = " \n").hasConfigLinks())
    }

    @Test
    fun `a subscription saved by release 2_4_7 loads without links and keeps its other fields`() {
        val saved = """{"remarks":"My group","url":"https://panel.example/sub","enabled":false,"addedTime":11,""" +
                """"lastUpdated":22,"autoUpdate":true,"updateInterval":60,"prevProfile":"before","nextProfile":"after",""" +
                """"filter":"DE","allowInsecureUrl":true,"userAgent":"agent","requestHeaders":"{}",""" +
                """"usageInfo":{"upload":1,"download":2,"total":3,"expire":4}}"""

        val item = JsonUtil.fromJson(saved, SubscriptionItem::class.java)

        assertEquals(
            SubscriptionItem(
                remarks = "My group", url = "https://panel.example/sub", enabled = false, addedTime = 11,
                lastUpdated = 22, autoUpdate = true, updateInterval = 60, prevProfile = "before", nextProfile = "after",
                filter = "DE", allowInsecureUrl = true, userAgent = "agent", requestHeaders = "{}",
                usageInfo = SubscriptionUsageInfo(upload = 1, download = 2, total = 3, expire = 4),
            ),
            item,
        )
        assertEquals(emptyList<String>(), item?.configLinkList())
    }

    @Test
    fun `a TV save stores the edited links and keeps newer update details`() {
        val usage = SubscriptionUsageInfo(upload = 1, download = 2, total = 3, expire = 4)
        val stored = SubscriptionItem(
            configLinks = "https://a.example/1", addedTime = 11, lastUpdated = 22, usageInfo = usage,
        )

        val edited = SubscriptionItem(configLinks = "https://b.example/2\nhttps://c.example/3", addedTime = 1)
            .withSubscriptionMetadata(stored)
        val cleared = SubscriptionItem(configLinks = "").withSubscriptionMetadata(stored)

        assertEquals("https://b.example/2\nhttps://c.example/3", edited.configLinks)
        assertEquals("", cleared.configLinks)
        assertEquals(11, edited.addedTime)
        assertEquals(22, edited.lastUpdated)
        assertEquals(usage, edited.usageInfo)
    }

    @Test
    fun `every link line follows the Optional URL rule and the insecure switch`() {
        mockStatic(URLUtil::class.java).use { urls ->
            urls.`when`<Boolean> { URLUtil.isHttpsUrl(any()) }
                .thenAnswer { it.getArgument<String>(0).startsWith("https://") }
            urls.`when`<Boolean> { URLUtil.isHttpUrl(any()) }
                .thenAnswer { it.getArgument<String>(0).startsWith("http://") }
            // android.util.Patterns has no values in local tests, so only the general URL shape is faked.
            mockObject(Utils, withSettings().defaultAnswer(CALLS_REAL_METHODS)).use {
                doAnswer { "." in it.getArgument<String>(0) }.whenever(Utils).isValidUrl(any())

                fun check(links: String, insecure: Boolean = false) =
                    SubscriptionItem(configLinks = links, allowInsecureUrl = insecure).invalidSettings()

                assertNull(check(""))
                assertNull(check("https://a.example/1\n\n https://b.example/2 "))
                assertEquals(SubscriptionEditError.ConfigLinks, check("https://a.example/1\nnot a link"))
                assertEquals(SubscriptionEditError.ConfigLinks, check("https://a.example/1\nhttp://b.example/2"))
                assertNull(check("https://a.example/1\nhttp://b.example/2", insecure = true))
                assertEquals(SubscriptionEditError.ConfigLinks, check("not a link", insecure = true))
                // Nothing can be downloaded from these, although the general URL rule accepts them.
                assertEquals(SubscriptionEditError.ConfigLinks, check("a.example/1", insecure = true))
                assertEquals(SubscriptionEditError.ConfigLinks, check("ftp://a.example/1", insecure = true))
                assertNull(SubscriptionItem(url = "a.example/1", allowInsecureUrl = true).invalidSettings())
            }
        }
    }
}
