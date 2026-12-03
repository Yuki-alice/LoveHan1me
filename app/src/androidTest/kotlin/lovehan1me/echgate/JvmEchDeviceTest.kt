package lovehan1me.echgate

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.ProxyType
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.ServiceCreator
import lovehan1me.data.network.egress.RouteRegistry
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JvmEchDeviceTest {
    @Test
    fun primaryHostUsesEchInSharedClient() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("echLive") == "true")
        SettingsRepository.install(object : SettingsStore {
            override val settings = MutableStateFlow(AppSettings(proxyType = ProxyType.Direct))
            override suspend fun update(transform: (AppSettings) -> AppSettings) {
                settings.value = transform(settings.value)
            }
        })
        RouteRegistry.reset()
        ServiceCreator.evictConnectionPools()
        val url = "https://hanime1.me/cdn-cgi/trace"
        val request = Request.Builder().url(url).header("Cache-Control", "no-cache").build()
        ServiceCreator.hClient.newCall(request).execute().use { response ->
            assertEquals(url, response.request.url.toString())
            assertEquals(200, response.code)
            assertTrue(response.body.string().lineSequence().any { it == "sni=encrypted" })
        }
    }
}
