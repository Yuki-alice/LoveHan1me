package lovehan1me.site

import io.ktor.client.statement.bodyAsText
import io.ktor.http.isSuccess
import java.io.File
import java.net.ProxySelector
import java.net.URI
import kotlin.test.Test
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.HanimeNetwork
import org.junit.Assume.assumeTrue

/**
 * 手动抓取解析快照，输出到 HAN1ME_CAPTURE_SITE_PAGES_DIR 指定的目录。
 */
class SitePageCaptureLiveTest {

    private class InMemorySettingsStore : SettingsStore {
        private val state = MutableStateFlow(AppSettings())
        override val settings: StateFlow<AppSettings> = state
        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            state.value = transform(state.value)
        }
    }

    @Test
    fun `抓作者页与系列清单页`() = runBlocking {
        val outputPath = System.getenv("HAN1ME_CAPTURE_SITE_PAGES_DIR")?.takeIf(String::isNotBlank)
        assumeTrue("Set HAN1ME_CAPTURE_SITE_PAGES_DIR to capture site snapshots", outputPath != null)
        val directory = File(requireNotNull(outputPath)).absoluteFile
        check(directory.isDirectory || directory.mkdirs()) { "Cannot create $directory" }
        System.setProperty("java.net.useSystemProxies", "true")
        SettingsRepository.install(InMemorySettingsStore())
        runCatching {
            val proxies = ProxySelector.getDefault().select(URI("https://hanime1.me/"))
            println("[capture] JVM 选定代理: $proxies")
        }

        val targets = listOf(
            "g2b2_home.html" to "https://hanime1.me/",
            "g2b2_user.html" to "https://hanime1.me/user/367299",
            "g2b2_user_367290.html" to "https://hanime1.me/user/367290",
            "g2b2_user_367290_playlists.html" to "https://hanime1.me/user/367290/playlists",
            "g2b2_user_uploaded.html" to "https://hanime1.me/user/367299/uploaded",
            "g2b2_user_playlists.html" to "https://hanime1.me/user/367299/playlists",
            "g2b2_user_playlists_popular.html" to "https://hanime1.me/user/367299/playlists?sort=popular",
            "g2b2_playlist.html" to "https://hanime1.me/playlist?list=976998&sort=latest",
        )
        for ((file, url) in targets) {
            // 抓包工具不该把构建搞红：受限网络下 DNS 能通但 TLS 被 DPI 重置（CF 挡站）是常态，
            // 抛出来的 SocketException 必须按"抓取失败"记录 —— 本类只保证"抓得到"，
            // 夹具缺失由消费方 skip（见 AuthorPlaylistParserTest）。
            val body = runCatching {
                withTimeoutOrNull(120_000) {
                    val resp = HanimeNetwork.hanimeService.getHomePage(url)
                    println("[capture] $url status=${resp.status.value}")
                    if (!resp.status.isSuccess()) return@withTimeoutOrNull null
                    resp.bodyAsText()
                }
            }.getOrElse { error ->
                println("[capture] $url 抓取异常：${error::class.simpleName} ${error.message}")
                null
            }
            if (body == null) {
                println("[capture] $url 抓取失败（超时/异常/非 2xx，疑似 CF 墙）")
            } else {
                val snapshot = File(directory, file)
                snapshot.writeText(body)
                println("[capture] $url len=${body.length} -> $snapshot")
                println("[capture] watch链接数=${Regex("watch\\?v=(\\d+)").findAll(body).count()} " +
                    "user链接数=${Regex("/user/(\\d+)").findAll(body).count()} " +
                    "playlist链接数=${Regex("playlist\\?list=(\\d+)").findAll(body).count()}")
            }
        }
    }
}
