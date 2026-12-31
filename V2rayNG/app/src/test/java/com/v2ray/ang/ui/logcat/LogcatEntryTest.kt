package com.v2ray.ang.ui.logcat

import com.v2ray.ang.ui.mobile.splitLogcatLine
import com.v2ray.ang.vm.createLogcatEntries
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LogcatEntryTest {
    @Test
    fun untaggedLinesKeepTheWholeMessage() {
        for (line in listOf("", "plain message", "\tat repeatedFrame(File.kt:42)", "status (pending)")) {
            assertEquals(line to "", splitLogcatLine(line))
        }
    }

    @Test
    fun timestampedLinesSplitOnlyAtTheFirstMessageDelimiter() {
        val line = "08-31 04:32:41.187 I/GoLog (42):  first (context): second  "
        assertEquals("08-31 04:32:41.187 I/GoLog" to "first (context): second", splitLogcatLine(line))
        assertEquals("I/GoLog" to "", splitLogcatLine("I/GoLog (42):"))
    }

    @Test
    fun emptyLogProducesNoEntries() {
        assertTrue(createLogcatEntries(emptyList()).isEmpty())
    }

    @Test
    fun identicalTimestampedLinesHaveUniqueKeysWithoutLosingMessages() {
        val line = "08-31 04:32:41.187 I/GoLog (42): repeated message"
        val logs = listOf(line, line, line)
        val entries = createLogcatEntries(logs)

        assertEquals(logs, entries.map { it.text })
        assertEquals(3, entries.map { it.key }.distinct().size)
    }

    @Test
    fun preservesNewestFirstOrderAndOriginalText() {
        val logs = listOf("newest", "\tat repeatedFrame(File.kt:42)", "middle", "\tat repeatedFrame(File.kt:42)")
        val entries = createLogcatEntries(logs)

        assertEquals(logs, entries.map { it.text })
        assertEquals(logs.joinToString("\n"), entries.joinToString("\n") { it.text })
        assertEquals(logs.size, entries.map { it.key }.distinct().size)
    }

    @Test
    fun filteringOtherLinesPreservesKeysOfEveryMatchingOccurrence() {
        val logs = listOf("match", "other", "match", "last")
        val entries = createLogcatEntries(logs)
        val filtered = createLogcatEntries(logs.filter { it.contains("match") })

        assertEquals(entries.filter { it.text.contains("match") }, filtered)
        assertTrue(createLogcatEntries(logs.filter { it.contains("missing") }).isEmpty())
        assertEquals(entries, createLogcatEntries(logs))
    }

    @Test
    fun refreshWithNewerLinesPreservesExistingOccurrenceKeys() {
        val logs = listOf("repeated", "older", "repeated")
        val entries = createLogcatEntries(logs)
        val refreshed = createLogcatEntries(listOf("newest", "repeated") + logs)

        assertEquals(entries, refreshed.takeLast(entries.size))
        assertEquals(refreshed.size, refreshed.map { it.key }.distinct().size)
    }

    @Test
    fun emptyAndKeyLikeMessagesRemainDistinct() {
        val logs = listOf("", "0:", "", "1:message", "message", "message")
        val entries = createLogcatEntries(logs)

        assertEquals(logs, entries.map { it.text })
        assertEquals(logs.size, entries.map { it.key }.distinct().size)
    }
}
