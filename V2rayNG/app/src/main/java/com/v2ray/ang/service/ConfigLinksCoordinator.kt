package com.v2ray.ang.service

import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.WaitingUpdate
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.DuplicateProfiles
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Updates groups that have config links, one group at a time. */
internal class ConfigLinksCoordinator(
    /** Returns null when the link is not acceptable or its download fails. */
    private val download: (link: String, group: SubscriptionCache) -> SubscriptionContent?,
    private val onDownload: (group: SubscriptionItem, current: Int, total: Int) -> Unit,
    /** Returns the delay of each config that got a result, negative when it failed. Stops when its caller is cancelled. */
    private val test: suspend (group: SubscriptionCache, guids: List<String>) -> Map<String, Long>,
    private val onStage: (group: SubscriptionItem, titleResId: Int) -> Unit,
    private val isCoreStarted: suspend () -> Boolean,
    private val restartSettleMs: Long = 3_000L,
) {
    private val requestedGroups = ConcurrentHashMap.newKeySet<String>()
    private val oneRunAtATime = Mutex()

    /** Returns at once if the group is already waiting or running. */
    suspend fun run(subId: String) {
        if (!requestedGroups.add(subId)) return
        try {
            runInTurn(subId) { downloadAll(subId) }
        } finally {
            requestedGroups.remove(subId)
        }
    }

    /**
     * Finishes the updates that waited for the core to stop, without downloading again.
     * Waits for a run that is ending because the core started, as that run may have missed the stop.
     */
    suspend fun resume() = MmkvManager.decodeWaitingGroups().forEach { runInTurn(it) { emptyMap() } }

    private suspend fun runInTurn(subId: String, newContents: suspend () -> Map<String, SubscriptionContent>) {
        try {
            oneRunAtATime.withLock { update(subId, newContents()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Config links update failed (group=$subId)", e)
        }
    }

    private suspend fun downloadAll(subId: String): Map<String, SubscriptionContent> {
        val group = MmkvManager.decodeSubscription(subId) ?: return emptyMap()
        if (!group.enabled) return emptyMap()

        val sources = group.sources()
        val contents = linkedMapOf<String, SubscriptionContent>()
        sources.forEachIndexed { index, link ->
            currentCoroutineContext().ensureActive()
            onDownload(group, index + 1, sources.size)
            download(link, SubscriptionCache(subId, group))?.let { contents[link] = it }
        }
        LogUtil.i(AppConfig.TAG, "Config links: downloaded ${contents.size} of ${sources.size} (group=$subId)")
        return contents
    }

    private suspend fun update(subId: String, downloaded: Map<String, SubscriptionContent>) {
        val saved = MmkvManager.decodeWaitingUpdate(subId) ?: WaitingUpdate()
        if (downloaded.isEmpty() && saved == WaitingUpdate()) {
            MmkvManager.removeWaitingUpdate(subId)
            return
        }
        val coreOn = isCoreOn()
        currentCoroutineContext().ensureActive()

        // Read only now, because the group may have been edited or deleted during the download, the wait or the question.
        val group = MmkvManager.decodeSubscription(subId)
        // Kept while the group is disabled.
        if (group?.enabled == false) return
        // Only links the group still has, so nothing is left of a deleted group or a cleared box.
        val sources = group?.sources().orEmpty()
        val contents = linkedMapOf<String, SubscriptionContent>()
        sources.forEach { link -> (downloaded[link] ?: saved.contents[link])?.let { contents[link] = it } }
        if (group == null || sources.isEmpty() || (contents.isEmpty() && !saved.needsTest)) {
            MmkvManager.removeWaitingUpdate(subId)
            return
        }

        if (coreOn) {
            val waiting = saved.copy(contents = contents)
            if (waiting != saved) MmkvManager.encodeWaitingUpdate(subId, waiting)
            LogUtil.i(AppConfig.TAG, "Config links: ${contents.size} downloads wait for the core to stop (group=$subId)")
            return
        }

        // Saved before adding, so a process that dies meanwhile loses no download and leaves no config untested.
        MmkvManager.encodeWaitingUpdate(subId, WaitingUpdate(contents, needsTest = true))
        val found = AngConfigManager.addNewConfigs(contents.values.map { it.text }, subId)
        if (found == 0 && !saved.needsTest) {
            MmkvManager.removeWaitingUpdate(subId)
            return
        }
        if (found > 0) AngConfigManager.recordSubscriptionUpdate(subId, contents[group.url])
        MmkvManager.encodeWaitingUpdate(subId, WaitingUpdate(needsTest = true))
        if (testAndSelect(SubscriptionCache(subId, group))) MmkvManager.removeWaitingUpdate(subId)
    }

    /** Optional URL counts as one more link, but only next to links: without them it replaces the group's configs. */
    private fun SubscriptionItem.sources(): List<String> {
        val links = configLinkList()
        return if (links.isEmpty()) emptyList() else (links + url).filter(String::isNotEmpty).distinct()
    }

    /** A restart looks like a stop for a moment, so the core is off only if it still is a little later. */
    private suspend fun isCoreOn(): Boolean {
        if (isCoreStarted()) return true
        delay(restartSettleMs)
        return isCoreStarted()
    }

    /** Returns null when the core starts first, which cancels the test. */
    private suspend fun testUntilCoreOn(group: SubscriptionCache): Map<String, Long>? = coroutineScope {
        val testing = async { test(group, MmkvManager.decodeServerList(group.guid)) }
        val coreOn = launch { while (!isCoreStarted()) delay(CORE_CHECK_INTERVAL_MS) }
        select {
            testing.onAwait { it }
            coreOn.onJoin { null }
        }.also { coroutineContext.cancelChildren() }
    }

    /** Returns false when the group still has to be tested, because the core was started or the group was disabled. */
    private suspend fun testAndSelect(group: SubscriptionCache): Boolean {
        val subId = group.guid
        val allResults = testUntilCoreOn(group)

        // The last check. From here on nothing suspends, so a clean-up that has begun also ends.
        if (allResults == null || isCoreOn()) {
            LogUtil.i(AppConfig.TAG, "Config links: the core was started, the test waits until it stops (group=$subId)")
            return false
        }

        // The group and its list may have been edited during the test.
        val current = MmkvManager.decodeSubscription(subId)
        if (current?.hasConfigLinks() != true) return true
        if (!current.enabled) return false
        val listed = MmkvManager.decodeServerList(subId)
        val results = allResults.filterKeys(listed.toSet()::contains)
        if (results.values.none { it > 0 }) {
            LogUtil.i(AppConfig.TAG, "Config links: no working config, nothing changed (group=$subId)")
            return true
        }

        // In the order of the sort below, where a config without a delay comes last.
        val delayOrder = compareBy<String> { guid -> results[guid]?.takeIf { it > 0 } ?: Long.MAX_VALUE }
        // Selected before anything is deleted, because the core can start at any moment and needs a selected config.
        MmkvManager.setSelectServer(listed.minWith(delayOrder))

        onStage(current, R.string.title_del_invalid_config)
        MmkvManager.removeServers(results.filterValues { it < 0 }.keys.toList(), subId)

        onStage(current, R.string.title_del_duplicate_config)
        // The first copy stays, so the fastest one has to come first.
        val fastestFirst = MmkvManager.decodeServerList(subId)
            .sortedWith(delayOrder)
            .mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { ServersCache(guid, it) } }
        MmkvManager.removeServers(DuplicateProfiles.findDuplicates(fastestFirst), subId)

        onStage(current, R.string.title_sort_by_test_results)
        // Sorting reads stored delays, which may come from an earlier run or a test on the main screen.
        val remaining = MmkvManager.decodeServerList(subId)
        MmkvManager.clearAllTestDelayResults(remaining)
        remaining.forEach { guid -> results[guid]?.let { MmkvManager.encodeServerTestDelayMillis(guid, it) } }
        AngConfigManager.sortByTestResultsForSub(subId)

        LogUtil.i(AppConfig.TAG, "Config links: ${remaining.size} of ${listed.size} configs kept (group=$subId)")
        return true
    }

    private companion object {
        const val CORE_CHECK_INTERVAL_MS = 1_000L
    }
}
