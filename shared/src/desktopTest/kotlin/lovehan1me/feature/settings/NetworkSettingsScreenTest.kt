package lovehan1me.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.runBlocking
import lovehan1me.Res
import lovehan1me.proxy
import lovehan1me.egress_force_mode
import lovehan1me.auto_built_in_hosts
import lovehan1me.confirm
import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.HProxyTypes
import lovehan1me.data.network.egress.DomainClass
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.egress_force_direct
import lovehan1me.egress_force_gate
import lovehan1me.egress_force_proxy
import lovehan1me.egress_per_domain_cdn
import lovehan1me.feature.video.InMemorySettingsStore
import lovehan1me.network_route_rules
import lovehan1me.proxy_mode
import lovehan1me.proxy_mode_rules
import lovehan1me.use_doh
import lovehan1me.ui.preview.HanimePreviewTheme
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class NetworkSettingsScreenTest {
    @BeforeTest
    fun installSettings() {
        SettingsRepository.installIfAbsent(InMemorySettingsStore())
    }

    @Test
    fun routingDialogsPassStoredValuesToTheirCallbacks() = runComposeUiTest {
        var forceMode: String? = null
        var proxyMode: ProxyMode? = null
        var domainRule: Pair<DomainClass, ForceMode?>? = null
        setContent {
            TestNetworkSettings(
                onForceModeChange = { forceMode = it },
                onProxyModeChange = { proxyMode = it },
                onDomainRuleChange = { domain, mode -> domainRule = domain to mode },
            )
        }

        onNodeWithText(label(Res.string.egress_per_domain_cdn)).assertDoesNotExist()
        onNodeWithText(label(Res.string.network_route_rules)).performScrollTo().performClick()
        onNodeWithText(label(Res.string.egress_force_mode)).performClick()
        onNodeWithText(label(Res.string.egress_force_direct)).performClick()
        runOnIdle { assertEquals(ForceMode.ForceDirect.name, forceMode) }

        onNodeWithText(label(Res.string.proxy_mode)).performClick()
        onNodeWithText(label(Res.string.proxy_mode_rules)).performClick()
        runOnIdle { assertEquals(ProxyMode.Rules, proxyMode) }

        onNodeWithText(label(Res.string.egress_per_domain_cdn)).performScrollTo().assertIsDisplayed().performClick()
        onNodeWithText(label(Res.string.egress_force_gate)).assertDoesNotExist()
        onNodeWithText(label(Res.string.egress_force_proxy)).performClick()
        runOnIdle { assertEquals(DomainClass.CdnMedia to ForceMode.ForceProxy, domainRule) }
    }

    @Test
    fun hostsSwitchIsDirectlyAccessible() = runComposeUiTest {
        var automaticHosts: Boolean? = null
        setContent {
            TestNetworkSettings(onAutoHostsChange = { automaticHosts = it })
        }

        onNodeWithText(label(Res.string.auto_built_in_hosts)).assertIsDisplayed().performClick()
        runOnIdle { assertEquals(true, automaticHosts) }
    }

    @Test
    fun proxyRowOpensTheEditorWithTheCurrentAddress() = runComposeUiTest {
        var saved: Triple<Int, String, Int>? = null
        setContent { TestNetworkSettings(onApplyProxy = { type, ip, port -> saved = Triple(type, ip, port) }) }

        onNodeWithText(label(Res.string.proxy)).assertIsDisplayed().performClick()
        onNodeWithText("127.0.0.1").assertIsDisplayed()
        onNodeWithText("8080").assertIsDisplayed()
        onNodeWithText(label(Res.string.confirm)).performClick()
        runOnIdle { assertEquals(Triple(HProxyTypes.TYPE_HTTP, "127.0.0.1", 8080), saved) }
    }

    @Test
    fun disablingDnsKeepsTheConfiguredResolverAndParameters() = runComposeUiTest {
        var saved: List<Any>? = null
        setContent {
            TestNetworkSettings(
                dohEnabled = true,
                onSaveDns = { enabled, preset, url, bootstrap, timeout ->
                    saved = listOf(enabled, preset, url, bootstrap, timeout)
                },
            )
        }

        onNodeWithText(label(Res.string.use_doh)).performScrollTo().performClick()
        onNode(hasAnyAncestor(isDialog()) and hasText(label(Res.string.use_doh))).performClick()
        onNodeWithText(label(Res.string.confirm)).performClick()
        runOnIdle {
            assertEquals(listOf(false, "custom", "https://dns.example.test/query", "192.0.2.1", 12), saved)
        }
    }

    private fun label(resource: StringResource): String = runBlocking { getString(resource) }

    @Composable
    private fun TestNetworkSettings(
        onForceModeChange: (String) -> Unit = {},
        onProxyModeChange: (ProxyMode) -> Unit = {},
        onDomainRuleChange: (DomainClass, ForceMode?) -> Unit = { _, _ -> },
        onAutoHostsChange: (Boolean) -> Unit = {},
        onApplyProxy: (Int, String, Int) -> Unit = { _, _, _ -> },
        dohEnabled: Boolean = false,
        onSaveDns: (Boolean, String, String, String, Int) -> Unit = { _, _, _, _, _ -> },
    ) {
        HanimePreviewTheme {
            NetworkSettingsScreen(
                state = NetworkSettingsUiState(
                    domainName = "https://example.test/",
                    domainDisplay = "example.test",
                    proxySummary = "HTTP 127.0.0.1:8080",
                    useBuiltInHosts = false,
                    autoBuiltInHosts = false,
                    useEchGate = true,
                    useCustomMirrorSite = false,
                    customMirrorSite = "",
                    appendCustomMirrorPath = false,
                    useDoH = dohEnabled,
                    dohSummary = "",
                    delaySummary = "",
                ),
                domainOptions = listOf("example.test" to "https://example.test/"),
                currentHost = "example.test",
                delayResults = emptyList(),
                isDelayTesting = false,
                proxyType = HProxyTypes.TYPE_HTTP,
                proxyIp = "127.0.0.1",
                proxyPort = 8080,
                dohEnabled = dohEnabled,
                dohPreset = "custom",
                dohCustomUrl = "https://dns.example.test/query",
                dohBootstrapIps = "192.0.2.1",
                dohTimeoutSeconds = 12,
                dohTestResults = emptyList(),
                isDohTesting = false,
                useCustomMirrorSite = false,
                customMirrorSite = "",
                appendCustomMirrorPath = false,
                customMirrorTestResult = null,
                isCustomMirrorTesting = false,
                onDomainChange = {},
                onSaveCustomMirrorSite = { _, _, _ -> },
                onTestCustomMirrorSite = { _, _ -> },
                onUseBuiltInHostsChange = {},
                onAutoBuiltInHostsChange = onAutoHostsChange,
                onUseEchGateChange = {},
                onSaveCustomHosts = {},
                onImportHosts = {},
                onExportNetworkConfig = {},
                onSaveDohSettings = onSaveDns,
                onOpenDelayTest = {},
                customHostsData = "",
                onOpenDohTest = {},
                onDismissDelayTest = {},
                onDismissDohTest = {},
                onApplyProxy = onApplyProxy,
                onForceModeChange = onForceModeChange,
                onProxyModeChange = onProxyModeChange,
                onPerDomainForceModeChange = onDomainRuleChange,
            )
        }
    }
}
