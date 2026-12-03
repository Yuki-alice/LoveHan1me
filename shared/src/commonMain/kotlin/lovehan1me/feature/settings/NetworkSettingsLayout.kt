package lovehan1me.feature.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import lovehan1me.Res
import lovehan1me.builtin_dns
import lovehan1me.egress_close
import lovehan1me.egress_follow_global
import lovehan1me.egress_force_mode
import lovehan1me.egress_per_domain_cdn
import lovehan1me.egress_per_domain_getchu
import lovehan1me.egress_per_domain_hanime
import lovehan1me.egress_per_domain_thirdparty
import lovehan1me.network
import lovehan1me.network_diag_section
import lovehan1me.network_dns
import lovehan1me.network_dns_and_ech
import lovehan1me.data.network.egress.DomainClass
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.ui.component.HapticTextButton
import lovehan1me.ui.component.SettingNavigationItem
import lovehan1me.ui.component.SettingsSectionTitle
import lovehan1me.ui.component.SettingsSegmentedGroup
import lovehan1me.ui.component.lazy.LazyColumn
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun NetworkSettingsPage(
    embedded: Boolean,
    siteAndProxy: @Composable () -> Unit,
    hosts: (@Composable () -> Unit)? = null,
    dnsAndEch: @Composable () -> Unit,
    diagnostics: @Composable () -> Unit,
    supportsEch: Boolean = true,
) {
    val sections: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            if (embedded) SettingsSectionTitle(titleRes = Res.string.network)
            SettingsSegmentedGroup { siteAndProxy() }
            if (hosts != null) {
                SettingsSectionTitle(titleRes = Res.string.builtin_dns)
                SettingsSegmentedGroup { hosts() }
            }
            SettingsSectionTitle(titleRes = if (supportsEch) Res.string.network_dns_and_ech else Res.string.network_dns)
            SettingsSegmentedGroup { dnsAndEch() }
            SettingsSectionTitle(titleRes = Res.string.network_diag_section)
            SettingsSegmentedGroup { diagnostics() }
        }
    }
    if (embedded) {
        sections()
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            enableItemAnimation = false,
            contentPadding = PaddingValues(vertical = 8.dp),
        ) {
            item { sections() }
        }
    }
}

@Composable
internal fun NetworkSettingsMenuDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                SettingsSegmentedGroup { content() }
            }
        },
        confirmButton = {
            HapticTextButton(onClick = onDismiss) { Text(stringResource(Res.string.egress_close)) }
        },
    )
}

@Composable
internal fun NetworkForceModeDialog(
    forceMode: ForceMode,
    onDismiss: () -> Unit,
    onSelect: (ForceMode) -> Unit,
) {
    NetworkChoiceDialog(
        title = stringResource(Res.string.egress_force_mode),
        selectedValue = forceMode.name,
        options = ForceMode.entries.filter { it != ForceMode.ForceGate }.map { forceModeDisplayName(it) to it.name },
        onDismiss = onDismiss,
        onSelect = { onSelect(ForceMode.fromName(it)) },
    )
}

internal fun networkDomainLabel(domain: DomainClass) = when (domain) {
    DomainClass.Hanime -> Res.string.egress_per_domain_hanime
    DomainClass.Getchu -> Res.string.egress_per_domain_getchu
    DomainClass.CdnMedia -> Res.string.egress_per_domain_cdn
    DomainClass.ThirdParty -> Res.string.egress_per_domain_thirdparty
}

@Composable
internal fun NetworkDomainRuleItems(
    forceMode: ForceMode,
    overrides: Map<DomainClass, ForceMode>,
    onSelect: (DomainClass) -> Unit,
) {
    DomainClass.entries.forEach { domain ->
        SettingNavigationItem(
            title = stringResource(networkDomainLabel(domain)),
            summary = overrides[domain]?.let { forceModeDisplayName(it) }
                ?: stringResource(Res.string.egress_follow_global, forceModeDisplayName(forceMode)),
            onClick = { onSelect(domain) },
        )
    }
}

@Composable
internal fun NetworkDomainRuleDialog(
    domain: DomainClass,
    forceMode: ForceMode,
    override: ForceMode?,
    onDismiss: () -> Unit,
    onSelect: (ForceMode?) -> Unit,
) {
    val followGlobal = "Global"
    NetworkChoiceDialog(
        title = stringResource(networkDomainLabel(domain)),
        selectedValue = override?.name ?: followGlobal,
        options = listOf(
            stringResource(Res.string.egress_follow_global, forceModeDisplayName(forceMode)) to followGlobal,
        ) + ForceMode.entries.filter { it != ForceMode.ForceGate }.map { forceModeDisplayName(it) to it.name },
        onDismiss = onDismiss,
        onSelect = { value -> onSelect(ForceMode.entries.firstOrNull { it.name == value }) },
    )
}
