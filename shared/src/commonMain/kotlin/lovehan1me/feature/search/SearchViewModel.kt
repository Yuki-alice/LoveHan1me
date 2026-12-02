package lovehan1me.feature.search

import androidx.lifecycle.ViewModel
import lovehan1me.core.platform.ioDispatcher
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.SearchFilterSnapshot
import lovehan1me.core.domain.model.SearchOption
import lovehan1me.core.domain.model.SearchOption.Companion.flatten
import lovehan1me.core.domain.search.SearchHistoryEntry
import lovehan1me.core.domain.search.SearchRepository
import lovehan1me.core.domain.source.StaleOrFresh
import lovehan1me.core.domain.source.VideoSearchRequest
import lovehan1me.core.domain.source.VideoSearchSource
import lovehan1me.core.domain.state.PageLoadingState
import lovehan1me.core.domain.state.PagingGate
import lovehan1me.core.util.unsafeLazy
import lovehan1me.ui.foundation.launchSafely
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.update

/**
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2022/06/13 013 22:29
 */

/**
 * 搜索结果常驻上限（B3）。
 *
 * `_searchFlow` 原本无界累加：每翻一页就把新页并进旧列表、再对**整表** `distinctBy`，
 * 于是常驻内存随页数线性上涨，且单页成本也随累计量涨（翻到第 N 页时累计成本是平方级）。
 * 封顶后常驻内存封顶、单页成本恒定（上限 + 一页）。
 *
 * 取舍（有意为之，文档已记）：超出上限后**丢弃最早的一批**，用户往上翻会看不到最初几页。
 * 这是「封顶 vs 切 Paging3」里选前者的既定代价——后者改动量高一个量级。
 */
internal const val SEARCH_RESULT_LIMIT = 500

/**
 * 把新一页并入已有结果：先按 `videoCode` 去重，再按 [limit] 封顶（保最新）。
 *
 */
internal fun mergeSearchPage(
    prev: List<HanimeInfo>,
    incoming: List<HanimeInfo>,
    limit: Int = SEARCH_RESULT_LIMIT,
): List<HanimeInfo> =
    (prev + incoming).distinctBy(HanimeInfo::videoCode).takeLast(limit)

// P6c：SavedStateHandle（androidx）不可下沉 commonMain；nav3 @Serializable 路由不依赖它做参数传递，
// 原 state 持久化（进程死亡恢复查询/滚动）改普通属性，持久化接入推迟 P6d 导航层（债务记录）。
class SearchViewModel internal constructor(
    private val source: VideoSearchSource,
    private val repository: SearchRepository,
) : ViewModel() {

    private var page = 1

    /** 滚动位置用于返回恢复，保留在 ViewModel 内，不随滚动发射界面状态。 */
    var gridFirstVisibleItemIndex: Int = 0
    var gridFirstVisibleItemScrollOffset: Int = 0

    private val options by unsafeLazy(source::loadFilterOptions)
    val genres get() = options.genres
    val tags get() = options.tags
    val brands get() = options.brands
    val sortOptions get() = options.sorts
    val durations get() = options.durations
    val timeList get() = options.releaseDates

    private val state = MutableStateFlow(SearchUiState())
    internal val uiState = state.asStateFlow()
    private val filters: SearchFilters get() = state.value.filters
    private var searchJob: Job? = null

    internal fun onAction(action: SearchAction) {
        when (action) {
            SearchAction.LoadFirstPage -> startFirstPage()
            SearchAction.LoadNextPage -> loadNextPage()
            SearchAction.SubmitFilters -> submitFilters()
            is SearchAction.EditFilters -> state.update { it.copy(filters = action.edit(it.filters)) }
        }
    }

    /**
     * 分页闸门：判重 / 请求标识 / 作废，见 [PagingGate]。
     *
     * C 类修复的支点：**分页序列的唯一所有者**从 UI 回调挪回这里。此前
     * `SearchScreen` 的 `onLoadMore` 是 `{ viewModel.page++; executeSearch() }`，
     * 快速滑动可被连续触发，`page` 被连加、多个请求同时在途，且响应无差别并入列表。
     */
    private val pagingGate = PagingGate()

    /**
     * 第 1 页加载入口：新查询 / 改筛选 / 下拉刷新 / 首次进入。
     *
     * 先 [PagingGate.restart] 作废在途请求 —— 刷新必须**能打断**在途请求，
     * 不能被判重挡死，否则用户下拉时如果正好有翻页在跑，刷新就静默失效了。
     *
     * 顺带把 `page` 归 1 收进 VM：UI 不再持有分页序号。
     */
    private fun startFirstPage() {
        page = 1
        state.update { it.copy(status = PageLoadingState.Loading, items = emptyList()) }
        launchSearch(page = 1, token = pagingGate.restart())
    }

    /**
     * 加载下一页。**分页序列推进（`page` 自增 + 判重）全部收在这里。**
     *
     * @return 本次触发是否真的发起了加载；false = 已有在途请求，本次触发被判重丢弃。
     *   UI 不需要看这个返回值（它只管调用），返回它只为让行为可断言。
     */
    private fun loadNextPage() {
        // 判重：在途时直接丢弃本次触发。这就是"快速滑动只发一个请求"的那道闸。
        val token = pagingGate.tryBegin() ?: return
        page += 1
        launchSearch(page = page, token = token)
    }

    /** 页码和筛选值一并快照，旧请求作废后不能覆盖当前结果。 */
    private fun launchSearch(page: Int, token: PagingGate.Token) {
        val filters = filters
        val request = VideoSearchRequest(
            page = page,
            query = filters.query,
            genre = filters.genre,
            sort = filters.sort,
            broad = filters.broad,
            date = filters.date,
            duration = filters.duration,
            tags = tagFlatten(filters.tagMap),
            brands = brandFlatten(filters.brandMap),
        )
        searchJob?.cancel()
        searchJob = launchSafely("SearchViewModel.launchSearch") {
            try {
                var showedCachedPage = false
                flow { emitAll(source.search(request)) }
                    .catch { emit(StaleOrFresh.Fresh(PageLoadingState.Error(it))) }
                    .collect { update ->
                        if (!pagingGate.isCurrent(token)) return@collect
                        when (update) {
                            is StaleOrFresh.Stale -> {
                                val items = repository.markWatched(update.value)
                                if (!pagingGate.isCurrent(token)) return@collect
                                state.update {
                                    it.copy(status = PageLoadingState.Success(update.value), items = items)
                                }
                                showedCachedPage = true
                            }
                            is StaleOrFresh.Fresh -> {
                                val status = update.value
                                val previous = state.value
                                val base = if (previous.status is PageLoadingState.Loading) {
                                    emptyList()
                                } else {
                                    previous.items
                                }
                                val items = when (status) {
                                    is PageLoadingState.Success -> {
                                        val watched = repository.markWatched(status.info)
                                        mergeSearchPage(if (showedCachedPage) emptyList() else base, watched)
                                    }
                                    PageLoadingState.Loading -> emptyList()
                                    else -> base
                                }
                                if (!pagingGate.isCurrent(token)) return@collect
                                state.update { it.copy(status = status, items = items) }
                                if (status is PageLoadingState.Success) showedCachedPage = false
                            }
                        }
                    }
            } finally {
                pagingGate.finish(token)
            }
        }
    }

    fun recordSearch(query: String) {
        launchSafely("SearchViewModel.recordSearch", ioDispatcher) {
            repository.saveQuery(query)
        }
    }

    internal fun getSearchDate(): String? = filters.date

    /**
     * 发行日期的展示串：近似档（`approxTime` 存的是 wire key，如「過去 24 小時」）
     * 按 App 语言本地化；具体年月沿用 "YYYY 年 M 月" 拼法。
     *
     * 请求参数与快照存储仍用 [getSearchDate] 的 wire 值（服务端只认 key），
     * 条件 chips / 筛选块 / 历史卡的展示统一走这里。
     */
    fun displaySearchDate(): String? {
        val wire = getSearchDate() ?: return null
        return timeList.find { it.searchKey == wire }?.value?.takeIf { it.isNotBlank() } ?: wire
    }

    internal fun observeAdvancedHistory() = repository.observeAdvancedHistory()

    internal fun deleteAdvancedHistory(id: Long) {
        launchSafely("SearchViewModel.deleteAdvancedHistory", ioDispatcher) {
            repository.deleteAdvancedSearch(id)
        }
    }

    fun deleteSearchHistory(entry: SearchHistoryEntry) {
        launchSafely("SearchViewModel.deleteSearchHistory", ioDispatcher) {
            repository.deleteQuery(entry)
        }
    }

    fun loadAllSearchHistories(keyword: String? = null) = repository.observeHistory(keyword)

    fun deleteSearchHistoryByKeyword(query: String) {
        launchSafely("SearchViewModel.deleteSearchHistoryByKeyword", ioDispatcher) {
            repository.deleteByKeyword(query)
        }
    }

    private val searchSubmitted = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    internal val refreshTriggerFlow = searchSubmitted.asSharedFlow()

    private fun submitFilters() {
        val snapshot = currentFilterSnapshot().copy(query = filters.query)
        startFirstPage()
        searchSubmitted.tryEmit(Unit)
        launchSafely("SearchViewModel.saveAdvancedHistory", ioDispatcher) {
            repository.saveAdvancedSearch(snapshot)
        }
    }

    /** 筛选预设与高级搜索历史共用同一套快照格式。 */
    fun currentFilterSnapshot(): SearchFilterSnapshot = with(filters) {
        SearchFilterSnapshot(
            query = query?.takeIf { it.isNotBlank() },
            genre = genre,
            sort = sort,
            broad = broad,
            date = date,
            duration = duration,
            tags = tagMap.toWireFilterString(),
            brands = brandMap.toWireFilterString(),
        )
    }

    /** 选中项集合 → wire 层逗号串；空集合给 null（表示该维度无筛选）。 */
    private fun Map<*, Set<SearchOption>>.toWireFilterString(): String? =
        flatten().joinToString(",").ifBlank { null }

    /**
     * 把一份筛选快照恢复进搜索态。
     *
     * 参数从 `HanimeAdvancedSearchHistoryEntity` 放宽成 [SearchFilterSnapshot]（2026-09-16）：
     * 高级搜索历史与命名预设都先归约成快照，于是"恢复"只有这一份实现。
     * 新增筛选维度时改两处转换（`toSnapshot()` / [currentFilterSnapshot]）即可。
     */
    fun restoreSearchMap(snapshot: SearchFilterSnapshot) {
        page = 1
        val date = snapshot.date
        val approximate = date?.takeIf { it.contains("過去") }
        val exact = date?.takeIf { approximate == null }?.let { RELEASE_DATE.find(it) }
        state.update {
            it.copy(
                filters = SearchFilters(
                    query = snapshot.query,
                    genre = snapshot.genre,
                    sort = snapshot.sort,
                    year = exact?.groupValues?.get(1)?.toIntOrNull(),
                    month = exact?.groupValues?.get(2)?.toIntOrNull(),
                    approxTime = approximate,
                    broad = snapshot.broad,
                    duration = snapshot.duration,
                    tagMap = snapshot.tags?.takeIf(String::isNotBlank)
                        ?.let { mapOf("history" to it.toOptions()) }.orEmpty(),
                    brandMap = snapshot.brands?.takeIf(String::isNotBlank)
                        ?.let { mapOf(0 to it.toOptions()) }.orEmpty(),
                ),
            )
        }
    }

    private fun String.toOptions(): Set<SearchOption> =
        split(",").map { SearchOption(searchKey = it) }.toSet()

    private companion object {
        val RELEASE_DATE = Regex("""(\d+)\s*年(?:\s*(\d+)\s*月)?""")
    }
}
