package lovehan1me.data.network

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.Url
import io.ktor.http.encodedPath
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.SettingsRepository
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class IosTransportRegressionTest {
    private fun install(initial: AppSettings = AppSettings()) {
        SettingsRepository.install(object : SettingsStore {
            override val settings = MutableStateFlow(initial)
            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                settings.value = transform(settings.value)
            }
        })
    }

    @Test
    fun legacyEchSettingKeepsOriginalUrlAndImagesDoNotSendCookies() = runBlocking {
        install(AppSettings(useEchGate = true, proxyType = ProxyType.Direct))
        val origin = Url("https://hanime1.me/image.jpg")
        try {
            assertTrue(IosCookieBridge.acceptVerification(origin, listOf(
                IosVerificationCookie(CF_CLEARANCE_NAME, "verified", origin.host, "/", true, null),
            )))
            suspend fun recordedRequest(withCookies: Boolean): Pair<String?, String?> {
                var host: String? = null
                var cookie: String? = null
                HttpClient(MockEngine) {
                    engine {
                        addHandler { request ->
                            host = request.url.host
                            cookie = request.headers[HttpHeaders.Cookie]
                            respond("image")
                        }
                    }
                    if (withCookies) install(IosSiteCookies)
                }.use { it.get(origin) }
                return host to cookie
            }

            assertEquals(origin.host to null, recordedRequest(withCookies = false))
            assertEquals(origin.host to "cf_clearance=verified", recordedRequest(withCookies = true))
            SettingsRepository.update { it.copy(useEchGate = false) }
            assertEquals("hanime1.me" to "cf_clearance=verified", recordedRequest(withCookies = true))
        } finally {
            IosCookieBridge.clear()
        }
    }

    @Test
    fun verificationKeepsCookiesScopedToTheirOriginAndPath() = runBlocking {
        install()
        val origin = Url("https://hanime1.me/account/")
        val clearance = IosVerificationCookie(CF_CLEARANCE_NAME, "verified", origin.host, "/", true, null)
        val cookies = listOf(
            clearance.copy(domain = "other.example"),
            clearance.copy(name = "session", value = "same-site", path = "/account"),
            clearance.copy(name = "expired", expiresAtMillis = 1),
        )
        try {
            assertFalse(IosCookieBridge.acceptVerification(origin, cookies))
            assertNull(siteCookieHeader(origin))
            assertTrue(IosCookieBridge.acceptVerification(origin, cookies + clearance))
            assertEquals(
                "session=same-site; cf_clearance=verified",
                siteCookieHeader(origin),
            )
            assertEquals("cf_clearance=verified", siteCookieHeader(Url("https://hanime1.me/accounting")))
            assertNull(siteCookieHeader(Url("https://images.example/account/")))
            assertNull(siteCookieHeader(Url("https://img.hanime1.me/account/")))
            assertNull(siteCookieHeader(Url("http://hanime1.me/account/")))
            IosCookieBridge.clear()
            assertEquals("cf_clearance=verified", siteCookieHeader(origin))
        } finally {
            IosCookieBridge.clear()
        }
    }

    @Test
    fun newRequestsUseNewProxyWhileInFlightRequestDrains() = runBlocking {
        install(AppSettings(proxyType = ProxyType.Http, proxyIp = "127.0.0.1", proxyPort = 8101))
        val clients = mutableListOf<HttpClient>()
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val transport = IosProxyClient { proxy ->
            val port = proxy?.get("HTTPPort")
            HttpClient(MockEngine) {
                engine {
                    addHandler { request ->
                        if (request.url.encodedPath == "/slow") {
                            started.complete(Unit)
                            release.await()
                        }
                        respond(port.toString())
                    }
                }
            }.also { clients += it }
        }
        val first = async {
            transport.withClient { it.get("https://test.example/slow").bodyAsText() }
        }
        try {
            started.await()
            SettingsRepository.update { it.copy(proxyPort = 8102) }
            repeat(2) {
                assertEquals("8102", transport.withClient { it.get("https://test.example/").bodyAsText() })
            }
            assertEquals(2, clients.size)
            assertTrue(clients.first().coroutineContext[Job]!!.isActive)
        } finally {
            release.complete(Unit)
        }
        assertEquals("8101", first.await())
        assertFalse(clients.first().coroutineContext[Job]!!.isActive)
        clients.last().close()
    }
}
