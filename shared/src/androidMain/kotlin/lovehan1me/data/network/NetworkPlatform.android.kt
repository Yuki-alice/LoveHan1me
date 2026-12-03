package lovehan1me.data.network

import android.net.http.X509TrustManagerExtensions
import lovehan1me.core.constant.USER_AGENT
import lovehan1me.data.database.dao.Han1meDatabaseContext
import okhttp3.Interceptor
import java.io.File
import java.security.cert.X509Certificate
import javax.net.ssl.X509TrustManager

/**
 * Android actual：缓存目录走系统 cacheDir（:app 启动时已通过
 * DataStoreManager.initialize 把 Context 注入 [HanimeDatabaseContext]）。
 */
actual fun httpCacheDirectory(): File =
    File(Han1meDatabaseContext.appContext.cacheDir, "http_cache")

actual fun createCloudflareInterceptor(): Interceptor? = Interceptor { chain ->
    val response = chain.proceed(chain.request())
    val sanitized = response.newBuilder().removeHeader(CF_EGRESS_HEADER)
    val route = chain.connection()?.route()
    if (route != null && (response.code == 403 || response.header("cf-mitigated") == "challenge")) {
        sanitized.header(CF_EGRESS_HEADER, CloudflareProxyRoutes.record(response.request.url, route.proxy))
        sanitized.header("Cache-Control", "no-store")
    }
    sanitized.build()
}

/** Android 用移动 UA；验证页 WebView 的 `userAgentString` 也是它（见 CloudflareVerificationScreen）。 */
actual fun currentHttpUserAgent(): String = USER_AGENT

internal actual fun createEchTrustManager(delegate: X509TrustManager): X509TrustManager =
    AndroidEchTrustManager(delegate)

internal class AndroidEchTrustManager(delegate: X509TrustManager) : JvmEchTransport.PolicyTrustManager(delegate) {
    private val extensions = X509TrustManagerExtensions(delegate)

    // Conscrypt and OkHttp discover this overload by reflection. Android uses the host to select
    // the app's Network Security Config for certificate validation.
    fun checkServerTrusted(chain: Array<X509Certificate>, authType: String, hostname: String): List<X509Certificate> =
        extensions.checkServerTrusted(chain, authType, hostname)
}
