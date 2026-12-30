package com.v2ray.ang.shizuku

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TetheringPlatformCompatTest {

    @Test
    fun callbackWaitPreservesThePlatformResultAndRejectsMissingReplies() {
        assertEquals(5, awaitTetheringCallback(0) { it(5) })
        assertEquals(ShizukuTetheringService.RESULT_INTERNAL_ERROR, awaitTetheringCallback(0) {})
    }
}
