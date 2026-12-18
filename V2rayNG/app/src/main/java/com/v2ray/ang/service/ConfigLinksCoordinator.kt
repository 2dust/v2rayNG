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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Updates groups that have config links, one group at a time. */
internal class ConfigLinksCoordinator(
    /** Returns null when the link is not acceptable or its download fails. */
    private val download: (link: String, group: SubscriptionItem) -> SubscriptionContent?,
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
    suspend fun run(subId: String) = runOnce(subId) { downloadAll(subId) }

    /** Applies the updates that waited for the core to stop, without downloading again. */
    suspend fun resume() = MmkvManager.decodeWaitingGroups().forEach { runOnce(it) { emptyMap() } }

    private suspend fun runOnce(subId: String, newContents: suspend () -> Map<String, SubscriptionContent>) {
        if (!requestedGroups.add(subId)) return
        try {
            oneRunAtATime.withLock { update(subId, newContents()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Config links update failed (group=$subId)", e)
        } finally {
            requestedGroups.remove(subId)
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
            download(link, group)?.let { contents[link] = it }
        }
        LogUtil.i(AppConfig.TAG, "Config links: downloaded ${contents.size} of ${sources.size} (group=$subId)")
        return contents
    }

    private suspend fun update(subId: String, downloaded: Map<String, SubscriptionContent>) {
        val saved = MmkvManager.decodeWaitingUpdate(subId)?.contents.orEmpty()
        if (downloaded.isEmpty() && saved.isEmpty()) {
            MmkvManager.removeWaitingUpdate(subId)
            return
        }
        val vpnOn = isVpnOn()
        currentCoroutineContext().ensureActive()

        // Read only now, because the group may have been edited or deleted during the download, the wait or the question.
        val group = MmkvManager.decodeSubscription(subId)
        // Kept while the group is disabled.
        if (group?.enabled == false) return
        // Only links the group still has, so nothing is left of a deleted group or a cleared box.
        val contents = linkedMapOf<String, SubscriptionContent>()
        group?.sources()?.forEach { link -> (downloaded[link] ?: saved[link])?.let { contents[link] = it } }
        if (group == null || contents.isEmpty()) {
            MmkvManager.removeWaitingUpdate(subId)
            return
        }

        if (vpnOn) {
            if (contents != saved) MmkvManager.encodeWaitingUpdate(subId, WaitingUpdate(contents))
            LogUtil.i(AppConfig.TAG, "Config links: ${contents.size} downloads wait for the core to stop (group=$subId)")
            return
        }

        val found = AngConfigManager.addNewConfigs(contents.values.map { it.text }, subId)
        MmkvManager.removeWaitingUpdate(subId)
        if (found > 0) {
            AngConfigManager.recordSubscriptionUpdate(subId, contents[group.url])
            testAndSelect(SubscriptionCache(subId, group))
        }
    }

    /** Optional URL counts as one more link, but only next to links: without them it replaces the group's configs. */
    private fun SubscriptionItem.sources(): List<String> {
        val links = configLinkList()
        return if (links.isEmpty()) emptyList() else (links + url).filter(String::isNotEmpty).distinct()
    }

    /** A restart looks like a stop for a moment, so the core is off only if it still is a little later. */
    private suspend fun isVpnOn(): Boolean {
        if (isCoreStarted()) return true
        delay(restartSettleMs)
        return isCoreStarted()
    }

    private suspend fun testAndSelect(group: SubscriptionCache) {
        val subId = group.guid
        val allResults = test(group, MmkvManager.decodeServerList(subId))

        // The last check. From here on nothing suspends, so the list never stays without a selected config.
        if (isVpnOn()) {
            LogUtil.i(AppConfig.TAG, "Config links: the core was started during the test, nothing changed (group=$subId)")
            return
        }

        // The list may have been edited during the test.
        val listed = MmkvManager.decodeServerList(subId)
        val results = allResults.filterKeys(listed.toSet()::contains)
        if (results.values.none { it > 0 }) {
            LogUtil.i(AppConfig.TAG, "Config links: no working config, nothing changed (group=$subId)")
            return
        }

        onStage(group.subscription, R.string.title_del_invalid_config)
        MmkvManager.removeServers(results.filterValues { it < 0 }.keys.toList(), subId)

        onStage(group.subscription, R.string.title_del_duplicate_config)
        // The first copy stays, so the fastest one has to come first.
        val fastestFirst = MmkvManager.decodeServerList(subId)
            .sortedBy { guid -> results[guid]?.takeIf { it > 0 } ?: Long.MAX_VALUE }
            .mapNotNull { guid -> MmkvManager.decodeServerConfig(guid)?.let { ServersCache(guid, it) } }
        MmkvManager.removeServers(DuplicateProfiles.findDuplicates(fastestFirst), subId)

        onStage(group.subscription, R.string.title_sort_by_test_results)
        // Sorting reads stored delays, which may come from an earlier run or a test on the main screen.
        val remaining = MmkvManager.decodeServerList(subId)
        MmkvManager.clearAllTestDelayResults(remaining)
        remaining.forEach { guid -> results[guid]?.let { MmkvManager.encodeServerTestDelayMillis(guid, it) } }
        AngConfigManager.sortByTestResultsForSub(subId)

        MmkvManager.decodeServerList(subId).firstOrNull()?.let(MmkvManager::setSelectServer)
        LogUtil.i(AppConfig.TAG, "Config links: ${remaining.size} of ${listed.size} configs kept (group=$subId)")
    }
}
