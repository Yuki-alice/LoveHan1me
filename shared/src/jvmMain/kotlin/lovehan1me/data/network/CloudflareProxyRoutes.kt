package lovehan1me.data.network

import java.net.Proxy
import java.util.UUID
import okhttp3.HttpUrl

/** Short-lived, process-local references for the actual connection route of a challenge. */
internal object CloudflareProxyRoutes {
    private data class Route(val origin: HttpUrl, val proxy: Proxy)

    private val routes = LinkedHashMap<String, Route>(64, 0.75f, true)

    @Synchronized
    fun record(url: HttpUrl, proxy: Proxy): String {
        val route = Route(url.origin(), proxy)
        val key = routes.entries.firstOrNull { it.value == route }?.key ?: UUID.randomUUID().toString()
        routes[key] = route
        if (routes.size > 64) routes.remove(routes.keys.first())
        return key
    }

    @Synchronized
    fun resolve(key: String?, url: HttpUrl): Proxy? =
        routes[key]?.takeIf { it.origin == url.origin() }?.proxy

    private fun HttpUrl.origin(): HttpUrl = newBuilder().encodedPath("/").query(null).fragment(null).username("").password("").build()
}
