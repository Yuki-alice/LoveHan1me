package lovehan1me.feature.home.preview.getchupreview

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import lovehan1me.core.domain.model.GetchuPreview
import lovehan1me.core.domain.source.ReleasePreviewSource
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.state.PageState
import lovehan1me.core.domain.state.WebsiteState
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class GetchuPreviewViewModelTest {
    @Test
    fun lateResponseForPreviousMonthCannotReplaceTheCurrentMonth() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val november = CompletableDeferred<Unit>()
        val december = CompletableDeferred<Unit>()
        val source = object : ReleasePreviewSource {
            override val id = SiteId("preview-fixture")
            override fun loadPreview(date: String) = flow {
                if (date == "202611") november.await() else december.await()
                emit(WebsiteState.Success(GetchuPreview(date, emptyList())))
            }

            override fun loadPreviewDetail(id: String) = error("No detail expected")
        }
        val viewModel = GetchuPreviewViewModel(source)
        try {
            viewModel.onAction(GetchuPreviewAction.LoadMonth("202611"))
            runCurrent()
            viewModel.onAction(GetchuPreviewAction.LoadMonth("202612"))
            runCurrent()

            december.complete(Unit)
            runCurrent()
            val expected = PageState.Success(GetchuPreview("202612", emptyList()))
            assertEquals(expected, viewModel.uiState.value.preview)

            november.complete(Unit)
            runCurrent()
            assertEquals(expected, viewModel.uiState.value.preview)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }
}
