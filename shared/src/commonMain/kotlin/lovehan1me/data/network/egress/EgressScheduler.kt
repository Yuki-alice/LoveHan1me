package lovehan1me.data.network.egress

import lovehan1me.data.SettingsRepository

fun currentForceMode(): ForceMode =
    runCatching { SettingsRepository.egressForceMode }.getOrDefault(ForceMode.Auto).forCurrentTransport()

/**
 * 每域生效的强制模式（B4-2/F14，§6.2「显式覆盖默认」）：每域覆盖 > 全局 [currentForceMode]。
 * 设置未就绪一律回 Auto（判定永远不能成为请求失败的原因）。
 */
fun currentForceMode(domain: DomainClass): ForceMode =
    (runCatching { SettingsRepository.perDomainForceMode[domain] }.getOrNull() ?: currentForceMode())
        .forCurrentTransport()

internal fun ForceMode.forCurrentTransport(): ForceMode =
    if (this == ForceMode.ForceGate) ForceMode.Auto else this
