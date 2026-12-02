package lovehan1me.site

import kotlinx.coroutines.CancellationException
import lovehan1me.app.AppFeatureFactory
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.VideoSiteMirror
import lovehan1me.core.domain.source.SiteId
import lovehan1me.site.hanime1.Hanime1ContentSource
import lovehan1me.site.javchu.JavchuContentSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoSourceSelectionTest {
    @Test
    fun registersSeparateVideoSitesAndGetchuOnlyForHanime1() {
        assertEquals(listOf(Hanime1ContentSource.id, JavchuContentSource.id), SiteCatalog.videoSites.map { it.id })
        SiteCatalog.Hanime1.baseUrls.forEach { assertEquals(SiteId.Hanime1, SiteCatalog.forDomain(it)?.id) }
        assertEquals(SiteId.Javchu, SiteCatalog.forDomain(SiteCatalog.Javchu.primaryBaseUrl)?.id)
        assertNull(SiteCatalog.forDomain("https://www.getchu.com/"))
        assertEquals(SiteId.Getchu, AppFeatureFactory.releasePreviewSource(SiteCatalog.Hanime1)?.id)
        assertNull(AppFeatureFactory.releasePreviewSource(SiteCatalog.Javchu))
    }

    @Test
    fun customMirrorAndItsPathAreRestoredForTheOwningSite() {
        val hanime1 = AppSettings(
            domainName = SiteCatalog.Hanime1.baseUrls.last(),
            useCustomMirrorSite = true,
            customMirrorSite = "https://anime.example/browser",
            appendCustomMirrorPath = false,
        )
        val firstSwitch = selectVideoSite(hanime1, SiteCatalog.Javchu.primaryBaseUrl, mirror = null)
        assertFalse(firstSwitch.useCustomMirrorSite)
        assertEquals(SiteCatalog.Javchu.primaryBaseUrl, VideoSiteRequest(SiteId.Javchu, firstSwitch).baseUrl)

        val javchu = selectVideoSite(
            firstSwitch,
            firstSwitch.domainName,
            mirror = VideoSiteMirror(true, "https://av.example/edge"),
        )
        val returned = selectVideoSite(javchu, javchu.selectedBaseUrl, mirror = null)
        val request = VideoSiteRequest(SiteId.Hanime1, returned)
        assertTrue(returned.useCustomMirrorSite)
        assertEquals(hanime1.domainName, returned.domainName)
        assertEquals("https://anime.example/browser", request.homeUrl)
        assertEquals("https://anime.example/", request.baseUrl)

        val again = selectVideoSite(returned, javchu.domainName, mirror = null)
        assertEquals("https://av.example/edge/", VideoSiteRequest(SiteId.Javchu, again).baseUrl)
    }

    @Test
    fun sourceRequestAcceptsAnotherMirrorAndStopsAfterSwitchingSources() {
        val settings = AppSettings(domainName = SiteCatalog.Hanime1.baseUrls.last())
        assertEquals(settings.domainName, VideoSiteRequest(SiteId.Hanime1, settings).baseUrl)
        assertFailsWith<CancellationException> {
            VideoSiteRequest(SiteId.Hanime1, settings.copy(domainName = SiteCatalog.Javchu.primaryBaseUrl))
        }
    }
}
