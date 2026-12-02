package lovehan1me.feature.library
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.SiteIdentity
import lovehan1me.core.platform.ioDispatcher

import lovehan1me.data.LocalListRepository
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.MyListItems
import lovehan1me.core.domain.state.PageLoadingState
import lovehan1me.core.domain.state.WebsiteState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 免登录本地"稍后再看"列表，数据来自 [LocalListRepository]。
 *
 * 本地列表**一次性加载全部**、没有分页：因此 [loadNextPage] 永远返回 `false`，
 * [refresh] 只是重新订阅本地源。
 */
class LocalWatchLaterSubViewModel(
    private val scope: CoroutineScope,
) : WatchLaterListController {
    private val siteId = SiteIdentity.currentVideoSite.id


    private val itemsStateFlow =
        MutableStateFlow<PageLoadingState<MyListItems<HanimeInfo>>>(PageLoadingState.Loading)
    private val itemsFlow = MutableStateFlow(emptyList<HanimeInfo>())
    private val deleteFlow = MutableSharedFlow<WebsiteState<Boolean>>()
    private val loadedPageCountFlow = MutableStateFlow(0)
    private val isLoadingMoreFlow = MutableStateFlow(false)
    private var loadJob: Job? = null

    override val watchLaterStateFlow: StateFlow<PageLoadingState<MyListItems<HanimeInfo>>> =
        itemsStateFlow.asStateFlow()
    override val watchLaterFlow: StateFlow<List<HanimeInfo>> = itemsFlow.asStateFlow()
    override val deleteMyWatchLaterFlow: SharedFlow<WebsiteState<Boolean>> = deleteFlow.asSharedFlow()
    override val loadedPageCount: StateFlow<Int> = loadedPageCountFlow.asStateFlow()
    override val isLoadingMore: StateFlow<Boolean> = isLoadingMoreFlow.asStateFlow()

    /** 本地列表没有分页，不存在"下一页"。 */
    override fun loadNextPage(): Boolean = false

    override fun refresh() {
        clearMyListItems()
        reload()
    }

    /** 订阅本地稍后再看源：一次性灌入全部条目并置 [PageLoadingState.NoMoreData]。 */
    private fun reload() {
        loadJob?.cancel()
        loadJob = scope.launch {
            LocalListRepository.observeWatchLater(siteId).collect { list ->
                itemsFlow.value = list
                loadedPageCountFlow.value = 1
                isLoadingMoreFlow.value = false
                itemsStateFlow.value = PageLoadingState.NoMoreData
            }
        }
    }

    override fun deleteMyWatchLater(videoCode: String, position: Int) {
        scope.launch(ioDispatcher) {
            runCatching {
                LocalListRepository.removeItem(LocalListRepository.WATCH_LATER_CODE, VideoKey(siteId, videoCode))
            }.onSuccess {
                deleteFlow.emit(WebsiteState.Success(true))
            }.onFailure {
                deleteFlow.emit(WebsiteState.Error(it))
            }
        }
    }

    override fun clearMyListItems() {
        loadJob?.cancel()
        loadJob = null
        itemsFlow.value = emptyList()
        itemsStateFlow.value = PageLoadingState.Loading
        loadedPageCountFlow.value = 0
        isLoadingMoreFlow.value = false
    }
}
