package com.v2ray.ang.helper

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.v2ray.ang.handler.InMemoryStorage
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mockConstruction
import org.mockito.Mockito.mockStatic
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.doAnswer
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.spy
import org.mockito.kotlin.whenever

class CoreStartedQueryTest {

    @Test
    fun `a handled question means the core is started`() = assertTrue(ask { it.deliver(Activity.RESULT_OK) })

    @Test
    fun `a question nobody handles means the core is off`() = assertFalse(ask { it.deliver(Activity.RESULT_CANCELED) })

    @Test
    fun `a daemon that does not reply in time is not taken for off`() = assertTrue(ask { })

    @Test
    fun `a question that cannot be sent is not taken for off`() = assertTrue(ask { throw SecurityException() })

    private fun BroadcastReceiver.deliver(result: Int) {
        val finished = spy(this)
        doReturn(result).whenever(finished).resultCode
        finished.onReceive(null, null)
    }

    private fun ask(system: (BroadcastReceiver) -> Unit): Boolean {
        InMemoryStorage.clear() // The log level is a setting.
        val context = mock<Context>()
        doAnswer { system(it.getArgument(2)) }.whenever(context)
            .sendOrderedBroadcast(anyOrNull(), anyOrNull(), any(), anyOrNull(), any(), anyOrNull(), anyOrNull())
        return mockStatic(Log::class.java).use {
            mockConstruction(Intent::class.java).use {
                runBlocking { MessageHelper.isCoreStarted(context, timeoutMs = 50) }
            }
        }
    }
}
