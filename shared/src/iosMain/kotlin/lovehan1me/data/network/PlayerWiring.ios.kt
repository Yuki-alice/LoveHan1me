package lovehan1me.data.network

import lovehan1me.core.constant.USER_AGENT
import lovehan1me.feature.player.PlayerNetworkConfig

actual fun defaultPlayerNetworkConfig(): PlayerNetworkConfig = object : PlayerNetworkConfig {
    override val userAgent: String = USER_AGENT
    override fun proxyUrlFor(mediaUri: String): String? = null
}
