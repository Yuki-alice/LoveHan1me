package lovehan1me.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import lovehan1me.ui.component.HapticButton as Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import lovehan1me.ui.component.HapticTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.resources.stringResource
import lovehan1me.ui.theme.HanimeDefaults
import androidx.compose.ui.unit.dp
import lovehan1me.Res
import lovehan1me.auto_built_in_hosts
import lovehan1me.auto_built_in_hosts_summary
import lovehan1me.auto_mirror_guard
import lovehan1me.auto_mirror_guard_always
import lovehan1me.auto_mirror_guard_always_summary
import lovehan1me.auto_mirror_guard_require_clearance
import lovehan1me.auto_mirror_guard_require_clearance_summary
import lovehan1me.cancel
import lovehan1me.confirm
import lovehan1me.current_node_latency
import lovehan1me.custom
import lovehan1me.custom_hosts
import lovehan1me.custom_hosts_empty_summary
import lovehan1me.custom_hosts_format
import lovehan1me.custom_mirror_api_path_follow_home
import lovehan1me.custom_mirror_api_path_follow_home_summary
import lovehan1me.custom_mirror_api_path_mode
import lovehan1me.custom_mirror_api_path_root
import lovehan1me.custom_mirror_api_path_root_summary
import lovehan1me.custom_mirror_site
import lovehan1me.custom_mirror_site_hint
import lovehan1me.direct
import lovehan1me.doh_bootstrap_ips
import lovehan1me.doh_bootstrap_ips_summary
import lovehan1me.doh_custom_url
import lovehan1me.doh_preset
import lovehan1me.doh_settings
import lovehan1me.doh_test_result
import lovehan1me.doh_timeout_seconds
import lovehan1me.doh_timeout_seconds_summary
import lovehan1me.domain_name
import lovehan1me.egress_close
import lovehan1me.egress_copy
import lovehan1me.egress_diagnostics
import lovehan1me.egress_diagnostics_empty
import lovehan1me.egress_force_auto
import lovehan1me.egress_force_direct
import lovehan1me.egress_force_direct_warning
import lovehan1me.egress_force_gate
import lovehan1me.egress_force_mode
import lovehan1me.egress_force_proxy
import lovehan1me.egress_outlet_title
import lovehan1me.enable_custom_mirror_site
import lovehan1me.gate_args_default
import lovehan1me.gate_args_doh
import lovehan1me.gate_args_doh_summary
import lovehan1me.gate_args_echb64
import lovehan1me.gate_args_echb64_summary
import lovehan1me.gate_args_overridden
import lovehan1me.gate_args_title
import lovehan1me.host_or_ipv4
import lovehan1me.http
import lovehan1me.ic_delay
import lovehan1me.ic_dns
import lovehan1me.ic_domain
import lovehan1me.ic_edit_square
import lovehan1me.ic_hosts
import lovehan1me.ic_router
import lovehan1me.ic_vpn
import lovehan1me.network_config_export
import lovehan1me.network_config_export_summary
import lovehan1me.network_hosts_import
import lovehan1me.network_hosts_import_summary
import lovehan1me.network_open_diagnostics
import lovehan1me.network_route_rule_count
import lovehan1me.network_route_rules
import lovehan1me.network_system_dns
import lovehan1me.network_timeout_text
import lovehan1me.port
import lovehan1me.proxy
import lovehan1me.proxy_mode
import lovehan1me.proxy_mode_global
import lovehan1me.proxy_mode_global_summary
import lovehan1me.proxy_mode_hit_hosts
import lovehan1me.proxy_mode_rules
import lovehan1me.proxy_mode_rules_summary
import lovehan1me.proxy_mode_shadowed
import lovehan1me.proxy_rule_custom
import lovehan1me.proxy_rule_custom_count
import lovehan1me.proxy_rule_custom_empty
import lovehan1me.proxy_rule_custom_hint
import lovehan1me.socks
import lovehan1me.system_proxy
import lovehan1me.test_connection
import lovehan1me.test_doh
import lovehan1me.test_doh_summary
import lovehan1me.use_built_in_hosts
import lovehan1me.use_built_in_hosts_summary
import lovehan1me.use_doh
import lovehan1me.use_ech_gate
import lovehan1me.use_ech_gate_summary
import lovehan1me.view_node_latency
import lovehan1me.core.util.isDebugBuild
import lovehan1me.core.util.rememberCopyTextToClipboard
import lovehan1me.data.network.DohConfig
import lovehan1me.data.network.HProxyTypes
import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.core.domain.model.AutoMirrorGuard
import lovehan1me.data.network.egress.DomainClass
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.ProxyRuleScope
import lovehan1me.data.network.egress.ProxyRuleSummary
import lovehan1me.data.network.egress.parseProxyRuleHosts
import lovehan1me.ui.component.ChoiceDialog
import lovehan1me.ui.component.SettingNavigationItem
import lovehan1me.ui.component.SettingSwitchItem
import lovehan1me.ui.component.SettingInfoItem
import lovehan1me.ui.component.lazy.LazyColumn

data class NetworkSettingsUiState(
    val domainName: String,
    val domainDisplay: String,
    val proxySummary: String,
    val useBuiltInHosts: Boolean,
    /** 自动档：站点域名优先走内置 IP，全部不可连时自动回退（默认开，见 AppSettings）。 */
    val autoBuiltInHosts: Boolean,
    /** Whether the JVM transport attempts ECH on supported site hosts. */
    val useEchGate: Boolean,
    /**
     * 「当前出口」行（B1-6）：近窗口内主导出口 + 网关口径成功率。
     * Route 用 `EgressOutlet.formatLine(...)` 拼好；空串 = 不显示该行。
     */
    val egressOutlet: String = "",
    val useCustomMirrorSite: Boolean,
    val customMirrorSite: String,
    val appendCustomMirrorPath: Boolean,
    val useDoH: Boolean,
    val dohSummary: String,
    val delaySummary: String,
)

data class DelayResultUi(
    val ip: String,
    val delay: Int,
)

data class DohTestResultUi(
    val host: String,
    val ips: List<String>,
    val delay: Int,
    val message: String,
)

/** 诊断事件行（Route 预排版，Screen 只展示）。 */
data class EgressEventUi(
    val title: String,
    val detail: String,
)

/** 代理四档（网络优化 1.2 提为 internal：iOS 自绘设置页的代理入口复用同一对话框）。 */
internal enum class ProxyTypeOption(val value: Int) {
    Direct(HProxyTypes.TYPE_DIRECT),
    System(HProxyTypes.TYPE_SYSTEM),
    Http(HProxyTypes.TYPE_HTTP),
    Socks(HProxyTypes.TYPE_SOCKS),
}

@Composable
fun NetworkSettingsScreen(
    state: NetworkSettingsUiState,
    domainOptions: List<Pair<String, String>>,
    currentHost: String,
    delayResults: List<DelayResultUi>,
    isDelayTesting: Boolean,
    proxyType: Int,
    proxyIp: String,
    proxyPort: Int,
    dohEnabled: Boolean,
    dohPreset: String,
    dohCustomUrl: String,
    dohBootstrapIps: String,
    dohTimeoutSeconds: Int,
    dohTestResults: List<DohTestResultUi>,
    isDohTesting: Boolean,
    useCustomMirrorSite: Boolean,
    customMirrorSite: String,
    appendCustomMirrorPath: Boolean,
    customMirrorTestResult: String?,
    isCustomMirrorTesting: Boolean,
    onDomainChange: (String) -> Unit,
    onSaveCustomMirrorSite: (Boolean, String, Boolean) -> Unit,
    onTestCustomMirrorSite: (String, Boolean) -> Unit,
    onUseBuiltInHostsChange: (Boolean) -> Unit,
    onAutoBuiltInHostsChange: (Boolean) -> Unit,
    onUseEchGateChange: (Boolean) -> Unit,
    onSaveCustomHosts: (String) -> Unit,
    onImportHosts: () -> Unit,
    onExportNetworkConfig: () -> Unit,
    onSaveDohSettings: (Boolean, String, String, String, Int) -> Unit,
    onOpenDelayTest: () -> Unit,
    customHostsData: String,
    onOpenDohTest: () -> Unit,
    onDismissDelayTest: () -> Unit,
    onDismissDohTest: () -> Unit,
    onApplyProxy: (Int, String, Int) -> Unit,
    embedded: Boolean = false,
    forceMode: String = ForceMode.Auto.name,
    onForceModeChange: (String) -> Unit = {},
    /** F5/B2-2：代理作用范围（[ProxyMode]）。 */
    proxyMode: ProxyMode = ProxyMode.Global,
    onProxyModeChange: (ProxyMode) -> Unit = {},
    /**
     * F8/B2-2：当前档位的规则摘要（含"被哪项强制选路盖住"）。
     * 判定在 commonMain `proxyRuleSummary`，这里只渲染 —— 三端共用同一份判据。
     */
    proxyRule: ProxyRuleSummary = ProxyRuleSummary(ProxyRuleScope.All),
    /** B2-3：用户追加的代理规则原文（空 = 只用内置规则）。 */
    proxyRuleHosts: String = "",
    onSaveProxyRuleHosts: (String) -> Unit = {},
    egressEvents: List<EgressEventUi> = emptyList(),
    egressExportText: String = "",
    /** B4-4：诊断窗顶部的「结论层」文本（commonMain `EgressDiagnosis.formatReport` 产出）。 */
    egressReport: String = "",
    /** B3-5：自动镜像切换前置策略（[AutoMirrorGuard]）。 */
    autoMirrorGuard: AutoMirrorGuard = AutoMirrorGuard.RequireClearance,
    onAutoMirrorGuardChange: (AutoMirrorGuard) -> Unit = {},
    /** B4-2/F14：每域出口覆盖（[DomainClass] → [ForceMode]）；缺省项跟随全局 [forceMode]。 */
    perDomainForceMode: Map<DomainClass, ForceMode> = emptyMap(),
    /** 传 null = 清除该域覆盖（跟随全局）。 */
    onPerDomainForceModeChange: (DomainClass, ForceMode?) -> Unit = { _, _ -> },
    echGateDohUrl: String = "",
    echGateEchB64: String = "",
    onSaveGateArgs: (String, String) -> Unit = { _, _ -> },
) {
    var showDomainDialog by rememberSaveable { mutableStateOf(false) }
    var showProxyDialog by rememberSaveable { mutableStateOf(false) }
    var showDohDialog by rememberSaveable { mutableStateOf(false) }
    var showCustomHostsDialog by rememberSaveable { mutableStateOf(false) }
    var showCustomMirrorSiteDialog by rememberSaveable { mutableStateOf(false) }
    var showForceModeDialog by rememberSaveable { mutableStateOf(false) }
    var showRulesDialog by rememberSaveable { mutableStateOf(false) }
    var showProxyModeDialog by rememberSaveable { mutableStateOf(false) }
    var showAutoMirrorGuardDialog by rememberSaveable { mutableStateOf(false) }
    // B4-2：当前正在编辑哪一域的出口覆盖（存 DomainClass 名；null = 无）。
    var perDomainDialogTarget by rememberSaveable { mutableStateOf<String?>(null) }
    var showProxyRuleDialog by rememberSaveable { mutableStateOf(false) }
    var showGateArgsDialog by rememberSaveable { mutableStateOf(false) }
    var showEgressDiagnostics by rememberSaveable { mutableStateOf(false) }
    val copyText = rememberCopyTextToClipboard()
    val selectedForceMode = ForceMode.fromName(forceMode)
    val forceModeName = forceModeDisplayName(selectedForceMode)
    val proxyModeName = when (proxyMode) {
        ProxyMode.Global -> stringResource(Res.string.proxy_mode_global)
        ProxyMode.Rules -> stringResource(Res.string.proxy_mode_rules)
    }
    val proxyModeSummary = buildString {
        append(proxyModeName)
        append('\n')
        append(
            when (proxyRule.scope) {
                ProxyRuleScope.All -> stringResource(Res.string.proxy_mode_global_summary)
                ProxyRuleScope.RestrictedOnly -> stringResource(Res.string.proxy_mode_rules_summary)
            }
        )
        // F8 规则可见：Rules 档把命中的域列出来 —— "开了规则却不知道哪条生效"正是本项要消灭的。
        if (proxyRule.scope == ProxyRuleScope.RestrictedOnly && proxyRule.hosts.isNotEmpty()) {
            append('\n')
            val shown = proxyRule.hosts.take(3).joinToString("、") + if (proxyRule.hosts.size > 3) "…" else ""
            append(stringResource(Res.string.proxy_mode_hit_hosts, shown))
        }
        // §6.2：三个出口开关互不感知，优先级定死之前至少要让用户**看见**谁盖住了谁 ——
        // 静默失效会让用户报"我明明开了直连却还在走代理"，而三处代码各自都没写错。
        if (proxyRule.shadowedBy != null) {
            append('\n')
            append(stringResource(Res.string.proxy_mode_shadowed, forceModeName))
        }
    }

    // B3-5：自动镜像切换前置策略。
    val autoMirrorGuardName = when (autoMirrorGuard) {
        AutoMirrorGuard.RequireClearance -> stringResource(Res.string.auto_mirror_guard_require_clearance)
        AutoMirrorGuard.Always -> stringResource(Res.string.auto_mirror_guard_always)
    }
    val autoMirrorGuardSummary = buildString {
        append(autoMirrorGuardName)
        append('\n')
        append(
            when (autoMirrorGuard) {
                AutoMirrorGuard.RequireClearance -> stringResource(Res.string.auto_mirror_guard_require_clearance_summary)
                AutoMirrorGuard.Always -> stringResource(Res.string.auto_mirror_guard_always_summary)
            }
        )
    }

    if (showDomainDialog) {
        NetworkChoiceDialog(
            title = stringResource(Res.string.domain_name),
            selectedValue = state.domainName,
            options = domainOptions,
            onDismiss = { showDomainDialog = false },
            onSelect = {
                showDomainDialog = false
                onDomainChange(it)
            },
        )
    }

    if (showProxyDialog) {
        ProxyDialog(
            initialType = proxyType,
            initialIp = proxyIp,
            initialPort = proxyPort,
            onDismiss = { showProxyDialog = false },
            onConfirm = { type, ip, port ->
                showProxyDialog = false
                onApplyProxy(type, ip, port)
            },
        )
    }

    if (showDohDialog) {
        DohDialog(
            enabled = dohEnabled,
            preset = dohPreset,
            customUrl = dohCustomUrl,
            bootstrapIps = dohBootstrapIps,
            timeoutSeconds = dohTimeoutSeconds,
            onDismiss = { showDohDialog = false },
            onConfirm = { enabled, preset, url, bootstrapIps, timeout ->
                showDohDialog = false
                onSaveDohSettings(enabled, preset, url, bootstrapIps, timeout)
            },
        )
    }

    if (showCustomHostsDialog) {
        CustomHostsDialog(
            currentData = customHostsData,
            onDismiss = { showCustomHostsDialog = false },
            onConfirm = { data ->
                showCustomHostsDialog = false
                onSaveCustomHosts(data)
            },
        )
    }

    if (showCustomMirrorSiteDialog) {
        CustomMirrorSiteDialog(
            enabled = useCustomMirrorSite,
            currentUrl = customMirrorSite,
            appendPath = appendCustomMirrorPath,
            testResult = customMirrorTestResult,
            isTesting = isCustomMirrorTesting,
            onDismiss = { showCustomMirrorSiteDialog = false },
            onConfirm = { enabled, url, appendPath ->
                showCustomMirrorSiteDialog = false
                onSaveCustomMirrorSite(enabled, url, appendPath)
            },
            onTest = onTestCustomMirrorSite,
        )
    }

    if (showForceModeDialog) {
        NetworkForceModeDialog(
            forceMode = selectedForceMode,
            onDismiss = { showForceModeDialog = false; showRulesDialog = true },
            onSelect = { mode ->
                showForceModeDialog = false
                showRulesDialog = true
                onForceModeChange(mode.name)
            },
        )
    }

    if (showProxyModeDialog) {
        NetworkChoiceDialog(
            title = stringResource(Res.string.proxy_mode),
            selectedValue = proxyMode.name,
            options = listOf(
                stringResource(Res.string.proxy_mode_global) to ProxyMode.Global.name,
                stringResource(Res.string.proxy_mode_rules) to ProxyMode.Rules.name,
            ),
            onDismiss = { showProxyModeDialog = false; showRulesDialog = true },
            onSelect = { name ->
                showProxyModeDialog = false
                showRulesDialog = true
                // 取值失败回退默认档而不是抛异常：设置页永远不该因为一个坏值崩掉。
                onProxyModeChange(ProxyMode.entries.firstOrNull { it.name == name } ?: ProxyMode.Global)
            },
        )
    }

    if (showAutoMirrorGuardDialog) {
        NetworkChoiceDialog(
            title = stringResource(Res.string.auto_mirror_guard),
            selectedValue = autoMirrorGuard.name,
            options = listOf(
                stringResource(Res.string.auto_mirror_guard_require_clearance) to AutoMirrorGuard.RequireClearance.name,
                stringResource(Res.string.auto_mirror_guard_always) to AutoMirrorGuard.Always.name,
            ),
            onDismiss = { showAutoMirrorGuardDialog = false; showRulesDialog = true },
            onSelect = { name ->
                showAutoMirrorGuardDialog = false
                showRulesDialog = true
                onAutoMirrorGuardChange(
                    AutoMirrorGuard.entries.firstOrNull { it.name == name } ?: AutoMirrorGuard.RequireClearance
                )
            },
        )
    }

    val perDomainTarget = perDomainDialogTarget?.let { name -> DomainClass.entries.firstOrNull { it.name == name } }
    if (perDomainTarget != null) {
        NetworkDomainRuleDialog(
            domain = perDomainTarget,
            forceMode = selectedForceMode,
            override = perDomainForceMode[perDomainTarget],
            onDismiss = { perDomainDialogTarget = null; showRulesDialog = true },
            onSelect = { mode ->
                perDomainDialogTarget = null
                showRulesDialog = true
                onPerDomainForceModeChange(perDomainTarget, mode)
            },
        )
    }

    if (showProxyRuleDialog) {
        ProxyRuleDialog(
            currentText = proxyRuleHosts,
            onDismiss = { showProxyRuleDialog = false; showRulesDialog = true },
            onConfirm = {
                showProxyRuleDialog = false
                showRulesDialog = true
                onSaveProxyRuleHosts(it)
            },
        )
    }

    val gateArgsSummary = stringResource(
        if (echGateDohUrl.isBlank() && echGateEchB64.isBlank()) Res.string.gate_args_default
        else Res.string.gate_args_overridden,
    )
    if (showGateArgsDialog) {
        GateArgsDialog(
            dohUrl = echGateDohUrl,
            echB64 = echGateEchB64,
            onDismiss = { showGateArgsDialog = false },
            onConfirm = { doh, b64 ->
                showGateArgsDialog = false
                onSaveGateArgs(doh, b64)
            },
        )
    }

    if (showEgressDiagnostics) {
        EgressDiagnosticsDialog(
            events = egressEvents,
            report = egressReport,
            onCopy = { copyText(egressExportText) },
            onDismiss = { showEgressDiagnostics = false },
            actions = {
                if (state.egressOutlet.isNotBlank()) {
                    SettingInfoItem(
                        title = stringResource(Res.string.egress_outlet_title),
                        summary = state.egressOutlet,
                    )
                }
                SettingNavigationItem(
                    title = stringResource(Res.string.network_hosts_import),
                    summary = stringResource(Res.string.network_hosts_import_summary),
                    onClick = { showEgressDiagnostics = false; onImportHosts() },
                )
                SettingNavigationItem(
                    title = stringResource(Res.string.network_config_export),
                    summary = stringResource(Res.string.network_config_export_summary),
                    onClick = { showEgressDiagnostics = false; onExportNetworkConfig() },
                )
            },
        )
    }

    if (isDelayTesting) {
        DelayTestDialog(
            currentHost = currentHost,
            results = delayResults,
            onDismiss = onDismissDelayTest,
        )
    }

    if (isDohTesting) {
        DohTestDialog(
            currentHost = currentHost,
            results = dohTestResults,
            onDismiss = onDismissDohTest,
        )
    }

    if (showRulesDialog) {
        NetworkSettingsMenuDialog(stringResource(Res.string.network_route_rules), { showRulesDialog = false }) {
            SettingNavigationItem(
                title = stringResource(Res.string.egress_force_mode),
                summary = if (selectedForceMode == ForceMode.ForceDirect) {
                    "$forceModeName\n${stringResource(Res.string.egress_force_direct_warning)}"
                } else {
                    forceModeName
                },
                onClick = { showRulesDialog = false; showForceModeDialog = true },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.proxy_mode),
                summary = proxyModeSummary,
                onClick = { showRulesDialog = false; showProxyModeDialog = true },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.proxy_rule_custom),
                summary = if (proxyRuleHosts.isBlank()) {
                    stringResource(Res.string.proxy_rule_custom_empty)
                } else {
                    stringResource(Res.string.proxy_rule_custom_count, parseProxyRuleHosts(proxyRuleHosts).size)
                },
                onClick = { showRulesDialog = false; showProxyRuleDialog = true },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.auto_mirror_guard),
                summary = autoMirrorGuardSummary,
                onClick = { showRulesDialog = false; showAutoMirrorGuardDialog = true },
            )
            NetworkDomainRuleItems(selectedForceMode, perDomainForceMode) { domain ->
                showRulesDialog = false
                perDomainDialogTarget = domain.name
            }
        }
    }
    NetworkSettingsPage(
        embedded = embedded,
        siteAndProxy = {
            SettingNavigationItem(
                title = stringResource(Res.string.domain_name),
                valueText = state.domainDisplay,
                iconRes = Res.drawable.ic_domain,
                onClick = { showDomainDialog = true },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.custom_mirror_site),
                summary = customMirrorSite.takeIf { useCustomMirrorSite && it.isNotBlank() }
                    ?: stringResource(Res.string.custom_mirror_site_hint),
                iconRes = Res.drawable.ic_domain,
                onClick = { showCustomMirrorSiteDialog = true },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.proxy),
                summary = state.proxySummary,
                iconRes = Res.drawable.ic_vpn,
                onClick = { showProxyDialog = true },
            )
        },
        hosts = {
            SettingSwitchItem(
                title = stringResource(Res.string.use_built_in_hosts),
                summary = stringResource(Res.string.use_built_in_hosts_summary),
                checked = state.useBuiltInHosts,
                iconRes = Res.drawable.ic_hosts,
                onCheckedChange = onUseBuiltInHostsChange,
            )
            SettingSwitchItem(
                title = stringResource(Res.string.auto_built_in_hosts),
                summary = stringResource(Res.string.auto_built_in_hosts_summary),
                checked = state.autoBuiltInHosts,
                iconRes = Res.drawable.ic_hosts,
                onCheckedChange = onAutoBuiltInHostsChange,
            )
            SettingNavigationItem(
                title = stringResource(Res.string.custom_hosts),
                summary = customHostsData.takeIf(String::isNotBlank)?.take(60)
                    ?: stringResource(Res.string.custom_hosts_empty_summary),
                iconRes = Res.drawable.ic_edit_square,
                onClick = { showCustomHostsDialog = true },
            )
        },
        dnsAndEch = {
            SettingNavigationItem(
                title = stringResource(Res.string.use_doh),
                summary = if (dohEnabled) state.dohSummary else stringResource(Res.string.network_system_dns),
                iconRes = Res.drawable.ic_dns,
                onClick = { showDohDialog = true },
            )
            SettingSwitchItem(
                title = stringResource(Res.string.use_ech_gate),
                summary = stringResource(Res.string.use_ech_gate_summary),
                checked = state.useEchGate,
                iconRes = Res.drawable.ic_router,
                onCheckedChange = onUseEchGateChange,
            )
            SettingNavigationItem(
                title = stringResource(Res.string.gate_args_title),
                summary = gateArgsSummary,
                iconRes = Res.drawable.ic_router,
                onClick = { showGateArgsDialog = true },
            )
        },
        diagnostics = {
            SettingNavigationItem(
                title = stringResource(Res.string.network_open_diagnostics),
                summary = state.egressOutlet.ifBlank { stringResource(Res.string.egress_diagnostics_empty) },
                iconRes = Res.drawable.ic_router,
                onClick = { showEgressDiagnostics = true },
            )
            if (isDebugBuild()) {
                SettingNavigationItem(
                    title = stringResource(Res.string.view_node_latency),
                    summary = state.delaySummary,
                    iconRes = Res.drawable.ic_delay,
                    onClick = onOpenDelayTest,
                )
                SettingNavigationItem(
                    title = stringResource(Res.string.test_doh),
                    summary = stringResource(Res.string.test_doh_summary),
                    iconRes = Res.drawable.ic_dns,
                    onClick = onOpenDohTest,
                )
            }
            SettingNavigationItem(
                title = stringResource(Res.string.network_route_rules),
                summary = "$forceModeName · ${stringResource(Res.string.network_route_rule_count, perDomainForceMode.size)}",
                iconRes = Res.drawable.ic_edit_square,
                onClick = { showRulesDialog = true },
            )
        },
    )
}

/** [ForceMode] 的本地化名（每域覆盖对话框与摘要共用）。 */
@Composable
internal fun forceModeDisplayName(mode: ForceMode): String = stringResource(
    when (mode) {
        ForceMode.Auto -> Res.string.egress_force_auto
        ForceMode.ForceGate -> Res.string.egress_force_gate
        ForceMode.ForceDirect -> Res.string.egress_force_direct
        ForceMode.ForceProxy -> Res.string.egress_force_proxy
    }
)

@Composable
internal fun NetworkChoiceDialog(
    title: String,
    selectedValue: String,
    options: List<Pair<String, String>>,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit,
) {
    ChoiceDialog(
        title = title,
        options = options,
        selectedValue = selectedValue,
        onDismiss = onDismiss,
        onSelect = onSelect,
    )
}

@Composable
internal fun ProxyDialog(
    initialType: Int,
    initialIp: String,
    initialPort: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int, String, Int) -> Unit,
) {
    var selectedType by rememberSaveable(initialType) {
        mutableStateOf(
            ProxyTypeOption.entries.firstOrNull { it.value == initialType }
                ?: ProxyTypeOption.System
        )
    }
    var ip by rememberSaveable(initialIp) { mutableStateOf(initialIp) }
    var portText by rememberSaveable(initialPort) {
        mutableStateOf(initialPort.takeIf { it >= 0 }?.toString().orEmpty())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.proxy)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ProxyTypeOption.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = selectedType == option,
                                onClick = { selectedType = option },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Checkbox(
                            checked = selectedType == option,
                            onCheckedChange = null,
                        )
                        Text(
                            when (option) {
                                ProxyTypeOption.Direct -> stringResource(Res.string.direct)
                                ProxyTypeOption.System -> stringResource(Res.string.system_proxy)
                                ProxyTypeOption.Http -> stringResource(Res.string.http)
                                ProxyTypeOption.Socks -> stringResource(Res.string.socks)
                            }
                        )
                    }
                }
                val editable =
                    selectedType == ProxyTypeOption.Http || selectedType == ProxyTypeOption.Socks
                if (editable) {
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text(stringResource(Res.string.host_or_ipv4)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text(stringResource(Res.string.port)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(selectedType.value, ip, portText.toIntOrNull() ?: -1)
                }
            ) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun DelayTestDialog(
    currentHost: String,
    results: List<DelayResultUi>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.current_node_latency)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = currentHost,
                    style = MaterialTheme.typography.titleMedium,
                )
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    enableItemAnimation = false,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(results, key = { it.ip }) { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(item.ip)
                            Text(
                                text = if (item.delay >= 0) "${item.delay} ms" else stringResource(Res.string.network_timeout_text),
                                // 延迟三档是数据语义色（快/中/慢，图表色性质），不跟 primary/tertiary 走
                                // —— 那会丢掉"绿=快"的直觉。取值收进语义 token（P0 一致性收敛）：快/中为
                                // 补充色 HanimeDefaults.Colors.success / warning（双档对比度由
                                // SemanticColorsTest 钉住），慢档复用语义角色 error。
                                color = when (item.delay) {
                                    in 0 until 100 -> HanimeDefaults.Colors.success
                                    in 100..500 -> HanimeDefaults.Colors.warning
                                    else -> MaterialTheme.colorScheme.error
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {},
    )
}

@Composable
private fun DohTestDialog(
    currentHost: String,
    results: List<DohTestResultUi>,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.doh_test_result)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = currentHost,
                    style = MaterialTheme.typography.titleMedium,
                )
                LazyColumn(
                    modifier = Modifier.heightIn(max = 320.dp),
                    enableItemAnimation = false,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(results, key = { it.host }) { item ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(item.host)
                            Text(
                                text = item.message.ifBlank {
                                    if (item.delay >= 0) {
                                        "${item.delay} ms"
                                    } else {
                                        stringResource(Res.string.network_timeout_text)
                                    }
                                },
                                // 同上：数据语义色，与上处的 token 保持一致（success / warning / error）。
                                color = when (item.delay) {
                                    in 0 until 100 -> HanimeDefaults.Colors.success
                                    in 100..500 -> HanimeDefaults.Colors.warning
                                    else -> MaterialTheme.colorScheme.error
                                },
                            )
                            if (item.ips.isNotEmpty()) {
                                Text(
                                    text = item.ips.joinToString(),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {},
    )
}

/**
 * 出站诊断窗：近端事件流（与上报同源）。只展示、不决策；
 * "复制"把同一份导出文本送进剪贴板，报障时粘出来即复现。
 */
@Composable
internal fun EgressDiagnosticsDialog(
    events: List<EgressEventUi>,
    report: String,
    onCopy: () -> Unit,
    onDismiss: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.egress_diagnostics)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (report.isNotBlank()) {
                    Text(
                        text = report,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                actions()
                if (events.isEmpty()) {
                    Text(stringResource(Res.string.egress_diagnostics_empty))
                } else {
                    events.forEach { event ->
                        Column(Modifier.fillMaxWidth()) {
                            Text(event.title, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = event.detail,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCopy) {
                Text(stringResource(Res.string.egress_copy))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.egress_close))
            }
        },
    )
}

@Composable
private fun DohDialog(
    enabled: Boolean,
    preset: String,
    customUrl: String,
    bootstrapIps: String,
    timeoutSeconds: Int,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, String, String, String, Int) -> Unit,
) {
    var dohEnabled by rememberSaveable(enabled) { mutableStateOf(enabled) }
    var presetValue by rememberSaveable(preset) {
        mutableStateOf(preset.ifBlank { DohConfig.presets.first().key })
    }
    var customValue by rememberSaveable(customUrl) { mutableStateOf(customUrl) }
    var bootstrapValue by rememberSaveable(bootstrapIps) { mutableStateOf(bootstrapIps) }
    var timeoutValue by rememberSaveable(timeoutSeconds) { mutableStateOf(timeoutSeconds.toString()) }
    var showPresetDialog by rememberSaveable { mutableStateOf(false) }

    if (showPresetDialog) {
        NetworkChoiceDialog(
            title = stringResource(Res.string.doh_preset),
            selectedValue = presetValue,
            options = DohConfig.presets.map { it.title to it.key } + (stringResource(Res.string.custom) to "custom"),
            onDismiss = { showPresetDialog = false },
            onSelect = {
                presetValue = it
                showPresetDialog = false
            },
        )
    }

    if (showPresetDialog) return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.doh_settings)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = dohEnabled, onClick = { dohEnabled = !dohEnabled })
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = dohEnabled, onCheckedChange = null)
                    Text(stringResource(Res.string.use_doh))
                }

                if (dohEnabled) {
                    SettingNavigationItem(
                        title = stringResource(Res.string.doh_preset),
                        valueText = DohConfig.presets.firstOrNull { it.key == presetValue }?.title
                            ?: stringResource(Res.string.custom),
                        iconRes = Res.drawable.ic_domain,
                        onClick = { showPresetDialog = true },
                    )

                    OutlinedTextField(
                        value = customValue,
                        onValueChange = { customValue = it },
                        label = { Text(stringResource(Res.string.doh_custom_url)) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                    )

                    OutlinedTextField(
                        value = bootstrapValue,
                        onValueChange = { bootstrapValue = it },
                        label = { Text(stringResource(Res.string.doh_bootstrap_ips)) },
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(stringResource(Res.string.doh_bootstrap_ips_summary)) },
                    )

                    OutlinedTextField(
                        value = timeoutValue,
                        onValueChange = { timeoutValue = it.filter(Char::isDigit).take(2) },
                        label = { Text(stringResource(Res.string.doh_timeout_seconds)) },
                        modifier = Modifier.fillMaxWidth(),
                        supportingText = { Text(stringResource(Res.string.doh_timeout_seconds_summary)) },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    dohEnabled,
                    presetValue,
                    customValue.trim(),
                    bootstrapValue.trim(),
                    timeoutValue.toIntOrNull()?.coerceIn(1, 60) ?: 10,
                )
            }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

/** B2-3：自定义代理规则编辑。存**原文**，解析交给 commonMain 的 [parseProxyRuleHosts]。 */
@Composable
private fun ProxyRuleDialog(
    currentText: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by rememberSaveable(currentText) { mutableStateOf(currentText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.proxy_rule_custom)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                minLines = 8,
                supportingText = { Text(stringResource(Res.string.proxy_rule_custom_hint)) },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text(stringResource(Res.string.confirm)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
internal fun GateArgsDialog(
    dohUrl: String,
    echB64: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    var dohValue by rememberSaveable(dohUrl) { mutableStateOf(dohUrl) }
    var b64Value by rememberSaveable(echB64) { mutableStateOf(echB64) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.gate_args_title)) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = dohValue,
                    onValueChange = { dohValue = it },
                    label = { Text(stringResource(Res.string.gate_args_doh)) },
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(stringResource(Res.string.gate_args_doh_summary)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = b64Value,
                    onValueChange = { b64Value = it },
                    label = { Text(stringResource(Res.string.gate_args_echb64)) },
                    modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text(stringResource(Res.string.gate_args_echb64_summary)) },
                    minLines = 2,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(dohValue.trim(), b64Value.trim())
            }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(Res.string.cancel)) }
        },
    )
}

@Composable
private fun CustomHostsDialog(
    currentData: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by rememberSaveable(currentData) { mutableStateOf(currentData) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.custom_hosts)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(Res.string.host_or_ipv4)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(stringResource(Res.string.custom_hosts_format)) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.trim()) }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
internal fun CustomMirrorSiteDialog(
    enabled: Boolean,
    currentUrl: String,
    appendPath: Boolean,
    testResult: String?,
    isTesting: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Boolean, String, Boolean) -> Unit,
    onTest: ((String, Boolean) -> Unit)? = null,
) {
    var customEnabled by rememberSaveable(enabled) { mutableStateOf(enabled) }
    var text by rememberSaveable(currentUrl) { mutableStateOf(currentUrl) }
    var appendPathToApi by rememberSaveable(appendPath) { mutableStateOf(appendPath) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.custom_mirror_site)) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .selectable(selected = customEnabled, onClick = { customEnabled = !customEnabled })
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = customEnabled, onCheckedChange = null)
                    Text(stringResource(Res.string.enable_custom_mirror_site))
                }

                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringResource(Res.string.custom_mirror_site)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    supportingText = { Text(stringResource(Res.string.custom_mirror_site_hint)) },
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(Res.string.custom_mirror_api_path_mode),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    CustomMirrorPathModeOption(
                        selected = appendPathToApi,
                        title = stringResource(Res.string.custom_mirror_api_path_follow_home),
                        summary = stringResource(Res.string.custom_mirror_api_path_follow_home_summary),
                        onClick = { appendPathToApi = true },
                    )
                    CustomMirrorPathModeOption(
                        selected = !appendPathToApi,
                        title = stringResource(Res.string.custom_mirror_api_path_root),
                        summary = stringResource(Res.string.custom_mirror_api_path_root_summary),
                        onClick = { appendPathToApi = false },
                    )
                }

                if (onTest != null) {
                    Button(
                        enabled = text.isNotBlank() && !isTesting,
                        onClick = { onTest(text.trim(), appendPathToApi) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(Res.string.test_connection))
                    }
                }

                if (isTesting) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                testResult?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(customEnabled, text.trim(), appendPathToApi) }) {
                Text(stringResource(Res.string.confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(Res.string.cancel))
            }
        },
    )
}

@Composable
private fun CustomMirrorPathModeOption(
    selected: Boolean,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RadioButton(
            selected = selected,
            onClick = null
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
