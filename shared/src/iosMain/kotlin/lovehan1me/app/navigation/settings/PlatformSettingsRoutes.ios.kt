package lovehan1me.app.navigation.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lovehan1me.Res
import lovehan1me.alternative
import lovehan1me.attention
import lovehan1me.auto_mirror_guard
import lovehan1me.auto_mirror_guard_always
import lovehan1me.auto_mirror_guard_require_clearance
import lovehan1me.cancel
import lovehan1me.confirm
import lovehan1me.copy_to_clipboard
import lovehan1me.custom_mirror_site
import lovehan1me.custom_mirror_site_hint
import lovehan1me.custom_mirror_site_invalid
import lovehan1me.custom_mirror_site_warning
import lovehan1me.default_
import lovehan1me.direct
import lovehan1me.domain_change_tips
import lovehan1me.domain_name
import lovehan1me.egress_diagnostics_empty
import lovehan1me.egress_ech_acceptance
import lovehan1me.egress_outlet_mixed
import lovehan1me.egress_outlet_none
import lovehan1me.egress_outlet_title
import lovehan1me.egress_outlet_via_default
import lovehan1me.egress_outlet_via_gate
import lovehan1me.ic_dns
import lovehan1me.ic_domain
import lovehan1me.ic_router
import lovehan1me.ic_vpn
import lovehan1me.invalid_ip_or_port
import lovehan1me.network_dns
import lovehan1me.network_ios_dns_note
import lovehan1me.network_ios_proxy_note
import lovehan1me.network_open_diagnostics
import lovehan1me.proxy
import lovehan1me.system_proxy
import lovehan1me.core.domain.model.AutoMirrorGuard
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.VideoSiteMirror
import lovehan1me.core.platform.currentEpochMillis
import lovehan1me.core.platform.rebuildSystemProxy
import lovehan1me.core.util.AppToast
import lovehan1me.core.util.rememberCopyTextToClipboard
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.egress.EgressOutletTexts
import lovehan1me.data.network.egress.detail
import lovehan1me.data.network.egress.egressOutlet
import lovehan1me.data.network.egress.formatLine
import lovehan1me.data.network.egress.recentEgressExport
import lovehan1me.data.network.egress.recentEgressRows
import lovehan1me.data.network.egress.title
import lovehan1me.feature.settings.CustomMirrorSiteDialog
import lovehan1me.feature.settings.EgressDiagnosticsDialog
import lovehan1me.feature.settings.EgressEventUi
import lovehan1me.feature.settings.NetworkChoiceDialog
import lovehan1me.feature.settings.NetworkSettingsPage
import lovehan1me.feature.settings.ProxyDialog
import lovehan1me.site.SiteCatalog
import lovehan1me.site.SiteSwitcher
import lovehan1me.ui.component.ConfirmDialog
import lovehan1me.ui.component.SettingInfoItem
import lovehan1me.ui.component.SettingNavigationItem
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

private const val REFRESH_TICK_MS = 2_000L

@Composable
actual fun NetworkSettingsRouteScreen(embedded: Boolean) {
    val scope = rememberCoroutineScope()
    val settings by SettingsRepository.settings.collectAsStateWithLifecycle()
    val copyToClipboard = rememberCopyTextToClipboard()

    // 与 jvm 侧同款 2s 刷新：三态、事件、导出文本都靠它活起来。
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(REFRESH_TICK_MS)
            tick++
        }
    }

    val rows = remember(tick) { recentEgressRows(50) }
    val exportText = remember(tick) { recentEgressExport(50) }
    val outletTexts = EgressOutletTexts(
        viaGate = stringResource(Res.string.egress_outlet_via_gate),
        viaDefault = stringResource(Res.string.egress_outlet_via_default),
        mixed = stringResource(Res.string.egress_outlet_mixed),
        none = stringResource(Res.string.egress_outlet_none),
        acceptance = stringResource(Res.string.egress_ech_acceptance),
    )
    val outletLine = remember(tick, outletTexts) { egressOutlet(currentEpochMillis()).formatLine(outletTexts) }
    // B4-4：与 jvm 同源的诊断结论层（四步判定 + 结论全在 commonMain，iOS 只取本地化模板）。
    var dialog by rememberSaveable { mutableStateOf<IosNetworkDialog?>(null) }
    var pendingSite by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingMirrorEnabled by rememberSaveable { mutableStateOf(false) }
    var pendingMirrorUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingMirrorAppendPath by rememberSaveable { mutableStateOf(false) }

    val proxySummary = when (settings.proxyType) {
        ProxyType.Direct -> stringResource(Res.string.direct)
        ProxyType.System -> stringResource(Res.string.system_proxy)
        ProxyType.Http -> "HTTP ${settings.proxyIp}:${settings.proxyPort}"
        ProxyType.Socks -> "SOCKS ${settings.proxyIp}:${settings.proxyPort}"
    }
    val proxyNote = stringResource(Res.string.network_ios_proxy_note)
    val siteOptions = buildDomainOptions(
        stringResource(Res.string.default_),
        stringResource(Res.string.alternative),
    )
    val siteSummary = siteOptions.firstOrNull { it.second == settings.domainName }?.first
        ?: settings.domainName
    val mirrorSummary = settings.customMirrorSite.takeIf { settings.useCustomMirrorSite && it.isNotBlank() }
    val guardLabel = when (settings.autoMirrorGuard) {
        AutoMirrorGuard.RequireClearance -> stringResource(Res.string.auto_mirror_guard_require_clearance)
        AutoMirrorGuard.Always -> stringResource(Res.string.auto_mirror_guard_always)
    }
    when (dialog) {
        IosNetworkDialog.Proxy -> ProxyDialog(
            initialType = settings.proxyType.id,
            initialIp = settings.proxyIp,
            initialPort = settings.proxyPort,
            onDismiss = { dialog = null },
            onConfirm = { typeId, address, port ->
                val type = ProxyType.fromId(typeId)
                val ip = address.trim()
                if ((type == ProxyType.Http || type == ProxyType.Socks) && (ip.isBlank() || port !in 1..65535)) {
                    scope.launch { AppToast.warning(getString(Res.string.invalid_ip_or_port)) }
                    return@ProxyDialog
                }
                dialog = null
                scope.launch {
                    SettingsRepository.update { it.copy(proxyType = type, proxyIp = ip, proxyPort = port) }
                    rebuildSystemProxy()
                }
            },
        )

        IosNetworkDialog.Site -> NetworkChoiceDialog(
            title = stringResource(Res.string.domain_name),
            selectedValue = SettingsRepository.baseUrl,
            options = siteOptions,
            onDismiss = { dialog = null },
            onSelect = { domain ->
                val currentDomain = settings.domainName
                dialog = null
                if (domain != SettingsRepository.baseUrl) {
                    pendingSite = domain
                    pendingMirrorUrl = null
                    if (SiteCatalog.forDomain(domain)?.id == SiteCatalog.forDomain(currentDomain)?.id) {
                        pendingMirrorEnabled = false
                        pendingMirrorUrl = settings.customMirrorSite
                        pendingMirrorAppendPath = settings.appendCustomMirrorPath
                    }
                }
            },
        )

        IosNetworkDialog.Mirror -> CustomMirrorSiteDialog(
            enabled = settings.useCustomMirrorSite,
            currentUrl = settings.customMirrorSite,
            appendPath = settings.appendCustomMirrorPath,
            testResult = null,
            isTesting = false,
            onDismiss = { dialog = null },
            onConfirm = { enabled, address, appendPath ->
                val mirror = normalizeCustomMirrorSite(address)
                if (enabled && mirror == null) {
                    scope.launch { AppToast.warning(getString(Res.string.custom_mirror_site_invalid)) }
                    return@CustomMirrorSiteDialog
                }
                dialog = null
                if (enabled != settings.useCustomMirrorSite || mirror.orEmpty() != settings.customMirrorSite ||
                    appendPath != settings.appendCustomMirrorPath
                ) {
                    pendingSite = settings.domainName
                    pendingMirrorEnabled = enabled
                    pendingMirrorUrl = mirror.orEmpty()
                    pendingMirrorAppendPath = appendPath
                }
            },
        )

        IosNetworkDialog.Guard -> NetworkChoiceDialog(
            title = stringResource(Res.string.auto_mirror_guard),
            selectedValue = settings.autoMirrorGuard.name,
            options = listOf(
                stringResource(Res.string.auto_mirror_guard_require_clearance) to AutoMirrorGuard.RequireClearance.name,
                stringResource(Res.string.auto_mirror_guard_always) to AutoMirrorGuard.Always.name,
            ),
            onDismiss = { dialog = null },
            onSelect = { value ->
                dialog = null
                val guard = AutoMirrorGuard.entries.firstOrNull { it.name == value } ?: return@NetworkChoiceDialog
                scope.launch { SettingsRepository.update { it.copy(autoMirrorGuard = guard) } }
            },
        )

        IosNetworkDialog.Diagnostics -> EgressDiagnosticsDialog(
            events = rows.map { EgressEventUi(it.title(), it.detail()) },
            report = "",
            onCopy = {
                copyToClipboard(exportText)
                scope.launch { AppToast.success(getString(Res.string.copy_to_clipboard)) }
            },
            onDismiss = { dialog = null },
            actions = {
                if (outletLine.isNotBlank()) {
                    SettingInfoItem(title = stringResource(Res.string.egress_outlet_title), summary = outletLine)
                }
            },
        )

        null -> Unit
    }

    val target = pendingSite
    if (target != null) {
        ConfirmDialog(
            visible = true,
            title = stringResource(Res.string.attention),
            message = stringResource(
                if (pendingMirrorUrl != null && pendingMirrorEnabled) {
                    Res.string.custom_mirror_site_warning
                } else {
                    Res.string.domain_change_tips
                },
            ).trimIndent(),
            confirmText = stringResource(Res.string.confirm),
            dismissText = stringResource(Res.string.cancel),
            onConfirm = {
                val mirror = pendingMirrorUrl?.let {
                    VideoSiteMirror(pendingMirrorEnabled, it, pendingMirrorAppendPath)
                }
                scope.launch { SiteSwitcher.switchTo(target, mirror) { pendingSite = null } }
            },
            onDismiss = { pendingSite = null },
        )
    }

    NetworkSettingsPage(
        embedded = embedded,
        supportsEch = false,
        siteAndProxy = {
            SettingNavigationItem(
                title = stringResource(Res.string.domain_name),
                valueText = siteSummary,
                iconRes = Res.drawable.ic_domain,
                onClick = { dialog = IosNetworkDialog.Site },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.custom_mirror_site),
                summary = mirrorSummary ?: stringResource(Res.string.custom_mirror_site_hint),
                iconRes = Res.drawable.ic_domain,
                onClick = { dialog = IosNetworkDialog.Mirror },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.proxy),
                summary = "$proxySummary\n$proxyNote",
                iconRes = Res.drawable.ic_vpn,
                onClick = { dialog = IosNetworkDialog.Proxy },
            )
        },
        dnsAndEch = {
            SettingInfoItem(
                title = stringResource(Res.string.network_dns),
                summary = stringResource(Res.string.network_ios_dns_note),
                iconRes = Res.drawable.ic_dns,
            )
        },
        diagnostics = {
            SettingNavigationItem(
                title = stringResource(Res.string.network_open_diagnostics),
                summary = outletLine.ifBlank { stringResource(Res.string.egress_diagnostics_empty) },
                iconRes = Res.drawable.ic_router,
                onClick = { dialog = IosNetworkDialog.Diagnostics },
            )
            SettingNavigationItem(
                title = stringResource(Res.string.auto_mirror_guard),
                summary = guardLabel,
                onClick = { dialog = IosNetworkDialog.Guard },
            )
        },
    )
}

private enum class IosNetworkDialog {
    Proxy,
    Site,
    Mirror,
    Guard,
    Diagnostics,
}
