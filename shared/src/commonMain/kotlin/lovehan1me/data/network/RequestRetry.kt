package lovehan1me.data.network

import io.ktor.http.HttpMethod
import io.ktor.client.plugins.HttpRequestTimeoutException
import lovehan1me.data.network.egress.NoRouteException

internal fun shouldRetryDarwinFailure(method: HttpMethod, cause: Throwable): Boolean =
    (method == HttpMethod.Get || method == HttpMethod.Head) && cause !is NoRouteException &&
        (cause is okio.IOException || cause is HttpRequestTimeoutException)
