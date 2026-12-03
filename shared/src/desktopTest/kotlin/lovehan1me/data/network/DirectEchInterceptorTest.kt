package lovehan1me.data.network

import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.egress.DomainClass
import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.NoRouteException
import lovehan1me.data.network.egress.RouteRegistry
import lovehan1me.data.network.interceptor.DirectEchInterceptor
import lovehan1me.data.network.interceptor.RetryDeadline
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertNull

class DirectEchInterceptorTest {
    private val origin = "https://hanime1.me/media.m3u8?token=original%2Fvalue"
    private val echRequests = mutableListOf<Request>()
    private val regularRequests = mutableListOf<Request>()
    private val failure = IOException("Connection reset during the ECH attempt")

    @Test
    fun verificationRoutePinsTheSameOriginAndNeverSendsItsInternalHeader() = settings(
        AppSettings(proxyType = ProxyType.Direct, useEchGate = false),
    ) {
        val request = Request.Builder().url(origin).build()
        val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved("127.0.0.1", 3128))
        val route = CloudflareProxyRoutes.record(request.url, proxy)
        val routesSeen = mutableListOf<Proxy?>()
        val client = OkHttpClient.Builder()
            .addInterceptor(DirectEchInterceptor(EgressPurpose.Api))
            .addInterceptor { chain ->
                routesSeen += chain.proxy
                assertNull(chain.request().header(CF_EGRESS_HEADER))
                Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("OK").body("ok".toResponseBody()).build()
            }.build()
        client.newCall(request.newBuilder().header(CF_EGRESS_HEADER, route).build()).execute().close()
        client.newCall(request.newBuilder().url("https://other.example/")
            .header(CF_EGRESS_HEADER, route).build()).execute().close()

        assertEquals(listOf(proxy, null), routesSeen)
    }

    @Test
    fun legacyForcedGatewayUsesAutoAndKeepsOriginalMediaRequestOnFallback() = settings(
        AppSettings(proxyType = ProxyType.Direct, useEchGate = true, egressForceMode = ForceMode.ForceGate.name),
    ) {
        val request = Request.Builder().url(origin).header("Range", "bytes=4096-").build()

        failingEchClient().newCall(request).execute().use { assertEquals(206, it.code) }

        assertEquals(listOf(request), echRequests)
        assertEquals(listOf(request), regularRequests)
        assertEquals(origin, regularRequests.single().url.toString())
        assertEquals("bytes=4096-", regularRequests.single().header("Range"))
        assertEquals(ForceMode.ForceGate, SettingsRepository.egressForceMode)
    }

    @Test
    fun legacyDomainOverrideUsesAutoAndConfiguredProxyTakesPrecedence() = settings(
        AppSettings(
            proxyType = ProxyType.Http,
            proxyIp = "127.0.0.1",
            proxyPort = 3128,
            useEchGate = true,
            perDomainForceMode = mapOf(DomainClass.Hanime.name to ForceMode.ForceGate.name),
        ),
    ) {
        val request = Request.Builder().url(origin).build()

        failingEchClient().newCall(request).execute().close()

        assertEquals(emptyList(), echRequests)
        assertEquals(listOf(request), regularRequests)
    }

    @Test
    fun postIsNeverReplayedAfterEchFailure() = settings() {
        val request = Request.Builder().url(origin).post("one write".toRequestBody()).build()

        assertSame(failure, assertFailsWith<IOException> { failingEchClient().newCall(request).execute() })

        assertEquals(listOf(request), echRequests)
        assertEquals(emptyList(), regularRequests)
    }

    @Test
    fun certificateFailureAndExpiredRetryBudgetDoNotFallback() = settings() {
        val request = Request.Builder().url(origin).build()
        val certificateFailure = SSLHandshakeException("Bad certificate").apply {
            initCause(CertificateException("Untrusted certificate"))
        }
        assertSame(certificateFailure, assertFailsWith<SSLHandshakeException> {
            failingEchClient(certificateFailure).newCall(request).execute()
        })
        val late = request.newBuilder()
            .tag(RetryDeadline::class.java, RetryDeadline(System.nanoTime() - 1))
            .build()
        assertSame(failure, assertFailsWith<IOException> { failingEchClient().newCall(late).execute() })

        assertEquals(listOf(request, late), echRequests)
        assertEquals(emptyList(), regularRequests)
    }

    @Test
    fun ordinaryHttpsRemainsAvailableWhenEchIsDisabled() = settings(
        AppSettings(proxyType = ProxyType.Direct, useEchGate = false),
    ) {
        val request = Request.Builder().url(origin).build()

        failingEchClient().newCall(request).execute().close()

        assertEquals(emptyList(), echRequests)
        assertEquals(listOf(request), regularRequests)
    }

    @Test
    fun forcedProxyDoesNotSilentlyUseOrdinaryHttpsWhenMissing() = settings(
        AppSettings(proxyType = ProxyType.Direct, egressForceMode = ForceMode.ForceProxy.name),
    ) {
        val request = Request.Builder().url(origin).build()

        assertFailsWith<NoRouteException> { failingEchClient().newCall(request).execute() }
        assertEquals(emptyList(), echRequests)
        assertEquals(emptyList(), regularRequests)
    }

    private fun failingEchClient(error: IOException = failure): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(DirectEchInterceptor(EgressPurpose.Video) { _, request ->
            echRequests += request
            throw error
        })
        .addInterceptor { chain ->
            val request = chain.request()
            regularRequests += request
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(206).message("Partial Content").body("media".toResponseBody()).build()
        }
        .build()

    private fun settings(
        initial: AppSettings = AppSettings(proxyType = ProxyType.Direct, useEchGate = true),
        block: () -> Unit,
    ) {
        SettingsRepository.installIfAbsent(object : SettingsStore {
            override val settings = MutableStateFlow(AppSettings())
            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                settings.value = transform(settings.value)
            }
        })
        lateinit var previous: AppSettings
        runBlocking { SettingsRepository.update { previous = it; initial } }
        RouteRegistry.reset()
        try {
            block()
        } finally {
            RouteRegistry.reset()
            runBlocking { SettingsRepository.update { previous } }
        }
    }
}
