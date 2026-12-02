package lovehan1me.data

import lovehan1me.core.domain.source.SiteId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals

class HomePageCacheKeyTest {
    @Test
    fun cacheUsesPageSourceEndpointAndAccount() {
        val url = "https://mirror.example/video"
        val key = cacheKeyFor("home", SiteId.Hanime1, url, "u1")
        assertEquals(key, cacheKeyFor("home", SiteId.Hanime1, url, "u1"))
        assertNotEquals(key, cacheKeyFor("discover", SiteId.Hanime1, url, "u1"))
        assertNotEquals(key, cacheKeyFor("home", SiteId.Javchu, url, "u1"))
        assertNotEquals(key, cacheKeyFor("home", SiteId.Hanime1, "https://mirror.example/other", "u1"))
        assertNotEquals(key, cacheKeyFor("home", SiteId.Hanime1, url, "u2"))

        // 缓存驱逐按第一个下划线之前的前缀分组。
        assertEquals("home-hanime1", key.substringBefore('_'))
        assertEquals("home-javchu", cacheKeyFor("home", SiteId.Javchu, url, "u1").substringBefore('_'))
    }
}
