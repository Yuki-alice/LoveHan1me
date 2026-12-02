package lovehan1me.feature.home.preview.getchupreview

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.update
import lovehan1me.core.domain.model.GetchuPreview
import lovehan1me.core.domain.model.GetchuPreviewDetail
import lovehan1me.core.domain.source.ReleasePreviewSource
import lovehan1me.core.domain.state.PageState
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.ui.foundation.launchSafely

internal sealed interface GetchuPreviewAction {
    data class LoadMonth(val date: String) : GetchuPreviewAction
    data class LoadDetail(val id: String) : GetchuPreviewAction
}

internal data class GetchuPreviewUiState(
    val preview: PageState<GetchuPreview> = PageState.Loading,
    val details: Map<String, PageState<GetchuPreviewDetail>> = emptyMap(),
)

class GetchuPreviewViewModel internal constructor(
    private val source: ReleasePreviewSource,
) : ViewModel() {
    private val state = MutableStateFlow(GetchuPreviewUiState())
    internal val uiState = state.asStateFlow()

    private val previewCache = mutableMapOf<String, PageState<GetchuPreview>>()
    private val loadingDetails = mutableSetOf<String>()
    private var requestedMonth: String? = null
    private var previewJob: Job? = null

    internal fun onAction(action: GetchuPreviewAction) {
        when (action) {
            is GetchuPreviewAction.LoadMonth -> loadMonth(action.date)
            is GetchuPreviewAction.LoadDetail -> loadDetail(action.id)
        }
    }

    private fun loadMonth(date: String) {
        if (requestedMonth == date && previewJob?.isActive == true) return
        previewJob?.cancel()
        requestedMonth = date
        val cached = previewCache[date]
        state.update { it.copy(preview = cached ?: PageState.Loading) }
        if (cached != null) return

        previewJob = launchSafely("GetchuPreviewViewModel.loadMonth") {
            flow { emitAll(source.loadPreview(date)) }
                .catch { emit(WebsiteState.Error(it)) }
                .collect { result ->
                    currentCoroutineContext().ensureActive()
                    val page = result.toPageState()
                    if (page is PageState.Success) previewCache[date] = page
                    state.update { it.copy(preview = page) }
                }
        }
    }

    private fun loadDetail(id: String) {
        if (state.value.details[id] is PageState.Success || !loadingDetails.add(id)) return
        setDetailState(id, PageState.Loading)
        launchSafely("GetchuPreviewViewModel.loadDetail") {
            try {
                flow { emitAll(source.loadPreviewDetail(id)) }
                    .catch { emit(WebsiteState.Error(it)) }
                    .collect { result ->
                        currentCoroutineContext().ensureActive()
                        setDetailState(id, result.toPageState())
                    }
            } finally {
                loadingDetails.remove(id)
            }
        }
    }

    private fun setDetailState(id: String, page: PageState<GetchuPreviewDetail>) {
        state.update { it.copy(details = it.details + (id to page)) }
    }

    private fun <T> WebsiteState<T>.toPageState(): PageState<T> = when (this) {
        WebsiteState.Loading -> PageState.Loading
        is WebsiteState.Error -> PageState.Error(throwable)
        is WebsiteState.Success -> PageState.Success(info)
    }
}
