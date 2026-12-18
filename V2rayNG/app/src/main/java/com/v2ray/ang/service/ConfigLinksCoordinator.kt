package com.v2ray.ang.service

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.handler.AngConfigManager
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
        }
    }
}
