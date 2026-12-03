package lovehan1me.app.web

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.NetworkRepo
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.CloudflareChallenges
import lovehan1me.data.network.HCookieJar
import lovehan1me.data.network.currentHttpUserAgent
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assume.assumeNotNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSiteVerificationTest {
    @Test
    fun `rejects malformed receipt values`() {
        assertNull(DesktopSiteVerification.parseReceipt("token; another=1", "Browser", "200"))
        assertNull(DesktopSiteVerification.parseReceipt("token", "Browser\r\nInjected: 1", "200"))
        assertNull(DesktopSiteVerification.parseReceipt("token", null, "200"))
        assertNull(DesktopSiteVerification.parseReceipt("token", "Browser", "403"))
    }

    @Test
    fun `Wry cookie and user agent resume the original request`() = runBlocking {
        val helper = System.getenv("HAN1ME_WRY_TEST_HELPER")
        assumeNotNull(helper)
        val host = "httpbingo.org"
        val cookie = "cf_clearance=wry-integration-fixture"
        val original = "https://$host/response-headers?Set-Cookie=" +
            "cf_clearance%3Dwry-integration-fixture%3B%20Path%3D%2F%3B%20Secure%3B%20HttpOnly"
        SettingsRepository.install(object : SettingsStore {
            override val settings = MutableStateFlow(AppSettings())
            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                settings.value = transform(settings.value)
            }
        })
        val requests = mutableListOf<MockRequest>()
        val engine = MockEngine { request ->
            val cookies = request.headers[HttpHeaders.Cookie].orEmpty().split("; ")
            requests += MockRequest(request.url.toString(), cookies, request.headers[HttpHeaders.UserAgent])
            if (cookie in cookies) respond("resumed")
            else respond("", HttpStatusCode.Forbidden, headersOf("cf-mitigated", "challenge"))
        }
        HttpClient(engine).use { client ->
            val retry = async {
                NetworkRepo.ioRequest(allowReplay = true, request = {
                    client.get(original) {
                        header(HttpHeaders.UserAgent, currentHttpUserAgent())
                        HCookieJar().loadForRequest(original.toHttpUrl()).takeIf { it.isNotEmpty() }?.let { cookies ->
                            header(HttpHeaders.Cookie, cookies.joinToString("; ") { "${it.name}=${it.value}" })
                        }
                    }
                })
            }
            withTimeout(5_000) { CloudflareChallenges.requests.first { it.host == host } }

            val child = ProcessBuilder(checkNotNull(helper)).start()
            try {
                child.outputStream.write("$original\n".encodeToByteArray())
                child.outputStream.flush()
                val result = DesktopSiteVerification.awaitResult(child) {
                    assertFalse(retry.isCompleted)
                }
                val receipt = assertIs<DesktopSiteVerification.Result.Verified>(result)
                assertTrue(DesktopSiteVerification.persist(host, receipt))
                assertEquals(HttpStatusCode.OK, withTimeout(5_000) { retry.await() }.status)
                assertEquals(listOf(original, original), requests.map { it.url })
                assertFalse(requests[0].cookies.any { it.startsWith("cf_clearance=") })
                assertEquals(cookie, requests[1].cookies.single { it.startsWith("cf_clearance=") })
                assertEquals(receipt.userAgent, requests[1].userAgent)
                assertNotEquals(requests[0].userAgent, requests[1].userAgent)
            } finally {
                child.outputStream.close()
                if (child.isAlive) child.destroyForcibly()
            }
        }
    }

    private data class MockRequest(val url: String, val cookies: List<String>, val userAgent: String?)
}
