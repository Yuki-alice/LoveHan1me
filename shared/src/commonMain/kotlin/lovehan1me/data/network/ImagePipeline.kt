package lovehan1me.data.network

import io.ktor.client.plugins.api.createClientPlugin
import lovehan1me.core.constant.DESKTOP_USER_AGENT

/** Headers required by Getchu's brand artwork endpoints. */
val GetchuBrandHeaders = createClientPlugin("GetchuBrandHeaders") {
    onRequest { request, _ ->
        val host = request.url.host
        val path = "/" + request.url.encodedPathSegments.joinToString("/")
        if (host == "www.getchu.com" && path.startsWith("/brandnew/")) {
            request.headers.append("User-Agent", DESKTOP_USER_AGENT)
            request.headers.append("Referer", "https://www.getchu.com/")
            request.headers.append("Cookie", "getchu_adalt_flag=getchu.com; gc=gc")
        }
    }
}
