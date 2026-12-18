package com.v2ray.ang.service

import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
import com.v2ray.ang.handler.DuplicateProfiles
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.util.LogUtil
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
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
) {
    private val requestedGroups = ConcurrentHashMap.newKeySet<String>()
    private val oneRunAtATime = Mutex()

    /** Returns at once if the group is already waiting or running. */
    suspend fun run(subId: String) {
        if (!requestedGroups.add(subId)) return
        try {
            oneRunAtATime.withLock { update(subId) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Config links update failed (group=$subId)", e)
        } finally {
            requestedGroups.remove(subId)
        }
    }

    private suspend fun update(subId: String) {
        val group = MmkvManager.decodeSubscription(subId) ?: return
        val links = group.configLinkList()
        if (!group.enabled || links.isEmpty()) return

        val sources = (links + group.url).filter(String::isNotEmpty).distinct()
        val contents = linkedMapOf<String, SubscriptionContent>()
        sources.forEachIndexed { index, link ->
            currentCoroutineContext().ensureActive()
            onDownload(group, index + 1, sources.size)
            download(link, group)?.let { contents[link] = it }
        }
        LogUtil.i(AppConfig.TAG, "Config links: downloaded ${contents.size} of ${sources.size} (group=$subId)")

        // Downloads block, so the service may have been stopped or the group deleted meanwhile.
        currentCoroutineContext().ensureActive()
        if (MmkvManager.decodeSubscription(subId) == null) return

        if (AngConfigManager.addNewConfigs(contents.values.map { it.text }, subId) > 0) {
            AngConfigManager.recordSubscriptionUpdate(subId, contents[group.url])
            testAndSelect(SubscriptionCache(subId, group))
        }
    }

    private suspend fun testAndSelect(group: SubscriptionCache) {
        val subId = group.guid
        val allResults = test(group, MmkvManager.decodeServerList(subId))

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
