package lovehan1me.data.network

import coil3.network.NetworkClient
import coil3.network.NetworkFetcher
import coil3.network.NetworkRequest
import coil3.network.NetworkResponse
import coil3.network.ktor3.asNetworkClient
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.darwin.Darwin
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import lovehan1me.core.util.PlatformLock
import lovehan1me.core.util.withLock
import lovehan1me.data.SettingsRepository
import platform.Foundation.NSURLSessionConfiguration

/** Darwin HTTP transport for site, media and third-party clients. */
internal fun createIosTransport(
    useAppProxy: Boolean = true,
    withCookies: Boolean = true,
    requestTimeoutMillis: Long? = null,
    connectTimeoutMillis: Long? = null,
    socketTimeoutMillis: Long? = null,
    retry: Boolean = false,
    sessionConfiguration: (NSURLSessionConfiguration.() -> Unit)? = null,
    proxyDictionary: Map<Any?, Any?>? = if (useAppProxy) currentIosProxyDictionary() else null,
    configure: HttpClientConfig<*>.() -> Unit = {},
): HttpClient = HttpClient(Darwin) {
    engine {
        configureSession {
            if (proxyDictionary != null) connectionProxyDictionary = proxyDictionary
            sessionConfiguration?.invoke(this)
            if (!withCookies) HTTPShouldSetCookies = false
        }
    }
    if (withCookies) install(IosSiteCookies)
    if (requestTimeoutMillis != null || connectTimeoutMillis != null || socketTimeoutMillis != null) {
        install(HttpTimeout) {
            this.requestTimeoutMillis = requestTimeoutMillis
            this.connectTimeoutMillis = connectTimeoutMillis
            this.socketTimeoutMillis = socketTimeoutMillis
        }
    }
    if (retry) {
        install(HttpRequestRetry) {
            // Only retry transport exceptions for read requests.
            noRetry()
            retryOnExceptionIf(maxRetries = 2) { request, cause ->
                shouldRetryDarwinFailure(request.method, cause)
            }
            constantDelay(300, 1_000, true)
        }
    }
    configure()
}

private fun currentIosProxyDictionary(): Map<Any?, Any?>? = runCatching {
    val settings = SettingsRepository.current
    proxyDictionaryFor(settings.proxyType.id, settings.proxyIp, settings.proxyPort)
}.getOrNull()

/** Reuses a session while its proxy configuration matches. Retired sessions drain active requests. */
internal class IosProxyClient(
    private val create: (Map<Any?, Any?>?) -> HttpClient,
) {
    private class Session(val proxy: Map<Any?, Any?>?, val client: HttpClient) {
        var users = 0
    }

    private val lock = PlatformLock()
    private var current: Session? = null

    suspend fun <T> withClient(request: suspend (HttpClient) -> T): T {
        val session = lock.withLock {
            val proxy = currentIosProxyDictionary()
            val previous = current
            val next = if (previous != null && previous.proxy == proxy) previous else {
                Session(proxy, create(proxy)).also {
                    current = it
                    if (previous != null && previous.users == 0) previous.client.close()
                }
            }
            next.users++
            next
        }
        try {
            return request(session.client)
        } finally {
            lock.withLock {
                session.users--
                if (session !== current && session.users == 0) session.client.close()
            }
        }
    }
}

internal fun IosProxyClient.imageFetcherFactory(): NetworkFetcher.Factory = NetworkFetcher.Factory(
    networkClient = {
        object : NetworkClient {
            override suspend fun <T> executeRequest(
                request: NetworkRequest,
                block: suspend (NetworkResponse) -> T,
            ): T = withClient { it.asNetworkClient().executeRequest(request, block) }
        }
    },
)
