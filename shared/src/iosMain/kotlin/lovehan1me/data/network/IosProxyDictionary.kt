package lovehan1me.data.network

// CFNetwork expects the values of its exported constants. The C symbols themselves
// are unavailable to Kotlin on iOS.
internal fun proxyDictionaryFor(type: Int, ip: String, port: Int): Map<Any?, Any?>? {
    val dict: Map<Any?, Any?> = when (type) {
        HProxyTypes.TYPE_DIRECT -> return emptyMap()
        HProxyTypes.TYPE_SYSTEM -> return null
        HProxyTypes.TYPE_HTTP -> {
            if (ip.isBlank() || port !in 1..65535) return null
            mapOf(
                "HTTPEnable" to 1,
                "HTTPProxy" to ip,
                "HTTPPort" to port,
                "HTTPSEnable" to 1,
                "HTTPSProxy" to ip,
                "HTTPSPort" to port,
            )
        }
        HProxyTypes.TYPE_SOCKS -> {
            if (ip.isBlank() || port !in 1..65535) return null
            mapOf(
                "SOCKSEnable" to 1,
                "SOCKSProxy" to ip,
                "SOCKSPort" to port,
            )
        }
        else -> return null
    }
    // 例外表恒置：网关回环（改写后的 127.0.0.1:port）与本地调试地址绕开用户代理。
    // Direct 档（空字典）本就没有代理可绕，保持纯空 —— "关闭代理"语义最直白。
    return dict + ("ExceptionsList" to listOf("127.0.0.1", "localhost"))
}
