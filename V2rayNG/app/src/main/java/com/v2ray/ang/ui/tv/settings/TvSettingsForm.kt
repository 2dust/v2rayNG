package com.v2ray.ang.ui.tv.settings

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import com.v2ray.ang.AppConfig
import com.v2ray.ang.AppConfig.VPN
import com.v2ray.ang.R
import com.v2ray.ang.handler.AppLocaleManager
import com.v2ray.ang.handler.MmkvManager
import com.v2ray.ang.handler.MmkvManager.rememberMmkvBool
import com.v2ray.ang.handler.MmkvManager.rememberMmkvString
import com.v2ray.ang.handler.SettingsChangeManager
import com.v2ray.ang.root.RootManager
import com.v2ray.ang.ui.mobile.compose.ThemeManager
import com.v2ray.ang.vm.SettingsViewModel

@Composable
internal fun TvSettingsRows.TvSettingsForm(
    viewModel: SettingsViewModel,
    systemVpnSettingsAvailable: Boolean,
    onModeHelpClicked: () -> Unit,
    onSystemVpnSettingsClicked: () -> Unit
) {
    var uiSettingsExpanded by rememberSaveable { mutableStateOf(true) }
    var vpnSettingsExpanded by rememberSaveable { mutableStateOf(true) }
    var coreSettingsExpanded by rememberSaveable { mutableStateOf(true) }
    var muxSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var fragmentSettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var observatorySettingsExpanded by rememberSaveable { mutableStateOf(false) }
    var advancedSettingsExpanded by rememberSaveable { mutableStateOf(true) }
    var modeSettingsExpanded by rememberSaveable { mutableStateOf(true) }

    var localDns by rememberMmkvBool(AppConfig.PREF_LOCAL_DNS_ENABLED, false)
    var fakeDns by rememberMmkvBool(AppConfig.PREF_FAKE_DNS_ENABLED, false)
    var appendHttpProxy by rememberMmkvBool(AppConfig.PREF_APPEND_HTTP_PROXY, false)
    var vpnDns by rememberMmkvString(AppConfig.PREF_VPN_DNS, "")
    var vpnBypassLan by rememberMmkvString(AppConfig.PREF_VPN_BYPASS_LAN, AppConfig.DEFAULT_VPN_BYPASS_LAN)
    var vpnInterfaceAddress by rememberMmkvString(AppConfig.PREF_VPN_INTERFACE_ADDRESS_CONFIG_INDEX, "0")
    var vpnMtu by rememberMmkvString(AppConfig.PREF_VPN_MTU, "")

    var mux by rememberMmkvBool(AppConfig.PREF_MUX_ENABLED, false)
    var muxConcurrency by rememberMmkvString(AppConfig.PREF_MUX_CONCURRENCY, "8")
    var muxXudpConcurrency by rememberMmkvString(AppConfig.PREF_MUX_XUDP_CONCURRENCY, AppConfig.DEFAULT_MUX_XUDP_CONCURRENCY)
    var muxXudpQuic by rememberMmkvString(AppConfig.PREF_MUX_XUDP_QUIC, "reject")

    var fragment by rememberMmkvBool(AppConfig.PREF_FRAGMENT_ENABLED, false)
    var fragmentPackets by rememberMmkvString(AppConfig.PREF_FRAGMENT_PACKETS, "tlshello")
    var fragmentLength by rememberMmkvString(AppConfig.PREF_FRAGMENT_LENGTH, "50-100")
    var fragmentInterval by rememberMmkvString(AppConfig.PREF_FRAGMENT_INTERVAL, "10-20")
    var fragmentMaxSplit by rememberMmkvString(AppConfig.PREF_FRAGMENT_MAXSPLIT, "10")
    var hysteriaPortHoppingInterval by rememberMmkvString(AppConfig.PREF_HYSTERIA_PORT_HOPPING_INTERVAL, "30")
    var observatoryLeastPingInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_PING_INTERVAL, AppConfig.OBSERVATORY_LEAST_PING_INTERVAL)
    var observatoryLeastLoadInterval by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_INTERVAL, AppConfig.OBSERVATORY_LEAST_LOAD_INTERVAL)
    var observatoryLeastLoadMethod by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_METHOD, AppConfig.OBSERVATORY_LEAST_LOAD_METHOD)
    var observatoryLeastLoadSampling by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_SAMPLING, AppConfig.OBSERVATORY_LEAST_LOAD_SAMPLING)
    var observatoryLeastLoadTimeout by rememberMmkvString(AppConfig.PREF_OBSERVATORY_LEAST_LOAD_TIMEOUT, AppConfig.OBSERVATORY_LEAST_LOAD_TIMEOUT)

    var mode by rememberMmkvString(AppConfig.PREF_MODE, VPN)
    var enableRootMode by rememberMmkvBool(AppConfig.PREF_ROOT_MODE_ENABLE, false)
    var lanSharing by rememberMmkvBool(AppConfig.PREF_ROOT_LAN_SHARING, false)

    var hevTunLogLevel by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_LOGLEVEL, AppConfig.DEFAULT_HEV_TUNNEL_LOGLEVEL)
    var hevTunRwTimeout by rememberMmkvString(AppConfig.PREF_HEV_TUNNEL_RW_TIMEOUT, "")
    var useHevTun by rememberMmkvBool(AppConfig.PREF_USE_HEV_TUNNEL, true)

    var enableLocalProxy by rememberMmkvBool(AppConfig.PREF_ENABLE_LOCAL_PROXY, true)
    var socksPort by rememberMmkvString(AppConfig.PREF_SOCKS_PORT, "")
    var dynamicSocksPort by rememberMmkvBool(AppConfig.PREF_DYNAMIC_SOCKS_PORT, false)
    var socksUsername by rememberMmkvString(AppConfig.PREF_SOCKS_USERNAME, "")
    var socksPassword by rememberMmkvString(AppConfig.PREF_SOCKS_PASSWORD, "")
    var socksEnableUdp by rememberMmkvBool(AppConfig.PREF_SOCKS_ENABLE_UDP, AppConfig.DEFAULT_SOCKS_ENABLE_UDP)
    var proxySharing by rememberMmkvBool(AppConfig.PREF_PROXY_SHARING, false)

    var speedEnabled by rememberMmkvBool(AppConfig.PREF_SPEED_ENABLED, false)
    var confirmRemove by rememberMmkvBool(AppConfig.PREF_CONFIRM_REMOVE, false)
    var doubleColumnDisplay by rememberMmkvBool(AppConfig.PREF_DOUBLE_COLUMN_DISPLAY, false)
    var groupAllDisplay by rememberMmkvBool(AppConfig.PREF_GROUP_ALL_DISPLAY, false)
    var language by remember {
        mutableStateOf(
            MmkvManager.decodeSettingsString(AppConfig.PREF_LANGUAGE, "auto") ?: "auto"
        )
    }
    var uiModeNight by rememberMmkvString(AppConfig.PREF_UI_MODE_NIGHT, "0")
    var dynamicColor by rememberMmkvBool(AppConfig.PREF_DYNAMIC_COLOR, true)

    var ipv6Enabled by rememberMmkvBool(AppConfig.PREF_IPV6_ENABLED, false)
    var preferIpv6 by rememberMmkvBool(AppConfig.PREF_PREFER_IPV6, false)
    var sniffingEnabled by rememberMmkvBool(AppConfig.PREF_SNIFFING_ENABLED, true)
    var routeOnlyEnabled by rememberMmkvBool(AppConfig.PREF_ROUTE_ONLY_ENABLED, false)
    var remoteDns by rememberMmkvString(AppConfig.PREF_REMOTE_DNS, "")
    var domesticDns by rememberMmkvString(AppConfig.PREF_DOMESTIC_DNS, "")
    var dnsParallelQuery by rememberMmkvBool(AppConfig.PREF_DNS_PARALLEL_QUERY, false)
    var dnsServeStale by rememberMmkvBool(AppConfig.PREF_DNS_SERVE_STALE, false)
    var validateRegion by rememberMmkvBool(AppConfig.PREF_DNS_VALIDATE_REGION, true)
    var dnsHosts by rememberMmkvString(AppConfig.PREF_DNS_HOSTS, "")
    var coreLogLevel by rememberMmkvString(AppConfig.PREF_LOGLEVEL, "warning")
    var outboundResolveMethod by rememberMmkvString(AppConfig.PREF_OUTBOUND_DOMAIN_RESOLVE_METHOD, AppConfig.DEFAULT_OUTBOUND_DOMAIN_RESOLVE_METHOD)

    var isBooted by rememberMmkvBool(AppConfig.PREF_IS_BOOTED, false)
    var delayTestUrl by rememberMmkvString(AppConfig.PREF_DELAY_TEST_URL, "")
    var realPingConcurrency by rememberMmkvString(AppConfig.PREF_REAL_PING_CONCURRENCY, "16")
    var ipApiUrl by rememberMmkvString(AppConfig.PREF_IP_API_URL, "")

    val isVpn = mode == VPN
    val hevTunEnabled = isVpn && useHevTun
    val localProxyForced = hevTunEnabled
    val effectiveLocalProxy = enableLocalProxy || localProxyForced
    val muxXudpConcurrencyInt = muxXudpConcurrency.toIntOrNull() ?: AppConfig.DEFAULT_MUX_XUDP_CONCURRENCY.toInt()

    val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    LaunchedEffect(dynamicColorSupported) {
        if (!dynamicColorSupported && dynamicColor) {
            dynamicColor = false
            ThemeManager.setDynamicColorEnabled(false)
        }
    }

    val languageEntries = stringArrayResource(R.array.language_select).toList()
    val languageValues = stringArrayResource(R.array.language_select_value).toList()
    val uiModeNightEntries = stringArrayResource(R.array.ui_mode_night).toList()
    val uiModeNightValues = stringArrayResource(R.array.ui_mode_night_value).toList()
    val bypassLanEntries = stringArrayResource(R.array.vpn_bypass_lan).toList()
    val bypassLanValues = stringArrayResource(R.array.vpn_bypass_lan_value).toList()
    val interfaceAddrEntries = stringArrayResource(R.array.vpn_interface_address).toList()
    val interfaceAddrValues = stringArrayResource(R.array.vpn_interface_address_value).toList()
    val hevLogEntries = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val hevLogValues = stringArrayResource(R.array.hev_tunnel_loglevel).toList()
    val coreLogLevelEntries = stringArrayResource(R.array.core_loglevel).toList()
    val coreLogLevelValues = stringArrayResource(R.array.core_loglevel).toList()
    val outboundResolveEntries = stringArrayResource(R.array.outbound_domain_resolve_method).toList()
    val outboundResolveValues = stringArrayResource(R.array.outbound_domain_resolve_method_value).toList()
    val xudpQuicEntries = stringArrayResource(R.array.mux_xudp_quic_entries).toList()
    val xudpQuicValues = stringArrayResource(R.array.mux_xudp_quic_value).toList()
    val fragmentPacketsEntries = stringArrayResource(R.array.fragment_packets).toList()
    val fragmentPacketsValues = stringArrayResource(R.array.fragment_packets).toList()
    val observatoryLeastLoadMethodEntries = stringArrayResource(R.array.observatory_least_load_method).toList()
    val observatoryLeastLoadMethodValues = stringArrayResource(R.array.observatory_least_load_method).toList()
    val modeEntries = stringArrayResource(R.array.mode_entries).toList()
    val modeValues = stringArrayResource(R.array.mode_value).toList()

    GroupHeader(
        title = stringResource(R.string.title_ui_settings),
        expanded = uiSettingsExpanded,
        onExpandedChange = { uiSettingsExpanded = it }
    )
    if (uiSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_speed_enabled),
            summary = stringResource(R.string.summary_pref_speed_enabled),
            checked = speedEnabled,
            onCheckedChange = { speedEnabled = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_confirm_remove),
            summary = stringResource(R.string.summary_pref_confirm_remove),
            checked = confirmRemove,
            onCheckedChange = { confirmRemove = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_double_column_display),
            summary = stringResource(R.string.summary_pref_double_column_display),
            checked = doubleColumnDisplay,
            onCheckedChange = {
                doubleColumnDisplay = it
                SettingsChangeManager.makeSetupGroupTab()
            }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_group_all_display),
            summary = stringResource(R.string.summary_pref_group_all_display),
            checked = groupAllDisplay,
            onCheckedChange = {
                groupAllDisplay = it
                SettingsChangeManager.makeSetupGroupTab()
            }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_dynamic_color),
            summary = stringResource(R.string.summary_pref_dynamic_color),
            checked = dynamicColor,
            enabled = dynamicColorSupported,
            onCheckedChange = {
                dynamicColor = it
                ThemeManager.setDynamicColorEnabled(it)
            }
        )
        ListRow(
            titleRes = R.string.title_language,
            entries = languageEntries,
            values = languageValues,
            selectedValue = language,
            onSelected = {
                language = it
                AppLocaleManager.setApplicationLanguage(it)
            }
        )
        ListRow(
            titleRes = R.string.title_pref_ui_mode_night,
            entries = uiModeNightEntries,
            values = uiModeNightValues,
            selectedValue = uiModeNight,
            onSelected = {
                uiModeNight = it
                ThemeManager.setThemeMode(it)
            }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_vpn_settings),
        expanded = vpnSettingsExpanded,
        onExpandedChange = { vpnSettingsExpanded = it }
    )
    if (vpnSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_ipv6_enabled),
            summary = stringResource(R.string.summary_pref_ipv6_enabled),
            checked = ipv6Enabled,
            onCheckedChange = { ipv6Enabled = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_prefer_ipv6),
            summary = stringResource(R.string.summary_pref_prefer_ipv6),
            checked = preferIpv6,
            onCheckedChange = { preferIpv6 = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_local_dns_enabled),
            summary = stringResource(R.string.summary_pref_local_dns_enabled),
            checked = localDns,
            enabled = isVpn,
            onCheckedChange = { localDns = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_fake_dns_enabled),
            summary = stringResource(R.string.summary_pref_fake_dns_enabled),
            checked = fakeDns,
            enabled = isVpn && localDns,
            onCheckedChange = { fakeDns = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_vpn_dns),
            value = vpnDns,
            enabled = isVpn && !localDns,
            onValueChanged = { vpnDns = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_append_http_proxy),
            summary = stringResource(R.string.summary_pref_append_http_proxy),
            checked = appendHttpProxy,
            enabled = effectiveLocalProxy,
            onCheckedChange = { appendHttpProxy = it }
        )
        ListRow(
            titleRes = R.string.title_pref_vpn_bypass_lan,
            entries = bypassLanEntries,
            values = bypassLanValues,
            selectedValue = vpnBypassLan,
            enabled = isVpn,
            onSelected = { vpnBypassLan = it }
        )
        ListRow(
            titleRes = R.string.title_pref_vpn_interface_address,
            entries = interfaceAddrEntries,
            values = interfaceAddrValues,
            selectedValue = vpnInterfaceAddress,
            enabled = isVpn,
            onSelected = { vpnInterfaceAddress = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_vpn_mtu),
            value = vpnMtu,
            enabled = isVpn,
            keyboardNumber = true,
            onValueChanged = { vpnMtu = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_use_hev_tunnel),
            summary = stringResource(R.string.summary_pref_use_hev_tunnel),
            checked = useHevTun,
            enabled = isVpn,
            onCheckedChange = {
                useHevTun = it
                if (it && !enableLocalProxy) {
                    enableLocalProxy = true
                }
            }
        )
        ListRow(
            titleRes = R.string.title_pref_hev_tunnel_loglevel,
            entries = hevLogEntries,
            values = hevLogValues,
            selectedValue = hevTunLogLevel,
            enabled = hevTunEnabled,
            onSelected = { hevTunLogLevel = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_hev_tunnel_rw_timeout),
            value = hevTunRwTimeout,
            enabled = hevTunEnabled,
            keyboardNumber = true,
            onValueChanged = { hevTunRwTimeout = it }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_core_settings),
        expanded = coreSettingsExpanded,
        onExpandedChange = { coreSettingsExpanded = it }
    )
    if (coreSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_sniffing_enabled),
            summary = stringResource(R.string.summary_pref_sniffing_enabled),
            checked = sniffingEnabled,
            onCheckedChange = { sniffingEnabled = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_route_only_enabled),
            summary = stringResource(R.string.summary_pref_route_only_enabled),
            checked = routeOnlyEnabled,
            onCheckedChange = { routeOnlyEnabled = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_enable_local_proxy),
            summary = stringResource(R.string.summary_pref_enable_local_proxy),
            checked = enableLocalProxy,
            enabled = !localProxyForced,
            onCheckedChange = {
                if (!localProxyForced) {
                    enableLocalProxy = it
                    if (!it && appendHttpProxy) {
                        appendHttpProxy = false
                    }
                }
            }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_proxy_sharing_enabled),
            summary = stringResource(R.string.summary_pref_proxy_sharing_enabled),
            checked = proxySharing,
            enabled = effectiveLocalProxy,
            onCheckedChange = { proxySharing = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_dynamic_socks_port),
            summary = stringResource(R.string.summary_pref_dynamic_socks_port),
            checked = dynamicSocksPort,
            enabled = effectiveLocalProxy,
            onCheckedChange = { dynamicSocksPort = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_socks_port),
            value = socksPort,
            enabled = effectiveLocalProxy && !dynamicSocksPort,
            keyboardNumber = true,
            onValueChanged = { socksPort = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_socks_username),
            value = socksUsername,
            enabled = effectiveLocalProxy,
            onValueChanged = { socksUsername = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_socks_password),
            value = socksPassword,
            enabled = effectiveLocalProxy,
            isPassword = true,
            onValueChanged = { socksPassword = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_socks_enable_udp),
            summary = stringResource(R.string.summary_pref_socks_enable_udp),
            checked = socksEnableUdp,
            enabled = effectiveLocalProxy,
            onCheckedChange = { socksEnableUdp = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_remote_dns),
            value = remoteDns,
            onValueChanged = { remoteDns = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_domestic_dns),
            value = domesticDns,
            onValueChanged = { domesticDns = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_dns_parallel_query),
            summary = stringResource(R.string.summary_dns_parallel_query),
            checked = dnsParallelQuery,
            onCheckedChange = { dnsParallelQuery = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_dns_serve_stale),
            summary = stringResource(R.string.summary_dns_serve_stale),
            checked = dnsServeStale,
            onCheckedChange = { dnsServeStale = it }
        )
        SwitchRow(
            title = stringResource(R.string.title_pref_dns_validate_region),
            summary = stringResource(R.string.summary_pref_dns_validate_region),
            checked = validateRegion,
            onCheckedChange = { validateRegion = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_dns_hosts),
            value = dnsHosts,
            onValueChanged = { dnsHosts = it }
        )
        ListRow(
            titleRes = R.string.title_core_loglevel,
            entries = coreLogLevelEntries,
            values = coreLogLevelValues,
            selectedValue = coreLogLevel,
            onSelected = { coreLogLevel = it }
        )
        ListRow(
            titleRes = R.string.title_outbound_domain_resolve_method,
            entries = outboundResolveEntries,
            values = outboundResolveValues,
            selectedValue = outboundResolveMethod,
            onSelected = { outboundResolveMethod = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_hysteria_port_hopping_interval),
            value = hysteriaPortHoppingInterval,
            onValueChanged = { hysteriaPortHoppingInterval = it }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_mux_settings),
        expanded = muxSettingsExpanded,
        onExpandedChange = { muxSettingsExpanded = it }
    )
    if (muxSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_mux_enabled),
            summary = stringResource(R.string.summary_pref_mux_enabled),
            checked = mux,
            onCheckedChange = { mux = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_mux_concurrency),
            value = muxConcurrency,
            enabled = mux,
            keyboardNumber = true,
            onValueChanged = { muxConcurrency = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_mux_xudp_concurrency),
            value = muxXudpConcurrency,
            enabled = mux,
            keyboardNumber = true,
            onValueChanged = { muxXudpConcurrency = it }
        )
        ListRow(
            titleRes = R.string.title_pref_mux_xudp_quic,
            entries = xudpQuicEntries,
            values = xudpQuicValues,
            selectedValue = muxXudpQuic,
            enabled = mux && muxXudpConcurrencyInt >= 0,
            onSelected = { muxXudpQuic = it }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_fragment_settings),
        expanded = fragmentSettingsExpanded,
        onExpandedChange = { fragmentSettingsExpanded = it }
    )
    if (fragmentSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_fragment_enabled),
            checked = fragment,
            onCheckedChange = { fragment = it }
        )
        ListRow(
            titleRes = R.string.title_pref_fragment_packets,
            entries = fragmentPacketsEntries,
            values = fragmentPacketsValues,
            selectedValue = fragmentPackets,
            enabled = fragment,
            onSelected = { fragmentPackets = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_fragment_length),
            value = fragmentLength,
            enabled = fragment,
            onValueChanged = { fragmentLength = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_fragment_interval),
            value = fragmentInterval,
            enabled = fragment,
            onValueChanged = { fragmentInterval = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_fragment_maxsplit),
            value = fragmentMaxSplit,
            enabled = fragment,
            keyboardNumber = true,
            onValueChanged = { fragmentMaxSplit = it }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_observatory_settings),
        expanded = observatorySettingsExpanded,
        onExpandedChange = { observatorySettingsExpanded = it }
    )
    if (observatorySettingsExpanded) {
        EditRow(
            title = stringResource(R.string.title_pref_observatory_least_ping_interval),
            value = observatoryLeastPingInterval,
            onValueChanged = {
                viewModel.validateObservatoryDuration(it)?.let { value ->
                    observatoryLeastPingInterval = value
                }
            }
        )
        EditRow(
            title = stringResource(R.string.title_pref_observatory_least_load_interval),
            value = observatoryLeastLoadInterval,
            onValueChanged = {
                viewModel.validateObservatoryDuration(it)?.let { value ->
                    observatoryLeastLoadInterval = value
                }
            }
        )
        ListRow(
            titleRes = R.string.title_pref_observatory_least_load_method,
            entries = observatoryLeastLoadMethodEntries,
            values = observatoryLeastLoadMethodValues,
            selectedValue = observatoryLeastLoadMethod,
            onSelected = { observatoryLeastLoadMethod = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_observatory_least_load_sampling),
            value = observatoryLeastLoadSampling,
            keyboardNumber = true,
            onValueChanged = {
                viewModel.validateObservatorySampling(it)?.let { value ->
                    observatoryLeastLoadSampling = value
                }
            }
        )
        EditRow(
            title = stringResource(R.string.title_pref_observatory_least_load_timeout),
            value = observatoryLeastLoadTimeout,
            onValueChanged = {
                viewModel.validateObservatoryDuration(it)?.let { value ->
                    observatoryLeastLoadTimeout = value
                }
            }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_advanced),
        expanded = advancedSettingsExpanded,
        onExpandedChange = { advancedSettingsExpanded = it }
    )
    if (advancedSettingsExpanded) {
        SwitchRow(
            title = stringResource(R.string.title_pref_is_booted),
            summary = stringResource(R.string.summary_pref_is_booted),
            checked = isBooted,
            onCheckedChange = { isBooted = it }
        )
        if (systemVpnSettingsAvailable) {
            MenuRow(
                title = stringResource(R.string.title_system_vpn_settings),
                subtitle = stringResource(R.string.summary_system_vpn_settings),
                onClick = onSystemVpnSettingsClicked
            )
        }
        EditRow(
            title = stringResource(R.string.title_pref_delay_test_url),
            value = delayTestUrl,
            onValueChanged = { delayTestUrl = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_real_ping_concurrency),
            value = realPingConcurrency,
            keyboardNumber = true,
            onValueChanged = { realPingConcurrency = it }
        )
        EditRow(
            title = stringResource(R.string.title_pref_ip_api_url),
            value = ipApiUrl,
            onValueChanged = { ipApiUrl = it }
        )
    }

    GroupHeader(
        title = stringResource(R.string.title_mode_settings),
        expanded = modeSettingsExpanded,
        onExpandedChange = { modeSettingsExpanded = it }
    )
    if (modeSettingsExpanded) {
        ListRow(
            titleRes = R.string.title_mode,
            entries = modeEntries,
            values = modeValues,
            selectedValue = mode,
            onSelected = { mode = it }
        )
        MenuRow(
            title = stringResource(R.string.title_mode_help),
            onClick = onModeHelpClicked
        )
        SwitchRow(
            title = stringResource(R.string.title_root_mode_enabled),
            summary = stringResource(R.string.summary_root_mode_enabled),
            checked = enableRootMode,
            onCheckedChange = { newValue ->
                if (newValue && !RootManager.cachedRoot()) {
                    viewModel.checkAndRequestRoot {
                        enableRootMode = true
                    }
                } else {
                    enableRootMode = newValue
                }
            }
        )
        SwitchRow(
            title = stringResource(R.string.title_root_lan_sharing),
            summary = stringResource(R.string.summary_root_lan_sharing),
            checked = lanSharing,
            onCheckedChange = { newValue ->
                if (newValue && !RootManager.cachedRoot()) {
                    viewModel.checkAndRequestRoot {
                        lanSharing = true
                    }
                } else {
                    lanSharing = newValue
                }
            }
        )
    }
}
