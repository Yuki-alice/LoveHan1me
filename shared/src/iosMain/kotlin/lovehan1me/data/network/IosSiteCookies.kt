package lovehan1me.data.network

import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.utils.io.InternalAPI

internal fun siteCookieHeader(url: Url): String? =
    IosCookieBridge.cookiesFor(url).takeIf { it.isNotEmpty() }
        ?.joinToString("; ") { "${it.name}=${it.value}" }

@OptIn(InternalAPI::class)
internal val IosSiteCookies = createClientPlugin("IosSiteCookies") {
    on(Send) { request ->
        val outgoing = HttpRequestBuilder().takeFromWithExecutionContext(request)
        if (!outgoing.headers.contains(HttpHeaders.Cookie)) {
            siteCookieHeader(outgoing.url.build())?.let { outgoing.headers.append(HttpHeaders.Cookie, it) }
        }
        proceed(outgoing)
    }
}
