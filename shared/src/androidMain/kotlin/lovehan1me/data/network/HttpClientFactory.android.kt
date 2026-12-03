package lovehan1me.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.api.createClientPlugin
import kotlinx.coroutines.currentCoroutineContext

private val ReplayEgress = createClientPlugin("CloudflareReplayEgress") {
    onRequest { request, _ ->
        currentCoroutineContext()[CloudflareReplayEgress]?.let {
            request.headers.append(CF_EGRESS_HEADER, it.value)
        }
    }
}

actual fun createHanimeHttpClient(): HttpClient = HttpClient(OkHttp) {
    engine { preconfigured = ServiceCreator.hClient }
    install(ReplayEgress)
}

actual fun createGetchuHttpClient(): HttpClient = HttpClient(OkHttp) {
    engine { preconfigured = ServiceCreator.getchuClient }
}

actual fun createPlainHttpClient(): HttpClient = HttpClient(OkHttp)
