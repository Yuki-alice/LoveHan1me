package lovehan1me.site.shared

import kotlinx.coroutines.withContext
import lovehan1me.core.domain.model.SearchOption
import lovehan1me.core.domain.source.HomePageSource
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.VideoDetailSource
import lovehan1me.core.domain.source.VideoSearchOptions
import lovehan1me.core.domain.source.VideoSearchRequest
import lovehan1me.core.domain.source.VideoSearchSource
import lovehan1me.core.domain.state.PageLoadingState
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.core.platform.ioDispatcher
import lovehan1me.core.util.decodeComposeAsset
import lovehan1me.data.NetworkRepo
import lovehan1me.data.cacheKeyFor
import lovehan1me.data.readCachedHtml
import lovehan1me.data.staleFirstFlow
import lovehan1me.site.VideoSiteRequest
import lovehan1me.site.hanime1.Parser

/** Hanime1 与 javchu 共用的 HTML 协议。各自选择首页布局和分类。 */
internal class HanimeWebContentSource(
    override val id: SiteId,
    private val useAvHomeLayout: Boolean,
    private val genreAsset: String,
) : HomePageSource, VideoSearchSource, VideoDetailSource {

    override fun loadHome(includeCache: Boolean) = staleFirstFlow(
        readStale = {
            if (!includeCache) return@staleFirstFlow null
            withContext(ioDispatcher) {
                val endpoint = VideoSiteRequest(id)
                val key = cacheKeyFor("home", id, endpoint.homeUrl, endpoint.userId)
                val html = readCachedHtml(key)?.takeIf(String::isNotBlank) ?: return@withContext null
                (parseHome(html, endpoint.loggedIn) as? WebsiteState.Success)?.info
            }
        },
        network = NetworkRepo.getHomePage(id, ::parseHome),
    )

    private suspend fun parseHome(html: String, loggedIn: Boolean) =
        Parser.homePageVer2(html, isAVSite = useAvHomeLayout, loggedIn = loggedIn)

    override fun loadFilterOptions() = VideoSearchOptions(
        genres = decodeComposeAsset<List<SearchOption>>(
            genreAsset,
        ).orEmpty(),
        tags = decodeComposeAsset<Map<String, List<SearchOption>>>("files/search_options/tags.json").orEmpty(),
        brands = decodeComposeAsset<List<SearchOption>>("files/search_options/brands.json").orEmpty(),
        sorts = decodeComposeAsset<List<SearchOption>>("files/search_options/sort_option.json").orEmpty(),
        durations = decodeComposeAsset<List<SearchOption>>("files/search_options/duration.json").orEmpty(),
        releaseDates = decodeComposeAsset<List<SearchOption>>("files/search_options/release_date.json").orEmpty(),
    )

    override fun search(request: VideoSearchRequest) = staleFirstFlow(
        readStale = {
            if (!request.canUseBrowseCache) return@staleFirstFlow null
            withContext(ioDispatcher) {
                val endpoint = VideoSiteRequest(id)
                val key = cacheKeyFor("discover", id, endpoint.baseUrl, endpoint.userId)
                val html = readCachedHtml(key) ?: return@withContext null
                (Parser.hanimeSearch(html) as? PageLoadingState.Success)?.info
            }
        },
        network = NetworkRepo.getHanimeSearchResult(id, request),
    )

    override fun loadVideo(videoCode: String) = NetworkRepo.getHanimeVideo(videoCode, id)
}
