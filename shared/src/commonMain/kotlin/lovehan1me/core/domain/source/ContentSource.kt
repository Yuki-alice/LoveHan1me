package lovehan1me.core.domain.source

import kotlinx.coroutines.flow.Flow
import lovehan1me.core.domain.model.GetchuPreview
import lovehan1me.core.domain.model.GetchuPreviewDetail
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.HanimeVideo
import lovehan1me.core.domain.model.HomePage
import lovehan1me.core.domain.model.SearchOption
import lovehan1me.core.domain.state.PageLoadingState
import lovehan1me.core.domain.state.VideoLoadingState
import lovehan1me.core.domain.state.WebsiteState

internal interface ContentSource {
    val id: SiteId
}

internal interface HomePageSource : ContentSource {
    fun loadHome(includeCache: Boolean): Flow<StaleOrFresh<HomePage, WebsiteState<HomePage>>>
}

internal interface VideoSearchSource : ContentSource {
    fun loadFilterOptions(): VideoSearchOptions
    fun search(request: VideoSearchRequest): Flow<StaleOrFresh<List<HanimeInfo>, PageLoadingState<List<HanimeInfo>>>>
}

internal interface VideoDetailSource : ContentSource {
    fun loadVideo(videoCode: String): Flow<VideoLoadingState<HanimeVideo>>
}

internal interface ReleasePreviewSource : ContentSource {
    fun loadPreview(date: String): Flow<WebsiteState<GetchuPreview>>
    fun loadPreviewDetail(id: String): Flow<WebsiteState<GetchuPreviewDetail>>
}

internal data class VideoSearchOptions(
    val genres: List<SearchOption> = emptyList(),
    val tags: Map<String, List<SearchOption>> = emptyMap(),
    val brands: List<SearchOption> = emptyList(),
    val sorts: List<SearchOption> = emptyList(),
    val durations: List<SearchOption> = emptyList(),
    val releaseDates: List<SearchOption> = emptyList(),
)

/** 站点页码和筛选的请求快照。搜索开始后，界面修改筛选不会改变本次请求。 */
internal data class VideoSearchRequest(
    val page: Int,
    val query: String?,
    val genre: String?,
    val sort: String?,
    val broad: Boolean,
    val date: String?,
    val duration: String?,
    val tags: Set<String>,
    val brands: Set<String>,
) {
    val canUseBrowseCache: Boolean
        get() = page == 1 && query.isNullOrBlank() && genre == null && sort == null &&
            !broad && date == null && duration == null && tags.isEmpty() && brands.isEmpty()
}

internal sealed interface StaleOrFresh<out S, out F> {
    data class Stale<S>(val value: S) : StaleOrFresh<S, Nothing>
    data class Fresh<F>(val value: F) : StaleOrFresh<Nothing, F>
}

internal class ContentSourceRegistry(sources: List<ContentSource>) {
    private val sourcesById = sources.associateBy(ContentSource::id)

    init {
        require(sourcesById.size == sources.size) { "Content source IDs must be unique" }
    }

    inline fun <reified T : ContentSource> find(id: SiteId): T? = sourcesById[id] as? T

    inline fun <reified T : ContentSource> require(id: SiteId): T =
        requireNotNull(find<T>(id)) { "Source ${id.value} does not support ${T::class.simpleName}" }
}
