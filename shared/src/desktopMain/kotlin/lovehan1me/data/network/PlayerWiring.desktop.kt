package lovehan1me.data.network

import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.NoRouteException
import lovehan1me.data.network.egress.classifyDomain
import lovehan1me.data.network.egress.currentForceMode
import lovehan1me.feature.player.PlayerNetworkConfig

actual fun defaultPlayerNetworkConfig(): PlayerNetworkConfig = object : PlayerNetworkConfig {
    override val userAgent: String = currentHttpUserAgent()

    override fun proxyUrlFor(mediaUri: String): String? {
        val domain = classifyDomain(mediaUri, EgressPurpose.Video)
        val force = currentForceMode(domain)
        if (force == ForceMode.ForceDirect) return null
        val proxy = resolveMediaProxyUrl(mediaUri, force == ForceMode.ForceProxy)
        if (force == ForceMode.ForceProxy && proxy == null) {
            throw NoRouteException(domain, "Desktop playback requires an HTTP proxy in forced proxy mode")
        }
        return proxy
    }
}
