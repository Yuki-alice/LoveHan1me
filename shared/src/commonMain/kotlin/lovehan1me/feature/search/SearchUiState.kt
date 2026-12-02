package lovehan1me.feature.search

import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.SearchOption
import lovehan1me.core.domain.state.PageLoadingState

internal sealed interface SearchAction {
    data object LoadFirstPage : SearchAction
    data object LoadNextPage : SearchAction
    data object SubmitFilters : SearchAction
    data class EditFilters(val edit: SearchFilters.() -> SearchFilters) : SearchAction
}

internal data class SearchFilters(
    val query: String? = null,
    val genre: String? = null,
    val sort: String? = null,
    val year: Int? = null,
    val month: Int? = null,
    val approxTime: String? = null,
    val broad: Boolean = false,
    val duration: String? = null,
    val tagMap: Map<String, Set<SearchOption>> = emptyMap(),
    val brandMap: Map<Int, Set<SearchOption>> = emptyMap(),
) {
    val date: String?
        get() = approxTime ?: year?.let { year ->
            listOfNotNull("$year 年", month?.let { "$it 月" }).joinToString(" ")
        }
}

internal data class SearchUiState(
    val filters: SearchFilters = SearchFilters(),
    val status: PageLoadingState<List<HanimeInfo>> = PageLoadingState.Loading,
    val items: List<HanimeInfo> = emptyList(),
)
