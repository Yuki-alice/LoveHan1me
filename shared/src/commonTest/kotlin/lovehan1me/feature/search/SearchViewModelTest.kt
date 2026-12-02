package lovehan1me.feature.search

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.SearchFilterSnapshot
import lovehan1me.core.domain.search.AdvancedSearchHistoryEntry
import lovehan1me.core.domain.search.SearchHistoryEntry
import lovehan1me.core.domain.search.SearchRepository
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.StaleOrFresh
import lovehan1me.core.domain.source.VideoSearchOptions
import lovehan1me.core.domain.source.VideoSearchRequest
import lovehan1me.core.domain.source.VideoSearchSource
import lovehan1me.core.domain.state.PageLoadingState
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    @Test
    fun editingFiltersAndSearchingCancelsThePreviousRequest() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val oldResponseReady = CompletableDeferred<Unit>()
        val requests = mutableListOf<VideoSearchRequest>()
        val source = object : VideoSearchSource {
            override val id = SiteId("search-fixture")
            override fun loadFilterOptions() = VideoSearchOptions()
            override fun search(request: VideoSearchRequest) = flow {
                requests += request
                val query = checkNotNull(request.query)
                if (query == "previous") oldResponseReady.await()
                val item = HanimeInfo(title = query, coverUrl = "", videoCode = query, itemType = HanimeInfo.NORMAL)
                emit(StaleOrFresh.Fresh(PageLoadingState.Success(listOf(item))))
            }
        }
        val viewModel = SearchViewModel(source, TestSearchRepository)
        try {
            viewModel.onAction(SearchAction.EditFilters { copy(query = "previous") })
            viewModel.onAction(SearchAction.LoadFirstPage)
            runCurrent()

            viewModel.onAction(SearchAction.EditFilters { copy(query = "current") })
            viewModel.onAction(SearchAction.SubmitFilters)
            runCurrent()
            oldResponseReady.complete(Unit)
            runCurrent()

            assertEquals(listOf("previous", "current"), requests.map { it.query })
            assertEquals("current", viewModel.uiState.value.filters.query)
            assertEquals(listOf("current"), viewModel.uiState.value.items.map(HanimeInfo::videoCode))
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private object TestSearchRepository : SearchRepository {
        override fun observeHistory(keyword: String?) = flowOf(emptyList<SearchHistoryEntry>())
        override suspend fun saveQuery(query: String) = Unit
        override suspend fun deleteQuery(entry: SearchHistoryEntry) = Unit
        override suspend fun deleteByKeyword(query: String) = Unit
        override fun observeAdvancedHistory() = flowOf(emptyList<AdvancedSearchHistoryEntry>())
        override suspend fun saveAdvancedSearch(filters: SearchFilterSnapshot) = Unit
        override suspend fun deleteAdvancedSearch(id: Long) = Unit
        override suspend fun markWatched(items: List<HanimeInfo>) = items
    }
}
