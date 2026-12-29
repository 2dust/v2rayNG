package com.v2ray.ang.vm

import com.v2ray.ang.dto.AppInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PerAppSortTest {
    private val checked = AppInfo("Z", "checked", false, 1, 10)
    private val newest = AppInfo("B", "new", true, 0, 30)
    private val middle = AppInfo("A", "middle", false, 0, 20)
    private val apps = listOf(checked, middle, newest)
    private val selection = mutableSetOf("checked")

    @Test
    fun recentOrderIgnoresSelectionAndSystemStatus() {
        val snapshot = apps.map { it.copy() }
        assertEquals(listOf(newest, middle, checked), sortPerAppList(apps, selection, true))
        assertEquals(snapshot, apps)
        assertEquals(setOf("checked"), selection)
        assertEquals(listOf(newest, middle, checked), sortPerAppList(apps, setOf("middle"), true))
    }

    @Test
    fun defaultRestoresSelectedThenUserThenSystemOrder() {
        val recent = sortPerAppList(apps, selection, true)
        assertEquals(apps, sortPerAppList(recent, selection, false))
        assertEquals(listOf(middle, checked, newest), sortPerAppList(recent, emptySet(), false))
    }

    @Test
    fun packageNameBreaksTiesAndUnknownTimesComeLast() {
        val a = checked.copy(packageName = "a")
        val missing = middle.copy(firstInstallTime = 0)
        val invalid = newest.copy(firstInstallTime = -1)
        val input = listOf(invalid, checked, missing, a)
        assertEquals(listOf(a, checked, missing, invalid), sortPerAppList(input, selection, true))
    }
}
