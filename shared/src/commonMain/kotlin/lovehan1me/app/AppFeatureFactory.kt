package lovehan1me.app

import lovehan1me.core.domain.home.LoadHomePage
import lovehan1me.core.domain.source.ContentSourceRegistry
import lovehan1me.core.domain.source.ReleasePreviewSource
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoDetailSource
import lovehan1me.data.home.DefaultHomeRepository
import lovehan1me.data.search.DefaultSearchRepository
import lovehan1me.feature.home.homepage.HomePageViewModel
import lovehan1me.feature.search.SearchViewModel
import lovehan1me.feature.video.VideoViewModel
import lovehan1me.site.SiteIdentity
import lovehan1me.site.VideoSiteConfig
import lovehan1me.site.getchu.GetchuContentSource
import lovehan1me.site.hanime1.Hanime1ContentSource
import lovehan1me.site.javchu.JavchuContentSource

internal object AppFeatureFactory {
    private val sources = ContentSourceRegistry(listOf(Hanime1ContentSource, JavchuContentSource, GetchuContentSource))

    fun home(): HomePageViewModel {
        val siteId = SiteIdentity.currentVideoSite.id
        val repository = DefaultHomeRepository(siteId)
        return HomePageViewModel(LoadHomePage(sources.require(siteId), repository), repository)
    }

    fun search(): SearchViewModel {
        val siteId = SiteIdentity.currentVideoSite.id
        return SearchViewModel(sources.require(siteId), DefaultSearchRepository(siteId))
    }

    fun video(siteId: SiteId): VideoViewModel {
        val source = sources.require<VideoDetailSource>(siteId)
        return VideoViewModel(siteId = siteId, loadVideo = source::loadVideo)
    }

    fun releasePreviewSource(site: VideoSiteConfig): ReleasePreviewSource? =
        site.releasePreviewSourceId?.let { sources.require<ReleasePreviewSource>(it) }
}
