package lovehan1me.data.network

import lovehan1me.feature.player.AndroidPlayerNetworkConfig
import lovehan1me.feature.player.PlayerNetworkConfig

actual fun defaultPlayerNetworkConfig(): PlayerNetworkConfig = object : AndroidPlayerNetworkConfig {
    override val userAgent: String = currentHttpUserAgent()
    override val mediaHttpClient get() = ServiceCreator.mediaClient
    override fun proxyUrlFor(mediaUri: String): String? = null
}
