package lovehan1me.data.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.egress.RouteRegistry
import okhttp3.Request
import org.junit.Assume.assumeTrue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JvmEchLiveTest {
    @Test
    fun cloudflareTraceConfirmsEchOnTheOriginalUrl() {
        assumeTrue(System.getenv("LOVEHAN1ME_ECH_LIVE") == "1")
        SettingsRepository.installIfAbsent(object : SettingsStore {
            override val settings = MutableStateFlow(AppSettings())
            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                settings.value = transform(settings.value)
            }
        })
        lateinit var previous: AppSettings
        runBlocking {
            SettingsRepository.update {
                previous = it
                AppSettings(proxyType = ProxyType.Direct, useEchGate = true)
            }
        }
        RouteRegistry.reset()
        ServiceCreator.evictConnectionPools()
        val url = "https://hanime1.me/cdn-cgi/trace"
        try {
            val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
            ServiceCreator.hClient.newCall(request).execute().use { response ->
                assertEquals(url, response.request.url.toString())
                assertEquals(200, response.code)
                assertTrue(response.body.string().lineSequence().any { it == "sni=encrypted" })
            }
        } finally {
            runBlocking { SettingsRepository.update { previous } }
            RouteRegistry.reset()
            ServiceCreator.evictConnectionPools()
        }
    }
}
