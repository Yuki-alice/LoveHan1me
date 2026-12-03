package lovehan1me.feature.player

import okhttp3.Call

interface AndroidPlayerNetworkConfig : PlayerNetworkConfig {
    val mediaHttpClient: Call.Factory
}
