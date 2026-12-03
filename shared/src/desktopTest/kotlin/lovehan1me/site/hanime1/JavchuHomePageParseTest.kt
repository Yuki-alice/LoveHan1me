package lovehan1me.site.hanime1

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import lovehan1me.core.constant.HanimeConstants
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.HomePage
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.data.SettingsRepository
import lovehan1me.site.SiteIdentity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private class InMemorySettingsStore : SettingsStore {
    private val state = MutableStateFlow(AppSettings())
    override val settings: StateFlow<AppSettings> = state
    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        state.value = transform(state.value)
    }
}

/** 装一份内存 store。`install` 可重复调用，同 JVM 里多个测试类各装各的不会互相干扰。 */
private fun installTestStore() {
    SettingsRepository.install(InMemorySettingsStore())
}

/** 把当前域名切到 [domain]（内存 store，不碰 `~/.lovehan1me` 真实文件）。 */
private fun useDomain(domain: String) {
    installTestStore()
    runBlocking { SettingsRepository.update { it.copy(domainName = domain) } }
}

private fun parseHome(html: String): HomePage {
    val state = runBlocking { Parser.homePageVer2(html) }
    val success = state as? WebsiteState.Success<*> ?: error("首页解析失败：$state")
    return success.info as HomePage
}

/**
 * [SiteIdentity] 的纯字符串判定（不依赖夹具，也不依赖 [SettingsRepository] 是否装好）。
 */
class SiteIdentityTest {

    @Test
    fun `AV 站判定对尾斜杠_大小写_首尾空白都不敏感`() {
        // 这四种写法在历史上都会让 `baseUrl == HANIME_URL[3]` 判成 false。
        listOf(
            "https://javchu.com/",
            "https://javchu.com",
            "HTTPS://JAVCHU.COM/",
            "  https://javchu.com/  ",
        ).forEach { raw ->
            assertTrue(SiteIdentity.isAvSite(raw), "「$raw」应判为 AV 站")
        }

        listOf(
            "https://hanime1.me/",
            "https://hanime1.com/",
            "https://hanimeone.me/",
            "",
            // 自定义镜像地址：镜像不改变站点身份，但**不是** AV 站本身。
            "https://my-mirror.example.com/",
        ).forEach { raw ->
            assertFalse(SiteIdentity.isAvSite(raw), "「$raw」不应判为 AV 站")
        }
    }

    @Test
    fun `番剧站判定覆盖全部备选网域且不含 AV 站`() {
        HanimeConstants.ANIME_URL.forEach { url ->
            assertTrue(SiteIdentity.isAnimeSite(url), "「$url」应判为番剧站")
        }
        assertFalse(SiteIdentity.isAnimeSite(HanimeConstants.AV_URL), "AV 站不应判为番剧站")
    }
}

/**
 * 真站点 HTML 上的解析回归（夹具缺失则整体跳过）。
 */
class JavchuHomePageParseTest {

    /** javchu 首页的固定行映射，广告位由解析器跳过。 */
    private fun sectionsOf(page: HomePage): Map<String, List<HanimeInfo>> =
        mapOf(
            "latestRelease[0]" to page.latestRelease,
            "latestHanime[1]" to page.latestHanime,
            "ecchiAnime[2]" to page.ecchiAnime,
            "shortEpisodeAnime[3]" to page.shortEpisodeAnime,
            "motionAnime[5]" to page.motionAnime,
            "threeDCG[6]" to page.threeDCG,
            "twoPointFiveDAnime[7]" to page.twoPointFiveDAnime,
            "twoDAnime[8]" to page.twoDAnime,
            "aiGenerated[10]" to page.aiGenerated,
            "mmd[11]" to page.mmd,
            "cosplay[12]" to page.cosplay,
            "watchingNow[13]" to page.watchingNow,
        )

    @Test
    fun `javchu 首页按 AV 分支解析_十四个下标全部落到非空板块`() {
        val html = readSiteSnapshot("_javchu_home.html")
        useDomain(HanimeConstants.AV_URL)
        assertTrue(
            SiteIdentity.isAvSite,
            "domainName 设为 AV_URL 后 SiteIdentity 应判为 AV 站 —— 这条红了说明身份判定又被镜像/baseUrl 干扰了",
        )

        val page = parseHome(html)
        val sections = sectionsOf(page)

        sections.forEach { (name, list) ->
            assertTrue(
                list.isNotEmpty(),
                "$name 为空 —— 固定下标映射错位（多半是落到了广告行 4/9 或越界）",
            )
            list.forEach { info ->
                assertTrue(
                    info.videoCode.isNotBlank() && info.videoCode.all(Char::isDigit),
                    "$name 里出现非法 videoCode=「${info.videoCode}」（$name 的 href 形态变了？）",
                )
                assertTrue(info.title.isNotBlank(), "$name 里出现空 title（videoCode=${info.videoCode}）")
                assertTrue(info.coverUrl.isNotBlank(), "$name 里出现空 coverUrl（videoCode=${info.videoCode}）")
                assertEquals(
                    HanimeInfo.NORMAL,
                    info.itemType,
                    "$name 走的是 extractHanimeInfo()，itemType 应为普通卡片",
                )
            }
        }
        println("[javchu] 各段数量=" + sections.entries.joinToString { "${it.key}=${it.value.size}" })

        // 刻意**不**断言 videoCode 互不重复：站点自己就会把同一条片子在多个板块里重复推
        // （本夹具的第 1/5/10 行都是 MIDA-474 的 404523/404522），第 6 行还留着
        // `watch?v=6` 这类未水合的占位 href。这些是**页面内容**的特征，不是解析缺陷 ——
        // 拿"去重"当断言只会把站点行为当成自己的 bug 来修。
    }

    @Test
    fun `newAnimeTrailer 的取行随 isAVSite 切换`() {
        val html = readSiteSnapshot("_javchu_home.html")

        // AV 站：`getOrNull(if (isAVSite) 13 else 12)` 走 13，且走 `extractHanimeInfo()`，
        // 于是与同样取第 13 行的「他们在看」逐条相同。
        useDomain(HanimeConstants.AV_URL)
        val avPage = parseHome(html)
        assertTrue(avPage.watchingNow.isNotEmpty(), "AV 站的「他们在看」（第 13 行）不应为空")
        assertEquals(
            avPage.watchingNow.map { it.videoCode },
            avPage.newAnimeTrailer.map { it.videoCode },
            "AV 站应取第 13 行 —— 与「他们在看」同源",
        )

        // 番剧站：同一份 HTML、同一个 domainName 之外的一切都不变，取行应改为 12。
        useDomain(HanimeConstants.HANIME_URL[0])
        assertFalse(SiteIdentity.isAvSite, "domainName 设为番剧站后不应再判为 AV 站")
        val animePage = parseHome(html)
        assertEquals(
            avPage.watchingNow.map { it.videoCode },
            animePage.watchingNow.map { it.videoCode },
            "「他们在看」是第 13 行，与站点无关 —— 它变了说明夹具或下标逻辑被改动了",
        )
        assertNotEquals(
            animePage.watchingNow.map { it.videoCode },
            animePage.newAnimeTrailer.map { it.videoCode },
            "番剧站应取第 12 行，不该与「他们在看」同源 —— 这条红了说明 isAVSite 静默退化成 false",
        )
        println("[javchu] AV/番剧两分支取行确实不同（13 vs 12）")
    }
}
