package com.v2ray.ang.core

import com.google.gson.JsonObject
import com.v2ray.ang.util.JsonUtil

/** Translate legacy custom JSON before the typed model or Xray can discard its fields. */
internal object OutboundConfigMigration {
    fun parseConfig(raw: String): JsonObject? {
        val config = JsonUtil.parseString(raw) ?: return null
        config["outbounds"]?.takeIf { it.isJsonArray }?.asJsonArray?.forEach {
            if (it.isJsonObject) migrate(it.asJsonObject)
        }
        return config
    }

    fun parseOutbound(raw: String): JsonObject =
        requireNotNull(JsonUtil.parseString(raw)) { "Invalid custom outbound JSON" }.also(::migrate)

    private fun migrate(outbound: JsonObject) {
        val protocol = outbound["protocol"]?.takeIf { it.isJsonPrimitive }?.asString?.lowercase()
        val key = when (protocol) {
            "vless", "vmess" -> "vnext"
            "http", "socks", "shadowsocks", "trojan" -> "servers"
            else -> return
        }
        val settings = outbound["settings"]?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        if (settings.has(key)) {
            // The old parser preferred flat settings when both formats were present.
            if (!settings.has("address") || settings["address"].isJsonNull) {
                val endpoint = settings.singleObject(key)
                val credentials = when (protocol) {
                    "vless", "vmess" -> endpoint.singleObject("users")
                    "http", "socks" -> endpoint.singleObject("users", optional = true)
                    else -> endpoint
                }
                require(endpoint["address"]?.isJsonNull == false) { "Missing address in legacy $key" }
                settings.add("address", endpoint["address"])
                settings.add("port", endpoint["port"])
                credentials.entrySet().forEach { (name, value) ->
                    if (name != "address" && name != "port" && name != "multiplex") settings.add(name, value)
                }
            }
            settings.remove(key)
        }

        val mux = outbound.remove("mux")?.takeIf { it.isJsonObject }?.asJsonObject ?: return
        if (key != "vnext" || settings.has("multiplex")) return
        if (mux["enabled"]?.takeIf { it.isJsonPrimitive }?.asBoolean != true) return
        val tcp = mux.poolSize("concurrency").let { if (it == 0) 128 else it.coerceAtLeast(0) }
        val udp = mux.poolSize("xudpConcurrency").coerceAtLeast(0)
        if (tcp == 0 && udp == 0) return

        settings.add("multiplex", JsonObject().apply {
            addProperty("maxInnerConns", tcp)
            addProperty("xudpMaxInnerConns", udp)
            mux["xudpProxyUDP443"]?.let { add("xudpProxyUDP443", it) }
        })
    }

    private fun JsonObject.singleObject(key: String, optional: Boolean = false): JsonObject {
        val value = get(key)?.takeUnless { it.isJsonNull }
        require(value == null || value.isJsonArray) { "Expected an array in legacy $key" }
        val entries = value?.asJsonArray
        if (optional && (entries == null || entries.size() == 0)) return JsonObject()
        val entry = entries?.singleOrNull()
        require(entry != null && entry.isJsonObject) { "Expected exactly one object in legacy $key" }
        return entry.asJsonObject
    }

    private fun JsonObject.poolSize(key: String): Int {
        val value = get(key)?.takeUnless { it.isJsonNull } ?: return 0
        require(value.isJsonPrimitive && value.asJsonPrimitive.isNumber) { "Invalid legacy mux $key" }
        // Array imports can reserialize integer values as e.g. 8.0.
        return value.asBigDecimal.shortValueExact().toInt()
    }
}
