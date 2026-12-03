package lovehan1me.data.network

import lovehan1me.core.util.LogUtil
import lovehan1me.data.network.egress.EgressPurpose
import java.net.InetSocketAddress
import java.net.ProxySelector
import java.net.URI

/** Resolves an HTTP proxy for the current mpv request. FFmpeg accepts HTTP CONNECT here. */
internal fun resolveMediaProxyUrl(mediaUri: String, forceProxy: Boolean = false): String? {
    val uri = runCatching { URI(mediaUri) }.getOrNull() ?: return null
    val selected = runCatching {
        val selector = HanimeProxySelector.SHARED
        if (forceProxy) selector.configuredProxies(uri).filter { it.type() != java.net.Proxy.Type.DIRECT }
        else selector.forPurpose(EgressPurpose.Video).select(uri)
    }.recoverCatching {
        if (forceProxy) emptyList() else ProxySelector.getDefault()?.select(uri).orEmpty()
    }.getOrNull()
    val proxy = selected?.firstOrNull() ?: return null
    return when (proxy.type()) {
        java.net.Proxy.Type.HTTP -> (proxy.address() as? InetSocketAddress)
            ?.let { URI("http", null, it.hostString, it.port, null, null, null).toASCIIString() }

        java.net.Proxy.Type.SOCKS -> {
            LogUtil.w("DesktopMpv", "当前是 SOCKS 代理：mpv/ffmpeg 无法透传（只支持 HTTP 代理）")
            null
        }

        else -> null
    }
}
