package com.v2ray.ang.core

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig.OutboundBean.StreamSettingsBean.FinalMaskBean
import com.v2ray.ang.util.JsonUtil

/** Translate legacy custom JSON before the typed model or Xray can discard its fields. */
internal object OutboundConfigMigration {
    fun tcpPreference(legacy: String?): String {
        val limit = legacy?.trim()?.toShortOrNull() ?: return AppConfig.DEFAULT_MUX_MAX_INNER_CONNS
        return legacyTcpLimit(limit.toInt()).toString()
    }

    // The legacy outbound handler raised every non-negative TCP limit below 128 to 128.
    private fun legacyTcpLimit(concurrency: Int): Int = if (concurrency < 0) 0 else concurrency.coerceAtLeast(128)

    fun parseConfig(raw: String): JsonObject {
        val config = requireNotNull(JsonUtil.parseString(raw)) { "Invalid custom configuration" }
        config.normalizeKeys("inbounds", "outbounds", "routing", "remarks", "policy", "stats")
        config.arrayField("inbounds")?.forEach { if (it.isJsonObject) it.asJsonObject.normalizeKeys("protocol") }
        config.arrayField("outbounds")?.forEach {
            if (it.isJsonObject) migrate(it.asJsonObject)
        }
        return config
    }

    fun parseOutbound(raw: String): JsonObject =
        requireNotNull(JsonUtil.parseString(raw)) { "Invalid custom outbound JSON" }.also(::migrate)

    private fun migrate(outbound: JsonObject) {
        outbound.normalizeKeys("protocol", "tag", "settings", "mux", "streamSettings")
        val protocol = outbound.stringField("protocol")?.lowercase().orEmpty()
        val settings = outbound.objectField("settings")
        val supportsMux = protocol == "vless" || protocol == "vmess"
        if (protocol in accountFields || protocol == "hysteria" || protocol == "masque") {
            requireNotNull(settings) { "Missing settings.address for $protocol" }
            settings.normalizeKeys("address", "port", "level", "email", "headers", "multiplex", "reverse", "version", "remoteDNS")
            accountFields[protocol]?.let { settings.migrateEndpoint(protocol, it) }
            require(!settings.stringField("address").isNullOrBlank()) { "Missing settings.address for $protocol" }
        }
        if (protocol == "wireguard") {
            settings?.normalizeKeys("remoteDNS")
            settings?.arrayField("remoteDNS")?.let { dns ->
                val ips = CoreOutboundBuilder.wireGuardDns(dns.map { it.asString })
                require(dns.size() == 0 || ips.isNotEmpty()) { "WireGuard remoteDNS needs a resolver IP" }
                settings.add("remoteDNS", JsonUtil.toJsonTree(ips))
            }
        }
        outbound.objectField("streamSettings")?.let(::migrateTransport)

        val mux = outbound.remove("mux")?.takeUnless { it.isJsonNull }
        if (supportsMux && settings?.get("multiplex")?.isJsonNull == false) {
            val native = requireNotNull(settings.objectField("multiplex")) { "Invalid settings.multiplex" }
            native.normalizeKeys("maxInnerConns", "xudpMaxInnerConns", "maxReuseTimes", "xudpMaxReuseTimes", "xudpProxyUDP443")
        } else if (mux != null) {
            migrateMux(mux, if (supportsMux) settings else null)
        }
    }

    private fun migrateMux(mux: JsonElement, settings: JsonObject?) {
        require(mux.isJsonObject) { "Invalid legacy mux" }
        val legacy = mux.asJsonObject
        legacy.normalizeKeys("enabled", "concurrency", "xudpConcurrency", "xudpProxyUDP443")
        val enabled = legacy["enabled"]?.takeUnless { it.isJsonNull } ?: return
        require(enabled.isJsonPrimitive && enabled.asJsonPrimitive.isBoolean) { "Invalid legacy mux enabled" }
        if (!enabled.asBoolean) return
        require(settings != null) {
            "Enabled mux requires VLESS or VMess. Disable mux explicitly or change the outbound protocol."
        }
        val policy = legacy["xudpProxyUDP443"]?.takeUnless { it.isJsonNull }
        require(policy == null || policy.isJsonPrimitive) { "Invalid legacy mux xudpProxyUDP443" }
        val udp443 = policy?.asString.orEmpty().ifEmpty { "reject" }
        require(udp443 in setOf("reject", "allow", "skip")) { "Invalid legacy mux xudpProxyUDP443" }
        val multiplex = CoreOutboundBuilder.buildMultiplex(
            tcp = legacyTcpLimit(legacy.poolSize("concurrency")),
            udp = legacy.poolSize("xudpConcurrency"),
            udp443 = udp443
        ) ?: return
        settings.add("multiplex", JsonUtil.toJsonTree(multiplex))
    }

    // Only these fields belonged to the selected legacy account, in addition to level and email.
    private val accountFields = mapOf(
        "vless" to listOf("id", "encryption", "flow", "testpre", "testseed"),
        "vmess" to listOf("id", "security", "experiments"),
        "http" to listOf("user", "pass"),
        "socks" to listOf("user", "pass"),
        "trojan" to listOf("password"),
        "shadowsocks" to listOf("method", "password")
    )

    private fun JsonObject.migrateEndpoint(protocol: String, fields: List<String>) {
        val key = if (protocol == "vless" || protocol == "vmess") "vnext" else "servers"
        normalizeKeys(key, *fields.toTypedArray())
        if (!has(key)) return
        // A flat address selected the entire flat account in the old parser.
        if (get("address")?.isJsonNull == false) {
            remove(key)
            return
        }
        val endpoint = requireNotNull(singleObject(key))
        remove(key)
        endpoint.normalizeKeys("address", "port", "users")
        val optionalUser = protocol == "http" || protocol == "socks"
        val account = when {
            key == "vnext" -> endpoint.singleObject("users")
            optionalUser -> endpoint.singleObject("users", optional = true)
            else -> endpoint
        }
        val names = fields + listOf("level", "email")
        account?.normalizeKeys("reverse", *names.toTypedArray())
        if (optionalUser && account != null) {
            require(!account.stringField("user").isNullOrEmpty()) {
                "Legacy servers.users requires a nonempty username for authentication"
            }
        }
        // Never inherit ignored flat credentials or promote arbitrary user fields such as headers.
        add("address", endpoint["address"])
        add("port", endpoint["port"])
        if (protocol == "vless") {
            remove("reverse")
            require(account?.get("reverse")?.isJsonNull != false) { "VLESS reverse requires flat settings" }
        }
        for (name in names) {
            remove(name)
            account?.get(name)?.let { add(name, it) }
        }
    }

    private fun migrateTransport(stream: JsonObject) {
        stream.normalizeKeys("network", "method", "xhttpSettings", "splithttpSettings", "finalmask")
        // Xray gives xhttpSettings precedence over its old spelling regardless of key order.
        val alias = stream.remove("splithttpSettings")
        if (alias != null && stream.objectField("xhttpSettings") == null) stream.add("xhttpSettings", alias)
        validateTransport(
            stream.stringField("method") ?: stream.stringField("network"),
            stream.objectField("xhttpSettings"),
            stream.objectField("finalmask")
        )
    }

    fun validateTransport(network: String?, xhttp: JsonObject?, finalMask: Any?) {
        // "extra" replaces the individual XHTTP options in Xray.
        xhttp?.normalizeKeys("extra")
        val options = xhttp?.objectField("extra") ?: xhttp
        options?.normalizeKeys("scMaxEachPostBytes")
        val range = options?.get("scMaxEachPostBytes")?.takeIf { it.isJsonPrimitive }?.asString
        if (range != null && '-' in range) {
            val bounds = range.split('-').map { it.toIntOrNull() }
            require(bounds.all { it != null && it > 0 } || bounds.all { it == 0 }) {
                "XHTTP scMaxEachPostBytes needs positive bounds or 0 for the default"
            }
        }
        // Generated Hysteria uses a typed mask unless the profile overrides it with JSON.
        if (finalMask is FinalMaskBean) {
            checkRate("brutalUp", finalMask.quicParams?.brutalUp)
            checkRate("brutalDown", finalMask.quicParams?.brutalDown)
            return
        }
        if (finalMask !is JsonObject) return
        finalMask.normalizeKeys("quicParams", "udp")
        val quic = finalMask.objectField("quicParams")
        quic?.normalizeKeys("brutalUp", "brutalDown")
        if (network.equals("xhttp", true) || network.equals("splithttp", true)) {
            quic?.checkCongestion("XHTTP")
        }
        checkRate("brutalUp", quic?.stringField("brutalUp"))
        checkRate("brutalDown", quic?.stringField("brutalDown"))
        for (entry in finalMask.arrayField("udp") ?: return) {
            val mask = entry.asJsonObject
            mask.normalizeKeys("type", "settings")
            if (!mask.stringField("type").equals("xdns", true)) continue
            val settings = mask.objectField("settings") ?: continue
            settings.normalizeKeys("resolvers")
            for (resolver in settings.arrayField("resolvers") ?: continue) {
                resolver.asJsonObject.normalizeKeys("quicConfig")
                resolver.asJsonObject.objectField("quicConfig")?.checkCongestion("XDNS")
            }
        }
    }

    private fun JsonObject.checkCongestion(transport: String) {
        normalizeKeys("congestion")
        require(!stringField("congestion").equals("brutal", true)) {
            "$transport does not support brutal. Choose bbr, reno or force-brutal with an upload rate."
        }
    }

    private val bandwidth = Regex("""([0-9.]+)\s*([kmgt]?)(?:b|bps)?""")

    private fun checkRate(field: String, value: String?) {
        val match = bandwidth.matchEntire(value?.trim()?.lowercase() ?: return) ?: return
        val rate = match.groupValues[1].toDoubleOrNull() ?: return
        val scale = when (match.groupValues[2]) {
            "k" -> 1e3
            "m" -> 1e6
            "g" -> 1e9
            "t" -> 1e12
            else -> 1.0
        }
        // Xray now uses decimal bandwidth units. Never silently raise a configured rate.
        require(rate == 0.0 || rate * scale >= 524288) {
            "$field requires at least 524288 bps (525 kbps) or 0 to disable the limit"
        }
    }

    private fun JsonObject.stringField(key: String) =
        get(key)?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString

    private fun JsonObject.arrayField(key: String) = get(key)?.takeIf { it.isJsonArray }?.asJsonArray

    private fun JsonObject.objectField(key: String) = get(key)?.takeIf { it.isJsonObject }?.asJsonObject

    // Go's JSON decoder matches field names case-insensitively. Leave user-defined keys alone.
    private fun JsonObject.normalizeKeys(vararg names: String) {
        for (key in keySet().toList()) {
            val name = names.firstOrNull { it.equals(key, ignoreCase = true) } ?: continue
            if (key == name) continue
            require(!has(name)) { "Ambiguous custom field $name" }
            add(name, remove(key))
        }
    }

    private fun JsonObject.singleObject(key: String, optional: Boolean = false): JsonObject? {
        val value = get(key)?.takeUnless { it.isJsonNull }
        require(value == null || value.isJsonArray) { "Expected an array in legacy $key" }
        val entries = value?.asJsonArray
        if (optional && (entries == null || entries.size() == 0)) return null
        val entry = entries?.singleOrNull()
        require(entry != null && entry.isJsonObject) { "Expected exactly one object in legacy $key" }
        return entry.asJsonObject
    }

    private fun JsonObject.poolSize(key: String): Int {
        val value = get(key)?.takeUnless { it.isJsonNull } ?: return 0
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber) { "Invalid legacy mux $key" }
        // Array imports can reserialize integer values as e.g. 8.0.
        return try {
            value.asBigDecimal.shortValueExact().toInt()
        } catch (e: ArithmeticException) {
            throw IllegalArgumentException("Invalid legacy mux $key", e)
        }
    }
}
