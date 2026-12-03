package lovehan1me.data.network.interceptor

import lovehan1me.core.util.LogUtil
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.CF_CLEARANCE_NAME
import okhttp3.Interceptor
import okhttp3.Response
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class UrlLoggingInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url.toString()
        val decodedUrl = URLDecoder.decode(url, StandardCharsets.UTF_8.name())
        LogUtil.i("NetworkRequest",decodedUrl)
        val response = chain.proceed(request)
        if (response.header("cf-mitigated") == "challenge") {
            val sent = response.networkResponse?.request
            val browserAgent = runCatching { SettingsRepository.desktopBrowserUserAgent }.getOrNull()
            val sentClearance = sent?.headers("Cookie")?.firstNotNullOfOrNull(::clearanceValue)
            val savedClearance = runCatching { SettingsRepository.cfCookieFor(request.url.host) }
                .getOrNull()?.let(::clearanceValue)
            val clearanceMatched = savedClearance?.let { sentClearance == it }
            val browserAgentMatched = browserAgent?.takeIf { it.isNotBlank() }?.let {
                sent?.header("User-Agent")?.equals(it)
            }
            LogUtil.d(
                "CF",
                "HTTP challenge host=${request.url.host} wireHost=${sent?.url?.host} " +
                    "status=${response.code} protocol=${response.protocol} " +
                    "clearanceSent=${sentClearance != null} clearanceMatched=$clearanceMatched " +
                    "browserAgentMatched=$browserAgentMatched",
            )
        }
        return response
    }

    private fun clearanceValue(header: String): String? = header.splitToSequence(';')
        .firstOrNull { it.substringBefore('=').trim() == CF_CLEARANCE_NAME }
        ?.substringAfter('=', "")
        ?.trim()
}
