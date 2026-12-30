package com.v2ray.ang.core

import com.v2ray.ang.AppConfig
import com.v2ray.ang.dto.entities.RulesetItem
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CoreConfigProcessRuleTest {
    private val direct = RulesetItem(domain = listOf("domain:example.org"), process = listOf("app.one", "app.two"), outboundTag = AppConfig.TAG_DIRECT)

    @Test
    fun `missing process matches cannot turn an app exception into a global direct rule`() {
        assertNull(CoreConfigManager.buildUserRule(direct) { emptyList() })
        val global = direct.copy(process = null)
        assertEquals(global.domain, CoreConfigManager.buildUserRule(global) { error("No packages") }?.domain)
    }

    @Test
    fun `partially resolved rules retain both the UID and domain constraints`() {
        val rule = requireNotNull(CoreConfigManager.buildUserRule(direct) { listOf("12345") })
        assertEquals(listOf("12345"), rule.process)
        assertEquals(direct.domain, rule.domain)
        assertEquals(direct.outboundTag, rule.outboundTag)
    }
}
