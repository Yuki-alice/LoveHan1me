package lovehan1me.data.network

import io.ktor.http.Cookie
import io.ktor.http.URLProtocol
import io.ktor.http.Url
import io.ktor.http.encodedPath
import kotlinx.coroutines.flow.MutableStateFlow
import lovehan1me.core.platform.currentEpochMillis
import lovehan1me.data.SettingsRepository

internal data class IosVerificationCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String,
    val secure: Boolean,
    val expiresAtMillis: Long?,
) {
    fun matches(url: Url, nowMillis: Long): Boolean {
        if (!matchesDomain(url.host) || secure && url.protocol != URLProtocol.HTTPS) return false
        if (expiresAtMillis != null && expiresAtMillis <= nowMillis) return false

        val cookiePath = path.ifEmpty { "/" }
        val requestPath = url.encodedPath.ifEmpty { "/" }
        return requestPath == cookiePath ||
            requestPath.startsWith(if (cookiePath.endsWith('/')) cookiePath else "$cookiePath/")
    }

    fun matchesDomain(host: String): Boolean {
        val cookieDomain = domain.removePrefix(".").lowercase()
        val normalizedHost = host.lowercase()
        return cookieDomain.isNotBlank() && (normalizedHost == cookieDomain ||
            domain.startsWith('.') && normalizedHost.endsWith(".$cookieDomain"))
    }

    fun asCookie(): Cookie = Cookie(name, value, domain = domain, path = path, secure = secure)
}

/** Darwin requests use cookies scoped to the target URL. */
object IosCookieBridge {
    private val cookies = MutableStateFlow<List<IosVerificationCookie>>(emptyList())

    fun clear() {
        cookies.value = emptyList()
    }

    internal suspend fun acceptVerification(url: Url, extracted: List<IosVerificationCookie>): Boolean {
        if (url.protocol != URLProtocol.HTTPS) return false
        val matching = extracted.filter { it.matches(url, currentEpochMillis()) }
        // 持久化格式以整个主机为范围，只保存具有根路径作用域的 clearance。
        val clearance = matching.firstOrNull {
            it.name == CF_CLEARANCE_NAME && it.value.isNotBlank() && it.path == "/"
        } ?: return false
        cookies.value = extracted.filter { it.matchesDomain(url.host) }
        SettingsRepository.setCloudFlareCookie(url.host, "${clearance.name}=${clearance.value}")
        return true
    }

    internal fun cookiesFor(url: Url): List<Cookie> {
        val now = currentEpochMillis()
        val matching = cookies.value
            .filter { it.name != CF_CLEARANCE_NAME && it.matches(url, now) }
            .sortedByDescending { it.path.length }
            .map(IosVerificationCookie::asCookie)
        if (url.protocol != URLProtocol.HTTPS) return matching

        val stored = SettingsRepository.current
        val login = parseCookieString(SettingsRepository.loginCookieFor(url.host))
        // 历史数据可能含 WebView 导出的其他 Cookie。这里只恢复验证凭据，限定在验证的主机。
        val clearance = parseCookieString(stored.cfCookies[url.host.lowercase()].orEmpty())
            .filter { (name, _) -> name == CF_CLEARANCE_NAME }
        return matching + (login + clearance).map { (name, value) ->
            Cookie(name, value, domain = url.host, path = "/", secure = true)
        }
    }

    private fun parseCookieString(header: String): List<Pair<String, String>> =
        header.split(';').mapNotNull { part ->
            val separator = part.indexOf('=')
            if (separator <= 0) return@mapNotNull null
            part.substring(0, separator).trim() to part.substring(separator + 1).trim()
        }
}
