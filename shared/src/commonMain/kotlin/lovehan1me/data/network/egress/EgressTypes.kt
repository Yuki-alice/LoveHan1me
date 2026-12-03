package lovehan1me.data.network.egress

import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.HProxyTypes

sealed interface ProxyState {
    /** 没有可用代理。 */
    data object None : ProxyState

    /** 手填的 HTTP / SOCKS 代理。 */
    data class Explicit(val host: String, val port: Int, val socks: Boolean) : ProxyState

    /** 系统代理可解析（出口由系统决定，应用侧拿不到具体地址）。 */
    data object SystemResolved : ProxyState
}

val ProxyState.isUsable: Boolean get() = this !is ProxyState.None

/** 当前平台能否解析出系统代理。iOS 侧应用拿不到，恒 false。 */
expect fun platformSystemProxyUsable(): Boolean

/** 从设置与运行时状态构造一份快照。这是本包唯一的"不纯"处，刻意做得很薄。 */
fun currentProxyState(): ProxyState {
    val type = runCatching { SettingsRepository.proxyType }.getOrNull() ?: return ProxyState.None
    val ip = runCatching { SettingsRepository.proxyIp }.getOrNull().orEmpty()
    val port = runCatching { SettingsRepository.proxyPort }.getOrNull() ?: -1
    val configured = ip.isNotBlank() && port in 1..65535
    return when (type) {
        HProxyTypes.TYPE_HTTP -> if (configured) ProxyState.Explicit(ip, port, socks = false) else ProxyState.None
        HProxyTypes.TYPE_SOCKS -> if (configured) ProxyState.Explicit(ip, port, socks = true) else ProxyState.None
        // System 档无法在公共层判定，交给平台；解析不出来就等于"没有可用代理"。
        HProxyTypes.TYPE_SYSTEM -> if (platformSystemProxyUsable()) ProxyState.SystemResolved else ProxyState.None
        else -> ProxyState.None
    }
}
