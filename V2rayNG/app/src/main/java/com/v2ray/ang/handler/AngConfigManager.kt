package com.v2ray.ang.handler

import android.content.Context
import android.graphics.Bitmap
import android.text.TextUtils
import com.v2ray.ang.AngApplication
import com.v2ray.ang.AppConfig
import com.v2ray.ang.core.CoreConfigManager
import com.v2ray.ang.dto.SubscriptionContent
import com.v2ray.ang.dto.SubscriptionUpdateMessage
import com.v2ray.ang.dto.SubscriptionUpdateResult
import com.v2ray.ang.dto.UrlContentRequest
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.dto.entities.ServersCache
import com.v2ray.ang.dto.entities.SubscriptionCache
import com.v2ray.ang.dto.entities.SubscriptionItem
import com.v2ray.ang.dto.entities.SubscriptionUsageInfo
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.extension.isNotNullEmpty
import com.v2ray.ang.fmt.CustomFmt
import com.v2ray.ang.fmt.CustomOutboundFmt
import com.v2ray.ang.fmt.Hysteria2Fmt
import com.v2ray.ang.fmt.MasqueFmt
import com.v2ray.ang.fmt.ShadowsocksFmt
import com.v2ray.ang.fmt.SocksFmt
import com.v2ray.ang.fmt.TrojanFmt
import com.v2ray.ang.fmt.V2rayNFmt
import com.v2ray.ang.fmt.VlessFmt
import com.v2ray.ang.fmt.VmessFmt
import com.v2ray.ang.fmt.WireguardFmt
import com.v2ray.ang.helper.MessageHelper
import com.v2ray.ang.util.HttpUtil
import com.v2ray.ang.util.JsonUtil
import com.v2ray.ang.util.LogUtil
import com.v2ray.ang.util.QRCodeDecoder
import com.v2ray.ang.util.Utils
import okhttp3.Headers
import java.net.URI

object AngConfigManager {

    private data class ParsedProfile(
        val profile: ProfileItem,
        val rawConfig: String? = null,
    )

    // Parser mapping for different config types (lazy initialized)
    private val configFmtParsers: Map<String, (String) -> ProfileItem?> by lazy {
        mapOf(
            EConfigType.VMESS.protocolScheme to VmessFmt::parse,
            EConfigType.SHADOWSOCKS.protocolScheme to ShadowsocksFmt::parse,
            EConfigType.SOCKS.protocolScheme to SocksFmt::parse,
            AppConfig.SOCKS4 to SocksFmt::parse,
            AppConfig.SOCKS5 to SocksFmt::parse,
            EConfigType.TROJAN.protocolScheme to TrojanFmt::parse,
            EConfigType.VLESS.protocolScheme to VlessFmt::parse,
            EConfigType.WIREGUARD.protocolScheme to WireguardFmt::parse,
            EConfigType.HYSTERIA2.protocolScheme to Hysteria2Fmt::parse,
            EConfigType.MASQUE.protocolScheme to MasqueFmt::parse,
            AppConfig.HY2 to Hysteria2Fmt::parse,
        )
    }

    /**
     * Shares the configuration to the clipboard.
     *
     * @param context The context.
     * @param guid The GUID of the configuration.
     * @return The result code.
     */
    fun share2Clipboard(context: Context, guid: String): Int {
        try {
            val conf = shareConfig(guid)
            if (TextUtils.isEmpty(conf)) {
                return -1
            }

            Utils.setClipboard(context, conf)

        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config to clipboard", e)
            return -1
        }
        return 0
    }

    /**
     * Shares non-custom configurations to the clipboard.
     *
     * @param context The context.
     * @param serverList The list of server GUIDs.
     * @return The number of configurations shared.
     */
    fun shareNonCustomConfigsToClipboard(context: Context, serverList: List<String>): Int {
        try {
            val sb = StringBuilder()
            for (guid in serverList) {
                val url = shareConfig(guid)
                if (TextUtils.isEmpty(url)) {
                    continue
                }
                sb.append(url)
                sb.appendLine()
            }
            if (sb.count() > 0) {
                Utils.setClipboard(context, sb.toString())
            }
            return sb.lines().count() - 1
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share non-custom configs to clipboard", e)
            return -1
        }
    }

    /**
     * Shares the configuration as a QR code.
     *
     * @param guid The GUID of the configuration.
     * @return The QR code bitmap.
     */
    fun share2QRCode(guid: String): Bitmap? {
        try {
            val conf = shareConfig(guid)
            if (TextUtils.isEmpty(conf)) {
                return null
            }
            return QRCodeDecoder.createQRCode(conf)

        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config as QR code", e)
            return null
        }
    }

    /**
     * Shares the full content of the configuration to the clipboard.
     *
     * @param context The context.
     * @param guid The GUID of the configuration.
     * @return The result code.
     */
    fun shareFullContent2Clipboard(context: Context, guid: String?): Int {
        try {
            if (guid == null) return -1
            val result = CoreConfigManager.getV2rayConfig(context, guid)
            if (result.status) {
                Utils.setClipboard(context, result.content)
            } else {
                return -1
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share full content to clipboard", e)
            return -1
        }
        return 0
    }

    /**
     * Shares the configuration.
     *
     * @param guid The GUID of the configuration.
     * @return The configuration string.
     */
    private fun shareConfig(guid: String): String {
        try {
            val config = MmkvManager.decodeServerConfig(guid) ?: return ""

            return config.configType.protocolScheme + when (config.configType) {
                EConfigType.VMESS -> VmessFmt.toUri(config)
                EConfigType.SHADOWSOCKS -> ShadowsocksFmt.toUri(config)
                EConfigType.SOCKS -> SocksFmt.toUri(config)
                EConfigType.VLESS -> VlessFmt.toUri(config)
                EConfigType.TROJAN -> TrojanFmt.toUri(config)
                EConfigType.WIREGUARD -> WireguardFmt.toUri(config)
                EConfigType.HYSTERIA2 -> Hysteria2Fmt.toUri(config)
                EConfigType.MASQUE -> MasqueFmt.toUri(config)
                else -> {}
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to share config for GUID: $guid", e)
            return ""
        }
    }

    /**
     * Imports a batch of configurations.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @param append Whether to append the configurations.
     * @return A pair containing the number of configurations and subscriptions imported.
     */
    fun importBatchConfig(server: String?, subid: String, append: Boolean): Pair<Int, Int> {
        return try {
            val count = commitProfiles(parseConfigs(server, subid), subid, append)

            var countSub = parseBatchSubscription(server)
            if (countSub <= 0) {
                countSub = parseBatchSubscription(Utils.decode(server))
            }
            if (countSub > 0) {
                updateConfigViaSubAll()
            }

            count to countSub
        } catch (e: ProfileStorageException) {
            LogUtil.e(AppConfig.TAG, "Failed to store imported profiles", e)
            0 to 0
        }
    }

    /**
     * Parses a batch of subscriptions.
     *
     * @param servers The servers string.
     * @return The number of subscriptions parsed.
     */
    private fun parseBatchSubscription(servers: String?): Int {
        try {
            if (servers == null) {
                return 0
            }

            var count = 0
            servers.lines()
                .distinct()
                .forEach { str ->
                    if (Utils.isValidSubUrl(str)) {
                        count += importUrlAsSubscription(str)
                    }
                }
            return count
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to parse batch subscription", e)
        }
        return 0
    }

    /**
     * Parses a batch of configurations.
     *
     * @param servers The servers string.
     * @param subid The subscription ID.
     * @return The parsed configurations, last line first.
     */
    private fun parseBatchConfig(servers: String?, subid: String): List<ParsedProfile> {
        try {
            if (servers == null) {
                return emptyList()
            }
            val subItem = MmkvManager.decodeSubscription(subid)

            // Parse all configs first (no I/O during parsing)
            val configs = mutableListOf<ProfileItem>()
            val v2raynLines = mutableListOf<String>()

            servers.lines()
                .distinct()
                .reversed()
                .forEach {
                    if (it.startsWith(AppConfig.V2RAYNFMTS, ignoreCase = true)) {
                        v2raynLines.add(it)
                    } else {
                        val config = parseConfig(it, subid, subItem)
                        if (config != null) {
                            configs.add(config)
                        }
                    }
                }

            val v2raynConfigs = V2rayNFmt.parse(v2raynLines, subid)
            return (v2raynConfigs + configs).map(::ParsedProfile)
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to parse batch config (group=$subid): ${e.javaClass.simpleName}")
        }
        return emptyList()
    }

    /**
     * Commits parsed profiles before removing the profiles they replace.
     *
     * @param configs The parsed profiles to save.
     * @param subid The subscription ID; blank for an import without a subscription, which replaces nothing.
     * @param append Whether to append to the existing server list.
     * @return The number of profiles saved.
     */
    private fun commitProfiles(
        configs: List<ParsedProfile>,
        subid: String,
        append: Boolean,
    ): Int {
        val keyToProfile = linkedMapOf<String, ProfileItem>()
        val rawConfigs = mutableMapOf<String, String>()

        configs.forEach { parsed ->
            val key = Utils.getUuid()
            keyToProfile[key] = parsed.profile
            parsed.rawConfig?.let { raw -> rawConfigs[key] = raw }
        }

        MmkvManager.saveServerProfiles(
            profiles = keyToProfile,
            rawConfigs = rawConfigs,
            subscriptionId = subid,
            // A blank subid stores into the default group, whose profiles no subscription can restore.
            append = append || subid.isBlank(),
        )
        return configs.size
    }

    /**
     * Adds the configurations of downloaded files on top of the group, except the ones it already has.
     *
     * @param contents The downloaded texts, in the order their configurations should be listed.
     * @param subid The subscription ID.
     * @return The number of configurations found, including the ones already in the group.
     */
    internal fun addNewConfigs(contents: List<String>, subid: String): Int {
        // Saving puts each profile at the top, so the one to list first comes last.
        val found = contents.asReversed().flatMap { parseConfigs(it, subid) }.associateBy { Utils.getUuid() }
        val listed = MmkvManager.decodeServerList(subid).mapNotNull { guid ->
            MmkvManager.decodeServerConfig(guid)?.let { ServersCache(guid, it) }
        }
        val foundInListOrder = found.map { (guid, parsed) -> ServersCache(guid, parsed.profile) }.asReversed()
        val duplicates = DuplicateProfiles.findDuplicates(listed + foundInListOrder).toSet()
        commitProfiles(found.filterKeys { it !in duplicates }.values.toList(), subid, append = true)
        return found.size
    }

    /**
     * Parses a custom configuration server.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @return The parsed configurations, last one first.
     */
    private fun parseCustomConfigServer(server: String?, subid: String): List<ParsedProfile> {
        if (server == null) {
            return emptyList()
        }
        if (server.contains("inbounds")
            && server.contains("outbounds")
            && server.contains("routing")
        ) {
            try {
                val serverList: Array<Any> =
                    JsonUtil.fromJson(server, Array<Any>::class.java) ?: arrayOf()

                if (serverList.isNotEmpty()) {
                    return serverList.reversed().map { srv ->
                        val config = CustomFmt.parse(JsonUtil.toJson(srv))
                        config.subscriptionId = subid
                        config.description = generateDescription(config)
                        ParsedProfile(
                            profile = config,
                            rawConfig = JsonUtil.toJsonPretty(srv) ?: "",
                        )
                    }
                }
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to parse custom config server JSON array (group=$subid): ${e.javaClass.simpleName}")
            }

            try {
                // For compatibility
                val config = CustomFmt.parse(server)
                config.subscriptionId = subid
                config.description = generateDescription(config)
                return listOf(ParsedProfile(config, server))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to parse custom config server as single config (group=$subid): ${e.javaClass.simpleName}")
            }
            return emptyList()
        } else if (!server.contains("outbounds") && server.contains("protocol")) {
            try {
                val (config, rawOutbound) = CustomOutboundFmt.parse(server)
                config.subscriptionId = subid
                config.description = generateDescription(config)
                return listOf(ParsedProfile(config, rawOutbound))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to parse custom outbound (group=$subid): ${e.javaClass.simpleName}")
            }
            return emptyList()
        } else if (server.startsWith("[Interface]") && server.contains("[Peer]")) {
            try {
                val config = WireguardFmt.parseWireguardConfFile(server)
                config.subscriptionId = subid
                config.description = generateDescription(config)
                return listOf(ParsedProfile(config, server))
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Failed to parse WireGuard config file (group=$subid): ${e.javaClass.simpleName}")
            }
            return emptyList()
        } else {
            return emptyList()
        }
    }

    /**
     * Parses the configuration from a QR code or string.
     * Only parses and returns ProfileItem, does not save.
     *
     * @param str The configuration string.
     * @param subid The subscription ID.
     * @param subItem The subscription item.
     * @return The parsed ProfileItem or null if parsing fails or filtered out.
     */
    private fun parseConfig(
        str: String?,
        subid: String,
        subItem: SubscriptionItem?
    ): ProfileItem? {
        try {
            if (str == null || TextUtils.isEmpty(str)) {
                return null
            }

            val config = configFmtParsers.firstNotNullOfOrNull { (scheme, parser) ->
                if (str.startsWith(scheme)) parser(str) else null
            }

            if (config == null) {
                return null
            }

            // Apply filter
            if (subItem?.filter.isNotNullEmpty() && config.remarks.isNotNullEmpty()) {
                val matched = Regex(pattern = subItem?.filter.orEmpty())
                    .containsMatchIn(input = config.remarks)
                if (!matched) return null
            }

            config.subscriptionId = subid
            config.description = generateDescription(config)

            return config
        } catch (e: Exception) {
            // The message of a URI syntax exception repeats the whole config, credentials included.
            LogUtil.e(AppConfig.TAG, "Failed to parse config (group=$subid): ${e.javaClass.simpleName}")
            return null
        }
    }

    /**
     * Updates the configuration via all subscriptions.
     *
     * @return Detailed result of the subscription update operation.
     */
    fun updateConfigViaSubAll(): SubscriptionUpdateResult {
        return try {
            val subscriptions = MmkvManager.decodeSubscriptions()
            subscriptions.fold(SubscriptionUpdateResult()) { acc, subscription ->
                acc + updateConfigViaSub(subscription)
            }
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Failed to update config via all subscriptions", e)
            SubscriptionUpdateResult()
        }
    }

    /**
     * Updates the configuration via a subscription.
     *
     * @param it The subscription item.
     * @return Subscription update result.
     */
    fun updateConfigViaSub(it: SubscriptionCache): SubscriptionUpdateResult {
        try {
            // Check if disabled
            if (!it.subscription.enabled) {
                return SubscriptionUpdateResult(skipCount = 1)
            }

            // Replacing the configs here would erase what the links added, so the service updates these groups.
            if (it.subscription.hasConfigLinks()) {
                MessageHelper.sendMsg2SubscriptionService(
                    AngApplication.application,
                    SubscriptionUpdateMessage(AppConfig.MSG_SUB_UPDATE_START, true, listOf(it.guid))
                )
                return SubscriptionUpdateResult(backgroundCount = 1)
            }

            // Validate subscription info
            if (TextUtils.isEmpty(it.guid)
                || TextUtils.isEmpty(it.subscription.remarks)
                || TextUtils.isEmpty(it.subscription.url)
            ) {
                return SubscriptionUpdateResult(skipCount = 1)
            }

            val url = acceptableUrl(it.subscription.url, it.subscription.allowInsecureUrl)
                ?: return SubscriptionUpdateResult(failureCount = 1)
            LogUtil.i(AppConfig.TAG, "Updating subscription (group=${it.guid})")
            val content = downloadContent(url, it)
                ?: return SubscriptionUpdateResult(failureCount = 1)

            val count = commitProfiles(parseConfigs(content.text, it.guid), it.guid, append = false)
            if (count > 0) {
                recordSubscriptionUpdate(it.guid, content)
                LogUtil.i(AppConfig.TAG, "Subscription updated: $count configs (group=${it.guid})")
                return SubscriptionUpdateResult(
                    configCount = count,
                    successCount = 1
                )
            } else {
                // Got response but no valid configs parsed
                return SubscriptionUpdateResult(failureCount = 1)
            }
        } catch (e: Exception) {
            // The message can repeat the URL.
            LogUtil.e(AppConfig.TAG, "Failed to update subscription (group=${it.guid}): ${e.javaClass.simpleName}")
            return SubscriptionUpdateResult(failureCount = 1)
        }
    }

    /**
     * Downloads one config link of a group. Never logs the link.
     *
     * @return The content, or null if the link is not acceptable or the download failed.
     */
    internal fun downloadConfigLink(link: String, group: SubscriptionCache): SubscriptionContent? {
        val url = try {
            acceptableUrl(link, group.subscription.allowInsecureUrl)
        } catch (e: Exception) {
            // The message of a malformed URL exception repeats the link.
            LogUtil.w(AppConfig.TAG, "Config link rejected (group=${group.guid}): ${e.javaClass.simpleName}")
            null
        }
        return url?.let { downloadContent(it, group) }
    }

    private fun acceptableUrl(value: String, allowInsecure: Boolean): String? =
        HttpUtil.toIdnUrl(value).takeIf { Utils.isValidUrl(it) && (allowInsecure || Utils.isValidSubUrl(it)) }

    /**
     * Downloads through the running proxy first, then directly. Returns null if both fail.
     * Logs no exception messages, because they can repeat the URL.
     */
    private fun downloadContent(url: String, group: SubscriptionCache): SubscriptionContent? {
        val userAgent = group.subscription.userAgent
        val requestHeaders = group.subscription.requestHeaders
        val proxyUsername = SettingsManager.getSocksUsername()
        val proxyPassword = SettingsManager.getSocksPassword()

        // Account info (traffic, expiry, support link) the panel sends in the response headers.
        var usageInfo: SubscriptionUsageInfo? = null
        val captureUsageInfo: (Headers) -> Unit = { headers ->
            usageInfo = SubscriptionInfoParser.parse(
                userInfo = headers["Subscription-Userinfo"],
                profileTitle = headers["Profile-Title"],
                supportUrl = headers["Support-Url"],
                webPageUrl = headers["Profile-Web-Page-Url"],
            )
        }

        var configText = try {
            val httpPort = SettingsManager.getHttpPort()
            HttpUtil.getUrlContentWithUserAgent(
                UrlContentRequest(
                    url = url,
                    userAgent = userAgent,
                    requestHeaders = requestHeaders,
                    timeout = 15000,
                    httpPort = httpPort,
                    proxyUsername = proxyUsername,
                    proxyPassword = proxyPassword
                ),
                captureUsageInfo
            )
        } catch (e: Exception) {
            LogUtil.e(AppConfig.TAG, "Download through the proxy failed (group=${group.guid}): ${e.javaClass.simpleName}")
            ""
        }
        if (configText.isEmpty()) {
            configText = try {
                HttpUtil.getUrlContentWithUserAgent(
                    UrlContentRequest(
                        url = url,
                        userAgent = userAgent,
                        requestHeaders = requestHeaders
                    ),
                    captureUsageInfo
                )
            } catch (e: Exception) {
                LogUtil.e(AppConfig.TAG, "Direct download failed (group=${group.guid}): ${e.javaClass.simpleName}")
                ""
            }
        }
        return if (configText.isEmpty()) null else SubscriptionContent(configText, usageInfo)
    }

    /**
     * Saves the time of a successful update.
     * Reads the group again, so edits made during the download are kept and a deleted group stays deleted.
     *
     * @param optionalUrlContent The content of Optional URL, or null if it was not downloaded.
     */
    internal fun recordSubscriptionUpdate(subId: String, optionalUrlContent: SubscriptionContent?) {
        val current = MmkvManager.decodeSubscription(subId) ?: return
        current.lastUpdated = System.currentTimeMillis()
        // Replaced on every successful update so the box disappears if the panel stops sending the headers.
        if (optionalUrlContent != null) current.usageInfo = optionalUrlContent.usageInfo
        MmkvManager.encodeSubscription(subId, current)
    }

    /**
     * Removes invalid server configurations for a subscription.
     *
     * @param subId The subscription ID.
     */
    fun removeInvalidServer(subId: String) {
        val serverList = MmkvManager.decodeServerList(subId)
        val invalidServers = serverList.filter {
            val aff = MmkvManager.decodeServerAffiliationInfo(it)
            aff != null && aff.testDelayMillis < 0L
        }
        MmkvManager.removeServers(invalidServers, subId)
    }

    /**
     * Sorts servers by test results for a subscription.
     *
     * @param subId The subscription ID.
     */
    fun sortByTestResultsForSub(subId: String) {
        val serverList = MmkvManager.decodeServerList(subId)
        if (serverList.isEmpty()) return

        val sorted = serverList
            .map { guid ->
                val delay =
                    MmkvManager.decodeServerAffiliationInfo(guid)?.testDelayMillis ?: 0L
                guid to if (delay <= 0L) Long.MAX_VALUE else delay
            }
            .sortedBy { it.second }
            .map { it.first }
            .toMutableList()
        MmkvManager.encodeServerList(sorted, subId)
    }

    /**
     * Parses a text in any supported format: base64, plain lines or custom JSON.
     *
     * @param server The server string.
     * @param subid The subscription ID.
     * @return The parsed configurations, in the order they have to be saved.
     */
    private fun parseConfigs(server: String?, subid: String): List<ParsedProfile> =
        parseBatchConfig(Utils.decode(server), subid)
            .ifEmpty { parseBatchConfig(server, subid) }
            .ifEmpty { parseCustomConfigServer(server, subid) }

    /**
     * Imports a URL as a subscription.
     *
     * @param url The URL.
     * @return The number of subscriptions imported.
     */
    private fun importUrlAsSubscription(url: String): Int {
        val subscriptions = MmkvManager.decodeSubscriptions()
        subscriptions.forEach {
            if (it.subscription.url == url) {
                return 0
            }
        }
        val uri = URI(Utils.fixIllegalUrl(url))
        val subItem = SubscriptionItem()
        subItem.remarks = uri.fragment ?: "import sub"
        subItem.url = url
        MmkvManager.encodeSubscription("", subItem)
        return 1
    }

    /** Generates a description for the profile.
     *
     * @param profile The profile item.
     * @return The generated description.
     */
    fun generateDescription(profile: ProfileItem): String {
        // Hide xxx:xxx:***/xxx.xxx.xxx.***
        val server = profile.server
        val port = profile.serverPort
        if (server.isNullOrBlank() && port.isNullOrBlank()) return ""

        val addrPart = server?.let {
            if (it.contains(":"))
                it.split(":").take(2).joinToString(":", postfix = ":***")
            else
                it.split('.').dropLast(1).joinToString(".", postfix = ".***")
        } ?: ""

        return "$addrPart : ${port ?: ""}"
    }
}
