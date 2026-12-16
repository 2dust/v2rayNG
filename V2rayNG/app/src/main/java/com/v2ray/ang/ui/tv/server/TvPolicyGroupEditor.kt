package com.v2ray.ang.ui.tv.server

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.dto.entities.ProfileItem
import com.v2ray.ang.enums.BalancerStrategyType
import com.v2ray.ang.ui.tv.compose.TvFormTextField
import com.v2ray.ang.ui.tv.compose.TvIconButton
import com.v2ray.ang.ui.tv.compose.TvSearchableOptionsDialog
import com.v2ray.ang.ui.tv.compose.dpadFocusOutline
import com.v2ray.ang.ui.tv.compose.rememberTvTextFieldState
import com.v2ray.ang.ui.tv.settings.TvSettingsListDialog
import com.v2ray.ang.vm.ServerViewModel

private const val STRATEGY = "strategy"
private const val SUBSCRIPTION = "subscription"
private const val FILTER = "filter"
private const val TEST = "test"
private const val FALLBACK = "fallback"
private const val CLEAR = "clear"

@Composable
internal fun TvPolicyGroupEditor(
    group: ServerViewModel.GroupSource, initialSubscription: String?, busy: Boolean, onBack: () -> Unit,
    onSave: (ProfileItem) -> Unit, onDelete: (() -> Unit)?
) {
    val profile = group.profile
    val strategies = stringArrayResource(R.array.policy_group_type)
    val all = stringResource(R.string.filter_config_all)
    val filter = rememberTextFieldState(profile.policyGroupFilter.orEmpty())
    var strategy by rememberSaveable { mutableStateOf(profile.policyGroupType?.toIntOrNull()?.takeIf { it in strategies.indices } ?: 0) }
    var subscription by rememberSaveable { mutableStateOf(initialSubscription?.takeIf { it in group.subscriptions }.orEmpty()) }
    var test by rememberSaveable {
        mutableStateOf(profile.policyGroupTestOutbounds != false || !BalancerStrategyType.from(profile.policyGroupType).supportsObservatory)
    }
    var fallback by rememberSaveable { mutableStateOf(profile.policyGroupFallbackTag.orEmpty()) }
    val subscriptionName = group.subscriptions[subscription] ?: all
    val supportsTest = BalancerStrategyType.from(strategy.toString()).supportsObservatory
    val rows = buildList {
        add(STRATEGY)
        add(SUBSCRIPTION)
        add(FILTER)
        if (supportsTest) {
            add(TEST)
            if (test) add(FALLBACK)
        }
    }

    fun save(name: String) {
        val regex = filter.text.toString().trim()
        onSave(profile.copy(remarks = name, policyGroupFilter = regex, policyGroupType = strategy.toString(),
            policyGroupSubscriptionId = subscription, policyGroupTestOutbounds = test,
            policyGroupFallbackTag = fallback.trim().ifEmpty { null },
            description = "${strategies[strategy]} - $subscriptionName - $regex"))
    }

    TvGroupLayout(profile, rows, listOf(CLEAR), busy, onBack, ::save, onDelete) { focus ->
        val strategyLabel = stringResource(R.string.title_policy_group_type)
        val subscriptionLabel = stringResource(R.string.title_policy_group_subscription_id)
        val fallbackLabel = stringResource(R.string.title_policy_group_fallback)
        @Composable
        fun choice(id: String, label: String, value: String, modifier: Modifier = Modifier) {
            OutlinedButton(
                onClick = { focus.open(id) }, enabled = !busy, shape = RoundedCornerShape(12.dp),
                modifier = modifier.fillMaxWidth().then(focus.track(id)).then(focus.row(id, if (id == FALLBACK) CLEAR else null))
                    .dpadFocusOutline(focus[id])
            ) {
                Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelMedium)
                    Text(value, style = MaterialTheme.typography.bodyLarge)
                }
                Icon(painterResource(R.drawable.ic_expand_more_24dp), contentDescription = null)
            }
        }
        choice(STRATEGY, strategyLabel, strategies[strategy])
        choice(SUBSCRIPTION, subscriptionLabel, subscriptionName)
        TvFormTextField(stringResource(R.string.title_policy_group_subscription_filter), filter,
            rememberTvTextFieldState(focus[FILTER], restoreEditing = true), focus.track(FILTER), focus.row(FILTER),
            enabled = !busy, singleLine = true)
        if (supportsTest) {
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(focus.track(TEST)).then(focus.row(TEST))
                .dpadFocusOutline(focus[TEST]).toggleable(test, enabled = !busy, role = Role.Switch, onValueChange = { test = it })
                .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.title_policy_group_test_outbounds), Modifier.weight(1f))
                Switch(test, onCheckedChange = null, modifier = Modifier.scale(0.65f).clearAndSetSemantics {})
            }
            if (test) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    choice(FALLBACK, fallbackLabel, fallback.ifBlank { stringResource(R.string.server_proxy_chain_member_unselected) }, Modifier.weight(1f))
                    val clear = stringResource(R.string.action_clear)
                    TvIconButton(painterResource(R.drawable.ic_delete_24dp), clear, { fallback = "" },
                        focus.track(CLEAR).focusProperties { start = focus[FALLBACK]; up = focus[TEST] },
                        focus[CLEAR], enabled = !busy, contentDescription = "$clear, $fallbackLabel")
                }
            }
        }

        when (focus.dialog) {
            STRATEGY -> TvSettingsListDialog(strategyLabel, strategies.mapIndexed { i, name -> name to i.toString() },
                strategy.toString(), onDismiss = { focus.dismiss(STRATEGY) }) {
                strategy = it.toInt()
                focus.dismiss(STRATEGY)
            }
            SUBSCRIPTION -> TvSettingsListDialog(subscriptionLabel, listOf(all to "") + group.subscriptions.map { it.value to it.key },
                subscription, onDismiss = { focus.dismiss(SUBSCRIPTION) }) {
                subscription = it
                focus.dismiss(SUBSCRIPTION)
            }
            FALLBACK -> {
                val options = remember(group) {
                    (AppConfig.BUILTIN_OUTBOUND_TAGS + group.selectableRemarks).filter { it != AppConfig.TAG_PROXY }.distinct()
                }
                TvSearchableOptionsDialog(fallbackLabel, options, fallback, onChoose = {
                    fallback = it
                    focus.dismiss(FALLBACK)
                }, onDismiss = { focus.dismiss(FALLBACK) })
            }
        }
    }
}
