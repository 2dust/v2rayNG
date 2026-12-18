package com.v2ray.ang.vm

import android.text.TextUtils
import android.webkit.URLUtil
import androidx.lifecycle.viewModelScope
import com.v2ray.ang.AngApplication
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.InMemoryStorage
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.SubscriptionUpdater
import com.v2ray.ang.util.Utils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.mockito.Mockito.CALLS_REAL_METHODS
import org.mockito.Mockito.mockStatic
import org.mockito.Mockito.mockingDetails
import org.mockito.Mockito.withSettings
import org.mockito.kotlin.any
import org.mockito.kotlin.doNothing
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.mockObject
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

class NewGroupTimerTest {

    @Test
    fun `only a new group with links gets its timer at once`() {
        val (withLinks, linksTimer) = saveNew(SubscriptionItem(remarks = "a", configLinks = "https://a.example/1"))
        assertEquals(withLinks, linksTimer)

        // As before config links: the timer of such a group is scheduled by the next app start.
        assertEquals("", saveNew(SubscriptionItem(remarks = "b", autoUpdate = true)).second)
    }

    /** Returns the ID of the saved group and the one its timer was requested for. */
    private fun saveNew(item: SubscriptionItem): Pair<String, String> {
        InMemoryStorage.clear()
        AngApplication.application = mock()
        mockStatic(TextUtils::class.java).use {
            mockStatic(URLUtil::class.java).use { urls ->
                urls.`when`<Boolean> { URLUtil.isHttpsUrl(any()) }.thenReturn(true)
                mockStatic(Class.forName("androidx.lifecycle.ViewModelKt")).use { scopes ->
                    mockObject(Utils, withSettings().defaultAnswer(CALLS_REAL_METHODS)).use {
                        doReturn(true).whenever(Utils).isValidUrl(any())
                        doReturn(true).whenever(Utils).isValidSubUrl(any())
                        mockObject(SubscriptionUpdater).use {
                            val model = spy(SubEditViewModel(AngApplication.application))
                            scopes.`when`<CoroutineScope> { model.viewModelScope }
                                .thenReturn(CoroutineScope(Dispatchers.Unconfined))
                            doNothing().whenever(model).toastSuccess(any<Int>())
                            model.saveSubscription("", item)
                            val timer = mockingDetails(SubscriptionUpdater).invocations
                                .single { it.method.name.startsWith("syncOne") }
                                .arguments.filterIsInstance<String>().single()
                            return MmkvManager.decodeSubsList().single() to timer
                        }
                    }
                }
            }
        }
    }
}
