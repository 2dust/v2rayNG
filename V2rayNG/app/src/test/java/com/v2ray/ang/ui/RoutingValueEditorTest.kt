package com.v2ray.ang.ui

import com.v2ray.ang.ui.mobile.BulkEntryMode
import com.v2ray.ang.ui.mobile.PackagePickerDraft
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RoutingValueEditorTest {
    @Test
    fun pastingRegexIntoAnEmptyBulkEditorKeepsItsLiteralComma() {
        val existing = emptyList<String>()
        val draft = existing.joinToString(BulkEntryMode.default.separator) + "regexp:a{1,3}"
        assertEquals(listOf("regexp:a{1,3}"), BulkEntryMode.default.parse(draft))
    }

    @Test
    fun defaultLineModePreservesOrderAndDuplicates() {
        val values = listOf("regexp:a{1,3}", "domain:example.com", "regexp:a{1,3}")
        assertEquals(values, BulkEntryMode.default.parse(values.joinToString("\r\n")))
    }

    @Test
    fun explicitCommaModeKeepsLegacyParsing() {
        assertEquals(
            listOf("domain:example.com", "domain:example.com", "geosite:category-test"),
            BulkEntryMode.Commas.parse(" domain:example.com, ,domain:example.com,geosite:category-test ")
        )
        assertEquals(emptyList<String>(), BulkEntryMode.Commas.parse(" , , "))
    }

    @Test
    fun confirmingPickerDraftAppendsOnlyNewPackages() {
        val existing = listOf("A")
        val draft = PackagePickerDraft.fromSelection(listOf("A", "B"))
        assertEquals("A, B", draft.text)
        assertEquals(listOf("A", "B"), draft.finish(existing, confirmed = true))
    }

    @Test
    fun cancelingPickerDraftKeepsOriginalPackages() {
        val existing = listOf("A")
        val draft = PackagePickerDraft.fromSelection(listOf("A", "B"))
        assertEquals("A, B", draft.text)
        assertEquals(listOf("A"), draft.finish(existing, confirmed = false))
    }
}
