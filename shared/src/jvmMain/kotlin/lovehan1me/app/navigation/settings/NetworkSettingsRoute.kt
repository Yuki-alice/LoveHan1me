package lovehan1me.app.navigation.settings

import lovehan1me.core.util.LogUtil
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import lovehan1me.ui.component.HapticTextButton as TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import lovehan1me.data.SettingsRepository
import lovehan1me.Res
import lovehan1me.alternative
import lovehan1me.custom
import lovehan1me.custom_mirror_site_test_failed
import lovehan1me.custom_mirror_site_test_failed_http
import lovehan1me.custom_mirror_site_test_parse_failed
import lovehan1me.custom_mirror_site_test_partial_success
import lovehan1me.custom_mirror_site_test_success
import lovehan1me.custom_mirror_site_watch_test_failed
import lovehan1me.custom_mirror_site_watch_test_failed_http
import lovehan1me.default_
import lovehan1me.direct
import lovehan1me.doh_conflict_message
import lovehan1me.doh_disabled_summary
import lovehan1me.http_proxy
import lovehan1me.invalid_ip_or_port
import lovehan1me.gate_args_invalid_doh
import lovehan1me.gate_args_invalid_b64
import lovehan1me.loading
import lovehan1me.node_latency_sum
import lovehan1me.socks_proxy
import lovehan1me.system_proxy
import lovehan1me.unknow
import lovehan1me.warning
import lovehan1me.ech_gate_status_failed
import lovehan1me.ech_gate_status_running
import lovehan1me.ech_gate_status_starting
import lovehan1me.ech_gate_status_stopped
import lovehan1me.egress_tri_melted
import lovehan1me.egress_tri_unstable
import lovehan1me.egress_tri_no_route
import lovehan1me.egress_outlet_via_gate
import lovehan1me.egress_outlet_via_default
import lovehan1me.egress_outlet_mixed
import lovehan1me.egress_outlet_none
import lovehan1me.egress_ech_acceptance
import lovehan1me.egress_report_status_fail
import lovehan1me.egress_report_status_ok
import lovehan1me.egress_report_status_unknown
import lovehan1me.egress_report_status_warn
import lovehan1me.egress_report_step_domain
import lovehan1me.egress_report_step_gateway
import lovehan1me.egress_report_step_quality
import lovehan1me.egress_report_step_route
import lovehan1me.egress_report_verdict_domains_melted
import lovehan1me.egress_report_verdict_gateway_failed
import lovehan1me.egress_report_verdict_healthy
import lovehan1me.egress_report_verdict_no_data
import lovehan1me.egress_report_verdict_no_route
import lovehan1me.egress_report_verdict_unstable
import lovehan1me.network_timeout_text
import lovehan1me.mpv_socks5_warning
import lovehan1me.domain_change_tips
import lovehan1me.doh_conflict_message
import lovehan1me.custom_mirror_site_warning
import lovehan1me.custom_mirror_site_testing
import lovehan1me.custom_mirror_site_invalid
import lovehan1me.network_hosts_import_success
import lovehan1me.network_config_export_success
import lovehan1me.network_config_export_failed
import lovehan1me.network_config_import_config_applied
import lovehan1me.network_config_import_failed
import lovehan1me.network_config_import_invalid
import lovehan1me.confirm
import lovehan1me.cancel
import lovehan1me.attention
import lovehan1me.site.hanime1.Parser
import lovehan1me.data.network.CdnIpProbe
import lovehan1me.data.network.EchGateRuntime
import lovehan1me.data.network.DohConfig
import lovehan1me.data.network.ECH_GATE_TIMEOUT_SEC_MAX
import lovehan1me.data.network.ECH_GATE_TIMEOUT_SEC_MIN
import lovehan1me.data.network.HanimeDns
import lovehan1me.data.network.HanimeProxySelector
import lovehan1me.data.network.NetworkConfigManager
import lovehan1me.data.network.isPlausibleEchB64
import lovehan1me.core.platform.rememberBackupExportLauncher
import lovehan1me.core.platform.rememberBackupImportLauncher
import lovehan1me.data.network.ServiceCreator
import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.parseProxyRuleHosts
import lovehan1me.data.network.egress.proxyRuleSummary
import lovehan1me.data.network.egress.RouteRegistry
import lovehan1me.data.network.egress.EgressEvents
import lovehan1me.data.network.egress.EgressDiagnosisTexts
import lovehan1me.data.network.egress.EgressStatusTexts
import lovehan1me.data.network.egress.EgressOutletTexts
import lovehan1me.data.network.egress.buildEgressExport
import lovehan1me.data.network.egress.egressDiagnosis
import lovehan1me.data.network.egress.formatReport
import lovehan1me.data.network.egress.detail
import lovehan1me.data.network.egress.egressOutlet
import lovehan1me.data.network.egress.egressStatusSnapshot
import lovehan1me.data.network.egress.formatLine
import lovehan1me.data.network.egress.formatLines
import lovehan1me.data.network.egress.recentEgressRows
import lovehan1me.data.network.egress.title
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.core.domain.model.VideoSiteMirror
import lovehan1me.site.SiteCatalog
import lovehan1me.site.SiteSwitcher
import lovehan1me.ui.component.ConfirmDialog
import lovehan1me.feature.settings.DelayResultUi
import lovehan1me.feature.settings.DohTestResultUi
import lovehan1me.feature.settings.EgressEventUi
import lovehan1me.feature.settings.NetworkSettingsScreen
import lovehan1me.feature.settings.NetworkSettingsUiState
import lovehan1me.core.util.AppToast
import okhttp3.Request
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lovehan1me.core.platform.currentEpochMillis
import org.jetbrains.compose.resources.getString
import kotlinx.coroutines.runBlocking

private enum class DohConflictTarget {
    EnableDoH,
    EnableBuiltInHosts,
}

@Composable
actual fun NetworkSettingsRouteScreen(embedded: Boolean) {
    val coroutineScope = rememberCoroutineScope()
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
    var currentHost by remember { mutableStateOf(SettingsRepository.baseUrl) }
    var isDelayTesting by remember { mutableStateOf(false) }
    var isDohTesting by remember { mutableStateOf(false) }
    var isCustomMirrorTesting by remember { mutableStateOf(false) }
    var customMirrorTestResult by remember { mutableStateOf<String?>(null) }
    var showDomainRestartConfirm by remember { mutableStateOf(false) }
    var showCustomHostsValidationError by remember { mutableStateOf<List<String>?>(null) }
    var showCustomMirrorValidationError by remember { mutableStateOf(false) }
    var showCustomMirrorWarningConfirm by remember { mutableStateOf(false) }
    var showDohConflictConfirm by remember { mutableStateOf(false) }
    var showSocksWarning by remember { mutableStateOf(false) }
    var pendingDomainValue by remember { mutableStateOf("") }
    var pendingUseCustomMirrorSite by remember { mutableStateOf(SettingsRepository.useCustomMirrorSite) }
    var pendingCustomMirrorSite by remember { mutableStateOf(SettingsRepository.customMirrorSite) }
    var pendingAppendCustomMirrorPath by remember { mutableStateOf(SettingsRepository.appendCustomMirrorPath) }
    var pendingDohConflictTarget by remember { mutableStateOf(DohConflictTarget.EnableDoH) }
    var pendingDohEnabled by remember { mutableStateOf(SettingsRepository.useDoH) }
    var pendingDohPreset by remember { mutableStateOf(SettingsRepository.dohPreset) }
    var pendingDohCustomUrl by remember { mutableStateOf(SettingsRepository.dohCustomUrl) }
    var pendingDohBootstrapIps by remember { mutableStateOf(SettingsRepository.dohBootstrapIps) }
    var pendingDohTimeoutSeconds by remember { mutableIntStateOf(SettingsRepository.dohTimeoutSeconds) }
    // B4-1 / F13：网络配置导入导出复用全量备份的同一套文件通道（SAF / File / 分享）。
    val exportNetworkConfigLauncher = rememberBackupExportLauncher { uri ->
        uri ?: return@rememberBackupExportLauncher
        coroutineScope.launch(Dispatchers.IO) {
            runCatching { NetworkConfigManager.exportTo(uri) }
                .onSuccess { AppToast.success(getString(Res.string.network_config_export_success)) }
                .onFailure { AppToast.error(getString(Res.string.network_config_export_failed)) }
        }
    }
    val importNetworkConfigLauncher = rememberBackupImportLauncher { uri ->
        uri ?: return@rememberBackupImportLauncher
        coroutineScope.launch(Dispatchers.IO) {
            when (val outcome = runCatching { NetworkConfigManager.importFrom(uri) }.getOrNull()) {
                NetworkConfigManager.ImportOutcome.ConfigApplied ->
                    AppToast.success(getString(Res.string.network_config_import_config_applied))
                is NetworkConfigManager.ImportOutcome.HostsImported ->
                    AppToast.success(getString(Res.string.network_hosts_import_success, outcome.count))
                NetworkConfigManager.ImportOutcome.Invalid ->
                    AppToast.warning(getString(Res.string.network_config_import_invalid))
                null ->
                    AppToast.error(getString(Res.string.network_config_import_failed))
            }
            // 导入可能改了站点/出口，刷新本页展示的当前地址。
            currentHost = SettingsRepository.baseUrl
        }
    }
    val delayResults = remember { mutableStateListOf<DelayResultUi>() }
    val dohTestResults = remember { mutableStateListOf<DohTestResultUi>() }
    val networkTimeoutText = stringResource(Res.string.network_timeout_text)
    // P6d-3-C2：以下 builder/后台回调在非 @Composable 上下文（remember{}/executor），字符串在此预解析后传入
    val unknownText = stringResource(Res.string.unknow)
    val domainDefaultText = stringResource(Res.string.default_)
    val domainAlternativeText = stringResource(Res.string.alternative)
    val directText = stringResource(Res.string.direct)
    val systemProxyText = stringResource(Res.string.system_proxy)
    val httpProxyTemplate = stringResource(Res.string.http_proxy)
    val socksProxyTemplate = stringResource(Res.string.socks_proxy)
    val nodeLatencyText = stringResource(Res.string.node_latency_sum)
    val dohDisabledText = stringResource(Res.string.doh_disabled_summary)
    val dohConflictText = stringResource(Res.string.doh_conflict_message)
    val customText = stringResource(Res.string.custom)
    val failedHttpTemplate = stringResource(Res.string.custom_mirror_site_test_failed_http)
    val successTemplate = stringResource(Res.string.custom_mirror_site_test_success)
    val partialTemplate = stringResource(Res.string.custom_mirror_site_test_partial_success)
    val parseFailedTemplate = stringResource(Res.string.custom_mirror_site_test_parse_failed)
    val failedTemplate = stringResource(Res.string.custom_mirror_site_test_failed)
    val watchFailedHttpTemplate = stringResource(Res.string.custom_mirror_site_watch_test_failed_http)
    val watchFailedTemplate = stringResource(Res.string.custom_mirror_site_watch_test_failed)
    val loadingText = stringResource(Res.string.loading)
    // 网关状态行：2s 轮询一次运行态（端口/拉起中/失败原因），用户报障时先看这里。
    var gateStatusTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(2_000L)
            gateStatusTick++
        }
    }
    val gateRunningTemplate = stringResource(Res.string.ech_gate_status_running)
    val gateStartingText = stringResource(Res.string.ech_gate_status_starting)
    val gateStoppedText = stringResource(Res.string.ech_gate_status_stopped)
    val gateFailedTemplate = stringResource(Res.string.ech_gate_status_failed)
    val triMeltedTemplate = stringResource(Res.string.egress_tri_melted)
    val triUnstableTemplate = stringResource(Res.string.egress_tri_unstable)
    val triNoRouteText = stringResource(Res.string.egress_tri_no_route)
    // 三态与诊断的判定本体已上提到 commonMain 纯函数（iOS 网络页要用同一份）：
    // 这里只剩"取快照 + 按本地化文案排版"，不再自己算熔断域。
    val snapshot = remember(gateStatusTick, settings) { egressStatusSnapshot(currentEpochMillis()) }
    val echGateStatus = remember(snapshot) {
        snapshot.formatLines(
            EgressStatusTexts(
                running = gateRunningTemplate,
                starting = gateStartingText,
                stopped = gateStoppedText,
                failed = gateFailedTemplate,
                melted = triMeltedTemplate,
                unstable = triUnstableTemplate,
                noRoute = triNoRouteText,
            )
        )
    }
    // B1-6「当前出口」：近 10 分钟窗口的出口分布 + 网关口径成功率。
    // 与三态同源（都读 commonMain 的 EgressEvents / 判定），随同一个 2s tick 刷新。
    val outletTexts = EgressOutletTexts(
        viaGate = stringResource(Res.string.egress_outlet_via_gate),
        viaDefault = stringResource(Res.string.egress_outlet_via_default),
        mixed = stringResource(Res.string.egress_outlet_mixed),
        none = stringResource(Res.string.egress_outlet_none),
        acceptance = stringResource(Res.string.egress_ech_acceptance),
    )
    val egressOutletLine = remember(gateStatusTick, outletTexts) {
        egressOutlet(currentEpochMillis()).formatLine(outletTexts)
    }
    // 诊断事件（2s tick 刷新，近 50 条）与导出文本同源；时间口径由 commonMain 统一给出。
    val egressEvents = remember(gateStatusTick) {
        recentEgressRows(50).map { row -> EgressEventUi(title = row.title(), detail = row.detail()) }
    }
    val egressExportText = remember(gateStatusTick) {
        buildEgressExport(EgressEvents.recent().takeLast(50))
    }
    // B4-4 诊断报告结论层：结论与四步判定全由 commonMain `egressDiagnosis`/`formatReport` 给出，
    // 这里只把本地化模板取好；与三态/出口行共用同一数据源与 2s tick。
    val diagnosisTexts = EgressDiagnosisTexts(
        stepGateway = stringResource(Res.string.egress_report_step_gateway),
        stepRoute = stringResource(Res.string.egress_report_step_route),
        stepQuality = stringResource(Res.string.egress_report_step_quality),
        stepDomain = stringResource(Res.string.egress_report_step_domain),
        statusOk = stringResource(Res.string.egress_report_status_ok),
        statusWarn = stringResource(Res.string.egress_report_status_warn),
        statusFail = stringResource(Res.string.egress_report_status_fail),
        statusUnknown = stringResource(Res.string.egress_report_status_unknown),
        verdictHealthy = stringResource(Res.string.egress_report_verdict_healthy),
        verdictGatewayFailed = stringResource(Res.string.egress_report_verdict_gateway_failed),
        verdictNoRoute = stringResource(Res.string.egress_report_verdict_no_route),
        verdictDomainsMelted = stringResource(Res.string.egress_report_verdict_domains_melted),
        verdictUnstable = stringResource(Res.string.egress_report_verdict_unstable),
        verdictNoData = stringResource(Res.string.egress_report_verdict_no_data),
    )
    val egressReport = remember(gateStatusTick, diagnosisTexts) {
        egressDiagnosis(currentEpochMillis()).formatReport(diagnosisTexts)
    }
    val uiState = remember(
        settings, unknownText, domainDefaultText, domainAlternativeText, directText,
        systemProxyText, httpProxyTemplate, socksProxyTemplate, nodeLatencyText,
        dohDisabledText, dohConflictText, customText, echGateStatus,
        egressOutletLine, snapshot,
    ) {
        buildNetworkSettingsUiState(
            domainDefaultText, domainAlternativeText, directText, systemProxyText,
            httpProxyTemplate, socksProxyTemplate, nodeLatencyText,
            dohDisabledText, dohConflictText, customText, echGateStatus,
            egressOutletLine, snapshot.gateRetryable,
        )
    }
    val customMirrorInvalidText = stringResource(Res.string.custom_mirror_site_invalid)
    val customMirrorTestingText = stringResource(Res.string.custom_mirror_site_testing)
    fun stopDelayTest() {
        isDelayTesting = false
    }

    fun stopDohTest() {
        isDohTesting = false
    }

    /**
     * 节点延迟 = **TCP 443 握手耗时**。
     *
     * 为什么不能用 `InetAddress.isReachable`：拿不到 raw socket 权限时（Windows 常见）
     * 它退化成 **TCP echo（port 7）**探测，对着 Cloudflare 边缘 IP 恒返回 false ⇒
     * 面板上只剩一排 "-1"，看着像"节点全挂"，其实一次都没测成功。
     *
     * 实测（2026-09-21，本机）：内置 IP 里 172.64.229.154 / 172.64.33.1 / 104.19.0.1
     * 的 443 握手是 170–230ms；同一批 IP 用 port 7 探测则全部 -1。
     * 测的是 443 而不是 80，因为业务流量本来就走 443——握手通就等于这个节点能建连。
     */
    fun measureDelay(ip: String): Int {
        return try {
            val start = currentEpochMillis()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getByName(ip), 443), 2000)
            }
            (currentEpochMillis() - start).toInt()
        } catch (_: Exception) {
            -1
        }
    }

    fun scheduleNextTest(ipList: List<String>) {
        // P6d-4：原 Handler.postDelayed 轮询链改协程循环；IO 线程直写 Compose 快照状态（合法）
        if (!isDelayTesting) return
        coroutineScope.launch(Dispatchers.IO) {
            while (isDelayTesting) {
                for (ip in ipList) {
                    if (!isDelayTesting) return@launch
                    val delay = measureDelay(ip)
                    val index = delayResults.indexOfFirst { it.ip == ip }
                    if (index >= 0) {
                        delayResults[index] = DelayResultUi(ip, delay)
                    }
                }
                delay(2000L)
            }
        }
    }

    fun runDohTest() {
        if (isDohTesting) return
        val host = SimpleUri(SettingsRepository.baseUrl).host ?: unknownText
        currentHost = SettingsRepository.baseUrl
        dohTestResults.clear()
        isDohTesting = true
        coroutineScope.launch(Dispatchers.IO) {
            val start = currentEpochMillis()
            val result = runCatching { HanimeDns().lookupByDoHOnly(host) }
            val delay = (currentEpochMillis() - start).toInt()
            dohTestResults.clear()
            result.onSuccess { list ->
                    dohTestResults.add(
                        DohTestResultUi(
                            host = host,
                            ips = list.mapNotNull { it.hostAddress }.distinct(),
                            delay = delay,
                            message = "",
                        )
                    )
                }.onFailure { throwable ->
                    LogUtil.w("DOH_TEST", "lookup failed for $host: ${throwable.message}")
                    dohTestResults.add(
                        DohTestResultUi(
                            host = host,
                            ips = emptyList(),
                            delay = -1,
                            message = throwable.message?.ifBlank { networkTimeoutText }
                                ?: networkTimeoutText,
                        )
                    )
                }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopDelayTest()
            stopDohTest()
        }
    }

    // F8/B2-2：规则摘要的判据在 commonMain（三端共用同一份），这里只把当前设置喂进去。
    // 读不到/解析不出一律回退到最保守的档，绝不让设置页因为一个坏值崩掉。
    val proxyMode = SettingsRepository.proxyMode
    val proxyRuleHosts = SettingsRepository.proxyRuleHosts
    val autoMirrorGuard = SettingsRepository.autoMirrorGuard
    val perDomainForceMode = SettingsRepository.perDomainForceMode
    val echGateTimeoutSec = SettingsRepository.echGateTimeoutSec
    val echGateDohUrl = SettingsRepository.echGateDohUrl
    val echGateEchB64 = SettingsRepository.echGateEchB64
    val proxyRule = proxyRuleSummary(
        mode = proxyMode,
        force = runCatching { SettingsRepository.egressForceMode }.getOrDefault(ForceMode.Auto),
        siteHost = runCatching { SimpleUri(SettingsRepository.baseUrl).host }.getOrNull(),
        userRules = parseProxyRuleHosts(proxyRuleHosts),
    )

    NetworkSettingsScreen(
        state = uiState,
        domainOptions = buildDomainOptions(domainDefaultText, domainAlternativeText),
        currentHost = currentHost,
        delayResults = delayResults,
        dohTestResults = dohTestResults,
        isDelayTesting = isDelayTesting,
        isDohTesting = isDohTesting,
        proxyType = SettingsRepository.proxyType,
        proxyIp = SettingsRepository.proxyIp,
        proxyPort = SettingsRepository.proxyPort,
        dohEnabled = SettingsRepository.useDoH,
        dohPreset = SettingsRepository.dohPreset,
        dohCustomUrl = SettingsRepository.dohCustomUrl,
        dohBootstrapIps = SettingsRepository.dohBootstrapIps,
        dohTimeoutSeconds = SettingsRepository.dohTimeoutSeconds,
        useCustomMirrorSite = SettingsRepository.useCustomMirrorSite,
        customMirrorSite = SettingsRepository.customMirrorSite,
        appendCustomMirrorPath = SettingsRepository.appendCustomMirrorPath,
        customMirrorTestResult = customMirrorTestResult,
        isCustomMirrorTesting = isCustomMirrorTesting,
        onDomainChange = { newValue ->
            val origin = SettingsRepository.baseUrl
            if (newValue != origin) {
                pendingDomainValue = newValue
                pendingUseCustomMirrorSite = false
                pendingCustomMirrorSite = SettingsRepository.customMirrorSite
                pendingAppendCustomMirrorPath = SettingsRepository.appendCustomMirrorPath
                showDomainRestartConfirm = true
            }
        },
        onSaveCustomMirrorSite = { enabled, url, appendPath ->
            val normalizedUrl = normalizeCustomMirrorSite(url)
            if (enabled && normalizedUrl == null) {
                showCustomMirrorValidationError = true
                return@NetworkSettingsScreen
            }
            val customMirrorSite = normalizedUrl.orEmpty()
            if (enabled != SettingsRepository.useCustomMirrorSite ||
                customMirrorSite != SettingsRepository.customMirrorSite ||
                appendPath != SettingsRepository.appendCustomMirrorPath
            ) {
                pendingUseCustomMirrorSite = enabled
                pendingCustomMirrorSite = customMirrorSite
                pendingAppendCustomMirrorPath = appendPath
                if (enabled) {
                    showCustomMirrorWarningConfirm = true
                } else {
                    showDomainRestartConfirm = true
                }
            }
        },
        onTestCustomMirrorSite = { url, appendPath ->
            val normalizedUrl = normalizeCustomMirrorSite(url)
            if (normalizedUrl == null) {
                customMirrorTestResult = customMirrorInvalidText
                return@NetworkSettingsScreen
            }
            if (isCustomMirrorTesting) return@NetworkSettingsScreen
            isCustomMirrorTesting = true
            customMirrorTestResult = customMirrorTestingText
            coroutineScope.launch(Dispatchers.IO) {
                val result = testCustomMirrorSite(
                    normalizedUrl,
                    appendPath,
                    failedHttpTemplate,
                    successTemplate,
                    partialTemplate,
                    parseFailedTemplate,
                    failedTemplate,
                    watchFailedHttpTemplate,
                    watchFailedTemplate,
                    loadingText,
                )
                customMirrorTestResult = result
                isCustomMirrorTesting = false
            }
        },
        onUseBuiltInHostsChange = { value ->
            if (value && SettingsRepository.useDoH) {
                showDohConflictConfirm = true
                pendingDohConflictTarget = DohConflictTarget.EnableBuiltInHosts
                return@NetworkSettingsScreen
            }
            coroutineScope.launch {
                SettingsRepository.update { it.copy(useBuiltInHosts = value) }
                // F21：这里**不再杀进程**。该开关的读取路径本就是每请求的
                //（`HanimeDns.lookup` 每次读设置；`resolveStaticIps` 走 raw 比对缓存），
                // 所以"热生效"本就成立 —— 从上游继承来的"重启才生效"从未必要。
                //
                // 真正需要刷新的是**网关的 seed IP 列表**：`echGateSeedIps` 只在启动时收一次，
                // 网关会把它按域缓进 plan 里（`plans` 是包级 map，失效只走 upstream error）。
                // 所以重启的是**网关**，不是整个应用 —— 用户不会看到应用重启，只是网关换一批种子。
                CdnIpProbe.invalidate()
                if (SettingsRepository.useEchGate) {
                    EchGateRuntime.stop()
                    EchGateRuntime.start()
                }
            }
        },
        onAutoBuiltInHostsChange = { value ->
            coroutineScope.launch {
                SettingsRepository.update { it.copy(autoBuiltInHosts = value) }
                // 开关一改，缓存里的探测结果就不再作数：开→重新探测，关→下次走系统 DNS。
                CdnIpProbe.invalidate()
            }
        },
        onUseEchGateChange = { value ->
            coroutineScope.launch {
                SettingsRepository.update { it.copy(useEchGate = value) }
                // 网关是进程外/进程内运行时，开关就是它的生死。拦截器常驻且自己看端口，
                // 无需重建客户端；这里只经门面转达，不碰任何具体运行时实现。
                // 用户主动开关 = 重新给一次机会：把各域健康度归零，否则刚被熔断过的网关
                // 会在冷却期内"开了也不管事"，看起来像开关失灵。
                RouteRegistry.reset()
                if (value) EchGateRuntime.start() else EchGateRuntime.stop()
            }
        },
        // B1-7：一键重试。与"重开开关"同语义 —— 先把各域健康度归零（刚被熔断过的网关
        // 会在冷却期内"重试了也不管事"），再让门面重新拉起。start() 对 Failed/Exited
        // 不会短路（只有 port>0 / starting 才短路），所以这里无需先 stop()。
        onRetryEchGate = {
            coroutineScope.launch {
                RouteRegistry.reset()
                EchGateRuntime.start()
            }
        },
        onSaveCustomHosts = { data ->
            val errors = HanimeDns.validateCustomHosts(data)
            if (errors.isNotEmpty()) {
                showCustomHostsValidationError = errors
                return@NetworkSettingsScreen
            }
            coroutineScope.launch {
                SettingsRepository.update { it.copy(customHostsData = data) }
            }
        },
        customHostsData = SettingsRepository.customHostsData,
        onImportHosts = { importNetworkConfigLauncher() },
        onExportNetworkConfig = { exportNetworkConfigLauncher(NetworkConfigManager.SUGGESTED_FILE_NAME) },
        onSaveDohSettings = { enabled, preset, url, bootstrapIps, timeoutSeconds ->
            pendingDohEnabled = enabled
            pendingDohPreset = preset
            pendingDohCustomUrl = url
            pendingDohBootstrapIps = bootstrapIps
            pendingDohTimeoutSeconds = timeoutSeconds
            if (enabled && SettingsRepository.useBuiltInHosts) {
                showDohConflictConfirm = true
                pendingDohConflictTarget = DohConflictTarget.EnableDoH
                return@NetworkSettingsScreen
            }
            coroutineScope.launch {
                SettingsRepository.update { it.copy(useDoH = enabled, dohPreset = preset, dohCustomUrl = url, dohBootstrapIps = bootstrapIps, dohTimeoutSeconds = timeoutSeconds.coerceIn(1, 60)) }
                currentHost = SettingsRepository.baseUrl
            }
        },
        onOpenDelayTest = {
            val host = SimpleUri(SettingsRepository.baseUrl).host ?: unknownText
            currentHost = SettingsRepository.baseUrl
            delayResults.clear()
            isDelayTesting = true
            coroutineScope.launch(Dispatchers.IO) {
                val ipList = HanimeDns().getCDNList(host)
                LogUtil.i("delayTest", ipList.toString())
                delayResults.clear()
                delayResults.addAll(ipList.map { DelayResultUi(it, -1) })
                scheduleNextTest(ipList)
            }
        },
        onOpenDohTest = { runDohTest() },
        onDismissDelayTest = { stopDelayTest() },
        onDismissDohTest = { stopDohTest() },
        onApplyProxy = { type, ip, port ->
            val valid = when (type) {
                HanimeProxySelector.TYPE_DIRECT, HanimeProxySelector.TYPE_SYSTEM -> true
                HanimeProxySelector.TYPE_HTTP, HanimeProxySelector.TYPE_SOCKS -> HanimeProxySelector.validateIp(ip) && HanimeProxySelector.validatePort(
                    port
                )

                else -> false
            }
            if (!valid) {
                // P6d-3-C2 附带：回调内非 suspend，用 scope 桥 CMP getString（C3 同模式先行一处）
                coroutineScope.launch { AppToast.warning(getString(Res.string.invalid_ip_or_port)) }
                return@NetworkSettingsScreen
            }
            if (type == HanimeProxySelector.TYPE_SOCKS) {
                showSocksWarning = true
            }
            coroutineScope.launch {
                SettingsRepository.update { it.copy(proxyType = lovehan1me.core.domain.model.ProxyType.fromId(type), proxyIp = ip, proxyPort = port) }
                HanimeProxySelector.rebuildNetwork()
                // B2-4：桌面网关把上游代理吃进启动参数（`--upstream-proxy`），运行中改代理
                // 必须重启网关才能进/退代理模式；与 F21（改 hosts 重启网关）同模式。
                // Android/iOS 起服器尚未接该参数（mobile.go `StartFlat` 无此形参），重启对它们
                // 只是同模式重启一次、无害，等移动端接好参数后此处自动生效。
                if (SettingsRepository.useEchGate) {
                    EchGateRuntime.stop()
                    EchGateRuntime.start()
                }
            }
        },
        embedded = embedded,
        proxyMode = proxyMode,
        proxyRule = proxyRule,
        proxyRuleHosts = proxyRuleHosts,
        autoMirrorGuard = autoMirrorGuard,
        onAutoMirrorGuardChange = { guard ->
            coroutineScope.launch {
                // 策略是"每次评估时热读"（见 AutoMirrorSwitch），改完下一次触发即生效，无需重建。
                SettingsRepository.update { it.copy(autoMirrorGuard = guard) }
            }
        },
        perDomainForceMode = perDomainForceMode,
        onPerDomainForceModeChange = { domain, mode ->
            coroutineScope.launch {
                // B4-2：mode == null = 清除该域覆盖（跟随全局）。选择器与调度器都是"每请求热读"，
                // 改完即生效；不重建（nonProxyHosts 只表达默认口径，不逐域，见其 KDoc）。
                SettingsRepository.update { s ->
                    val next = s.perDomainForceMode.toMutableMap()
                    if (mode == null) next.remove(domain.name) else next[domain.name] = mode.name
                    s.copy(perDomainForceMode = next)
                }
            }
        },
        echGateTimeoutSec = echGateTimeoutSec,
        echGateDohUrl = echGateDohUrl,
        echGateEchB64 = echGateEchB64,
        onSaveGateArgs = { timeoutSec, dohUrl, echB64 ->
            if (dohUrl.isNotBlank() && !dohUrl.startsWith("https://")) {
                coroutineScope.launch { AppToast.warning(getString(Res.string.gate_args_invalid_doh)) }
                return@NetworkSettingsScreen
            }
            if (echB64.isNotBlank() && !isPlausibleEchB64(echB64)) {
                coroutineScope.launch { AppToast.warning(getString(Res.string.gate_args_invalid_b64)) }
                return@NetworkSettingsScreen
            }
            coroutineScope.launch {
                SettingsRepository.update {
                    it.copy(
                        echGateTimeoutSec = timeoutSec.coerceIn(
                            ECH_GATE_TIMEOUT_SEC_MIN,
                            ECH_GATE_TIMEOUT_SEC_MAX,
                        ),
                        echGateDohUrl = dohUrl,
                        echGateEchB64 = echB64,
                    )
                }
                // 网关参数只在启动时收一次：改完必须重启网关才能生效。
                // 与改代理同模式（见 onApplyProxy）；Android/iOS 同走门面，
                // 参数接好的一端自动生效（iOS 尚未接 B4-3b/c，重启对它无害）。
                if (SettingsRepository.useEchGate) {
                    EchGateRuntime.stop()
                    EchGateRuntime.start()
                }
            }
        },
        onSaveProxyRuleHosts = { text ->
            coroutineScope.launch {
                SettingsRepository.update { it.copy(proxyRuleHosts = text) }
                // 这里**故意不调** rebuildNetwork：自定义规则走的是"每请求热读"
                // （select() 每次现解析原文），改完即生效；而 nonProxyHosts 只服务于
                // JVM 全局路径（WebView / CDP），那份 bypass 名单是内置的、不含用户追加项，
                // 重建它也不会让自定义规则生效。B2-3 的验收标准正是"加一条域名并立即生效"。
            }
        },
        onProxyModeChange = { mode ->
            coroutineScope.launch {
                SettingsRepository.update { it.copy(proxyMode = mode) }
                // nonProxyHosts 与全局代理属性都由 rebuildNetwork 写：不重建就会沿用旧口径，
                // 表现为"切了档但 WebView / CDP 仍按老规矩走"。
                HanimeProxySelector.rebuildNetwork()
            }
        },
        forceMode = SettingsRepository.egressForceMode.name,
        onForceModeChange = { name ->
            coroutineScope.launch {
                SettingsRepository.update { it.copy(egressForceMode = name) }
                // 强制项是调度器的最高指令：切完即清健康，让新规矩从干净状态开始。
                RouteRegistry.reset()
            }
        },
        egressEvents = egressEvents,
        egressExportText = egressExportText,
        egressReport = egressReport,
    )

    ConfirmDialog(
        visible = showDomainRestartConfirm,
        title = stringResource(Res.string.attention),
        message = stringResource(Res.string.domain_change_tips).trimIndent(),
        confirmText = stringResource(Res.string.confirm),
        dismissText = stringResource(Res.string.cancel),
        cancelable = false,
        onConfirm = {
            coroutineScope.launch {
                // 走热切换的唯一入口。`selectedBaseUrl` 由 SiteSwitcher 内部按站点身份决定，
                // 这里**不要**再显式写 —— 上游把它当"回程目标"记，直接覆写会让「切换站点」
                // 按钮原地打转（详见 SiteSwitcher.switchTo 的注释）。
                SiteSwitcher.switchTo(
                    domain = pendingDomainValue.ifEmpty { SettingsRepository.domainName },
                    mirror = if (pendingDomainValue.isBlank() ||
                        SiteCatalog.forDomain(pendingDomainValue)?.id == SiteCatalog.forDomain(SettingsRepository.domainName)?.id
                    ) {
                        VideoSiteMirror(pendingUseCustomMirrorSite, pendingCustomMirrorSite, pendingAppendCustomMirrorPath)
                    } else {
                        null
                    },
                    onBeforeRecompose = { showDomainRestartConfirm = false },
                )
            }
        },
        onDismiss = {
            pendingDomainValue = ""
            pendingUseCustomMirrorSite = SettingsRepository.useCustomMirrorSite
            pendingCustomMirrorSite = SettingsRepository.customMirrorSite
            pendingAppendCustomMirrorPath = SettingsRepository.appendCustomMirrorPath
            showDomainRestartConfirm = false
        },
    )

    if (showCustomMirrorValidationError) {
        AlertDialog(
            onDismissRequest = { showCustomMirrorValidationError = false },
            title = { Text(stringResource(Res.string.attention)) },
            text = { Text(stringResource(Res.string.custom_mirror_site_invalid)) },
            confirmButton = {
                TextButton(onClick = { showCustomMirrorValidationError = false }) {
                    Text(stringResource(Res.string.confirm))
                }
            },
        )
    }

    val validationErrors = showCustomHostsValidationError
    if (validationErrors != null) {
        AlertDialog(
            onDismissRequest = { showCustomHostsValidationError = null },
            title = { Text(stringResource(Res.string.attention)) },
            text = { Text(validationErrors.joinToString("\n")) },
            confirmButton = {
                TextButton(onClick = { showCustomHostsValidationError = null }) {
                    Text(stringResource(Res.string.confirm))
                }
            },
        )
    }

    ConfirmDialog(
        visible = showCustomMirrorWarningConfirm,
        title = stringResource(Res.string.attention),
        message = stringResource(Res.string.custom_mirror_site_warning),
        confirmText = stringResource(Res.string.confirm),
        dismissText = stringResource(Res.string.cancel),
        cancelable = false,
        onConfirm = {
            showCustomMirrorWarningConfirm = false
            showDomainRestartConfirm = true
        },
        onDismiss = {
            pendingUseCustomMirrorSite = SettingsRepository.useCustomMirrorSite
            pendingCustomMirrorSite = SettingsRepository.customMirrorSite
            pendingAppendCustomMirrorPath = SettingsRepository.appendCustomMirrorPath
            showCustomMirrorWarningConfirm = false
        },
    )

    ConfirmDialog(
        visible = showDohConflictConfirm,
        title = stringResource(Res.string.attention),
        message = stringResource(Res.string.doh_conflict_message),
        confirmText = stringResource(Res.string.confirm),
        dismissText = stringResource(Res.string.cancel),
        cancelable = false,
        onConfirm = {
            coroutineScope.launch {
                SettingsRepository.update {
                    when (pendingDohConflictTarget) {
                        DohConflictTarget.EnableDoH -> it.copy(useBuiltInHosts = false, useDoH = pendingDohEnabled, dohPreset = pendingDohPreset, dohCustomUrl = pendingDohCustomUrl, dohBootstrapIps = pendingDohBootstrapIps, dohTimeoutSeconds = pendingDohTimeoutSeconds.coerceIn(1, 60))
                        DohConflictTarget.EnableBuiltInHosts -> it.copy(useDoH = false, useBuiltInHosts = true)
                    }
                }
                showDohConflictConfirm = false
            }
        },
        onDismiss = { showDohConflictConfirm = false },
    )

    ConfirmDialog(
        visible = showSocksWarning,
        title = stringResource(Res.string.warning),
        message = stringResource(Res.string.mpv_socks5_warning),
        confirmText = stringResource(Res.string.confirm),
        dismissText = stringResource(Res.string.cancel),
        onConfirm = { showSocksWarning = false },
        onDismiss = { showSocksWarning = false },
    )
}

private fun buildNetworkSettingsUiState(
    domainDefault: String,
    domainAlternative: String,
    direct: String,
    systemProxy: String,
    httpProxyTemplate: String,
    socksProxyTemplate: String,
    nodeLatency: String,
    dohDisabled: String,
    dohConflict: String,
    custom: String,
    echGateStatus: String,
    egressOutlet: String,
    gateRetryable: Boolean,
): NetworkSettingsUiState {
    return NetworkSettingsUiState(
        domainName = SettingsRepository.baseUrl,
        domainDisplay = buildDomainOptions(domainDefault, domainAlternative).firstOrNull { it.second == SettingsRepository.baseUrl }?.first
            ?: SettingsRepository.baseUrl,
        proxySummary = when (SettingsRepository.proxyType) {
            HanimeProxySelector.TYPE_DIRECT -> direct
            HanimeProxySelector.TYPE_SYSTEM -> systemProxy
            HanimeProxySelector.TYPE_HTTP -> httpProxyTemplate
                .replace("%1\$s", SettingsRepository.proxyIp)
                .replace("%2\$d", SettingsRepository.proxyPort.toString())

            HanimeProxySelector.TYPE_SOCKS -> socksProxyTemplate
                .replace("%1\$s", SettingsRepository.proxyIp)
                .replace("%2\$d", SettingsRepository.proxyPort.toString())

            else -> direct
        },
        useBuiltInHosts = SettingsRepository.useBuiltInHosts,
        autoBuiltInHosts = SettingsRepository.autoBuiltInHosts,
        useEchGate = SettingsRepository.useEchGate,
        echGateStatus = echGateStatus,
        egressOutlet = egressOutlet,
        gateRetryable = gateRetryable,
        useCustomMirrorSite = SettingsRepository.useCustomMirrorSite,
        customMirrorSite = SettingsRepository.customMirrorSite,
        appendCustomMirrorPath = SettingsRepository.appendCustomMirrorPath,
        useDoH = SettingsRepository.useDoH,
        dohSummary = buildDohSummary(dohDisabled, dohConflict, custom),
        delaySummary = nodeLatency,
    )
}

private fun normalizeCustomMirrorSite(url: String): String? {
    val trimmed = url.trim().trimEnd('/')
    val uri = SimpleUri(trimmed)
    if (uri.scheme != "https" || uri.host.isNullOrBlank()) return null
    if (uri.query.isNotEmpty() || uri.fragment.isNotEmpty()) return null
    return url.trim()
}

/**
 * P6d-4：本文件对 android.net.Uri 的用法子集（scheme/authority/host/query/fragment）的
 * 纯字符串切片等价实现——宽容解析、字段缺失返回空串/null、不抛异常。
 */
private class SimpleUri(url: String) {
    private val beforeFragment = url.substringBefore('#')
    val fragment: String = url.substringAfter('#', "")
    val query: String = beforeFragment.substringAfter('?', "")
    private val beforeQuery = beforeFragment.substringBefore('?')
    private val schemeCandidate = beforeQuery.substringBefore("://", missingDelimiterValue = "")
    val scheme: String? = schemeCandidate.takeIf { it.isNotEmpty() && it.length < beforeQuery.length }?.lowercase()
    private val afterScheme = if (scheme != null) beforeQuery.substringAfter("://") else beforeQuery
    val authority: String = afterScheme.substringBefore('/')
    val host: String? = authority
        .substringAfterLast('@', authority)
        .substringBefore(':')
        .takeIf { it.isNotBlank() }
        ?.lowercase()
}

private fun testCustomMirrorSite(
    homeUrl: String,
    appendPath: Boolean,
    failedHttpTemplate: String,
    successTemplate: String,
    partialTemplate: String,
    parseFailedTemplate: String,
    failedTemplate: String,
    watchFailedHttpTemplate: String,
    watchFailedTemplate: String,
    loadingText: String,
): String {
    return runCatching {
        val request = Request.Builder().url(homeUrl).get().build()
        ServiceCreator.hClient.newCall(request).execute().use { response ->
            val finalUrl = response.request.url.toString()
            val body = response.body.string()
            if (!response.isSuccessful) {
                return failedHttpTemplate
                    .replace("%1\$d", response.code.toString())
                    .replace("%2\$s", finalUrl)
            }

            val apiBaseUrl = buildCustomMirrorApiBaseUrl(homeUrl, appendPath)
            val watchTestResult = testCustomMirrorWatchUrl(apiBaseUrl, watchFailedHttpTemplate, watchFailedTemplate)
            // P4：homePageVer2 因 composeResources getString 变为 suspend，此处同步桥接
            val parseResult = runBlocking { Parser.homePageVer2(body) }
            when (parseResult) {
                is WebsiteState.Success -> if (watchTestResult == null) {
                    successTemplate
                        .replace("%1\$s", finalUrl)
                        .replace("%2\$s", apiBaseUrl)
                } else {
                    partialTemplate
                        .replace("%1\$s", finalUrl)
                        .replace("%2\$s", apiBaseUrl)
                        .replace("%3\$s", watchTestResult)
                }

                is WebsiteState.Error -> parseFailedTemplate
                    .replace("%1\$s", finalUrl)
                    .replace(
                        "%2\$s",
                        parseResult.throwable.message ?: parseResult.throwable::class.java.simpleName,
                    )

                WebsiteState.Loading -> parseFailedTemplate
                    .replace("%1\$s", finalUrl)
                    .replace("%2\$s", loadingText)
            }
        }
    }.getOrElse { throwable ->
        failedTemplate
            .replace("%1\$s", throwable.message ?: throwable::class.java.simpleName)
    }
}

private fun testCustomMirrorWatchUrl(
    apiBaseUrl: String,
    failedHttpTemplate: String,
    failedTemplate: String,
): String? {
    return runCatching {
        val url = apiBaseUrl + "search"
        val request = Request.Builder().url(url).get().build()
        ServiceCreator.hClient.newCall(request).execute().use { response ->
            if (response.isSuccessful) {
                null
            } else {
                failedHttpTemplate
                    .replace("%1\$d", response.code.toString())
                    .replace("%2\$s", response.request.url.toString())
            }
        }
    }.getOrElse { throwable ->
        failedTemplate
            .replace("%1\$s", throwable.message ?: throwable::class.java.simpleName)
    }
}

private fun buildCustomMirrorApiBaseUrl(homeUrl: String, appendPath: Boolean): String {
    val url = if (appendPath) homeUrl else {
        val uri = SimpleUri(homeUrl)
        "${uri.scheme}://${uri.authority}"
    }
    return if (url.endsWith('/')) url else "$url/"
}

private fun buildDohSummary(dohDisabled: String, dohConflict: String, custom: String): String {
    if (!SettingsRepository.useDoH) return dohDisabled
    if (SettingsRepository.useBuiltInHosts) return dohConflict
    val core = if (SettingsRepository.dohPreset == "custom") {
        SettingsRepository.dohCustomUrl.ifBlank { custom }
    } else {
        DohConfig.selectedPreset().title
    }
    val bootstrap = DohConfig.bootstrapIps().takeIf { it.isNotEmpty() }?.joinToString()
    return if (bootstrap != null) "$core\nBootstrap: $bootstrap" else core
}
