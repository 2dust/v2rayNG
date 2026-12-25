package com.v2ray.ang.fmt

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.V2rayConfig
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.EConfigType
import com.v2ray.ang.util.JsonUtil

object CustomOutboundFmt : FmtBase() {
    fun parse(str: String): Pair<ProfileItem, String> {
        val config = ProfileItem.create(EConfigType.CUSTOM_OUTBOUND)

        val outbound = JsonUtil.fromJson(str, V2rayConfig.OutboundBean::class.java)

        config.remarks = outbound?.tag ?: System.currentTimeMillis().toString()
        config.server = outbound?.getServerAddress()
        config.serverPort = outbound?.getServerPort()?.toString()

        outbound?.tag = AppConfig.TAG_PROXY
        val rawOutbound = outbound?.let { JsonUtil.toJsonPretty(it) } ?: ""
        return Pair(config, rawOutbound)
    }

    fun parseArray(str: String): List<Pair<ProfileItem, String>> {
        val outbounds =
            JsonUtil.fromJson(str, Array<V2rayConfig.OutboundBean>::class.java)?.toList()
                ?: throw IllegalArgumentException("Invalid custom outbound chain JSON")
        if (outbounds.isEmpty()) {
            throw IllegalArgumentException("Custom outbound chain JSON array is empty")
        }

        val ordered = orderChainOutbounds(outbounds)
        return ordered.map { toOutboundProfile(it) }
    }

    private fun toOutboundProfile(outbound: V2rayConfig.OutboundBean): Pair<ProfileItem, String> {
        val config = ProfileItem.create(EConfigType.CUSTOM_OUTBOUND)
        config.remarks = outbound.tag
        config.server = outbound.getServerAddress()
        config.serverPort = outbound.getServerPort()?.toString()

        outbound.tag = AppConfig.TAG_PROXY
        outbound.streamSettings?.sockopt?.dialerProxy = null
        val rawOutbound = JsonUtil.toJsonPretty(outbound) ?: ""
        return Pair(config, rawOutbound)
    }

    /**
     * Orders imported custom outbounds into proxy-chain connection order.
     *
     * Every outbound must have a unique non-blank tag.
     * If no outbound defines `streamSettings.sockopt.dialerProxy`, the original array order is kept.
     * If any dialerProxy is present, the whole set must form one valid chain:
     * each dialerProxy references another tag in the array, references are unique and acyclic,
     * and there is exactly one entry and one exit.
     *
     * For `X.dialerProxy = Y`, `X` is placed before `Y` because traffic flows data -> X -> Y -> internet.
     *
     * @throws IllegalArgumentException when chain metadata is invalid.
     */
    private fun orderChainOutbounds(outbounds: List<V2rayConfig.OutboundBean>): List<V2rayConfig.OutboundBean> {
        val tags = outbounds.map { (it.tag ?: "") }
        if (tags.any { it.isBlank() } || tags.toSet().size != tags.size) {
            throw IllegalArgumentException("Custom outbound chain entries must have unique non-blank tags")
        }

        val dialerProxyByIndex = outbounds.map { it.streamSettings?.sockopt?.dialerProxy }
        if (dialerProxyByIndex.all { it.isNullOrBlank() }) {
            return outbounds
        }

        val tagToIndex = tags.withIndex().associate { it.value to it.index }
        val predecessor = arrayOfNulls<Int>(outbounds.size)
        dialerProxyByIndex.forEachIndexed { index, dialerTag ->
            if (!dialerTag.isNullOrBlank()) {
                tagToIndex[dialerTag]?.let { target -> predecessor[target] = index }
            }
        }

        val exitIndex = outbounds.indices.singleOrNull { dialerProxyByIndex[it].isNullOrBlank() }
            ?: throw IllegalArgumentException("Custom outbound chain must have exactly one exit point")

        val ordered = ArrayList<V2rayConfig.OutboundBean>(outbounds.size)
        var current: Int? = exitIndex
        for (i in outbounds.indices) {
            val node = current ?: break
            if (ordered.size >= outbounds.size) {
                throw IllegalArgumentException("Custom outbound chain dialerProxy contains a cycle")
            }
            ordered.add(outbounds[node])
            current = predecessor[node]
        }
        if (ordered.size != outbounds.size) {
            throw IllegalArgumentException("Custom outbound chain dialerProxy set is invalid")
        }

        ordered.reverse()
        return ordered
    }
}
