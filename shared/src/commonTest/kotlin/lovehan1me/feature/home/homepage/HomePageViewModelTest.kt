package lovehan1me.feature.home.homepage

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import lovehan1me.core.domain.home.HomeConnectionMode
import lovehan1me.core.domain.home.HomePreferences
import lovehan1me.core.domain.home.HomeRepository
import lovehan1me.core.domain.home.HomeUpdate
import lovehan1me.core.domain.home.LoadHomePage
import lovehan1me.core.domain.model.Announcement
import lovehan1me.core.domain.model.HomePage
import lovehan1me.core.domain.source.HomePageSource
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.domain.source.StaleOrFresh
import lovehan1me.core.domain.state.PageState
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.feature.preview.fakeHomePage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class HomePageViewModelTest {
    @Test
    fun cachedContentCannotOverwriteSessionAndRefreshUsesFreshData() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val repository = TestHomeRepository()
        val cached = fakeHomePage.copy(userId = "cached")
        val fresh = fakeHomePage.copy(userId = "fresh")
        val networkReady = CompletableDeferred<Unit>()
        val requests = mutableListOf<Boolean>()
        val source = object : HomePageSource {
            override val id = SiteId("home-fixture")
            override fun loadHome(includeCache: Boolean) = flow {
                requests += includeCache
                if (includeCache) emit(StaleOrFresh.Stale(cached))
                networkReady.await()
                emit(StaleOrFresh.Fresh(WebsiteState.Success(fresh)))
            }
        }
        val viewModel = HomePageViewModel(LoadHomePage(source, repository), repository)
        try {
            viewModel.onAction(HomeAction.Initialize)
            runCurrent()
            assertEquals(emptyList(), requests)

            repository.preferences.value = repository.preferences.value.copy(usageNoticeAccepted = true)
            viewModel.onAction(HomeAction.Initialize)
            runCurrent()
            assertEquals(listOf(true), requests)
            val cachedState = assertIs<PageState.Success<HomeData>>(viewModel.uiState.value.page)
            assertEquals("cached", cachedState.info.page.userId)
            assertNull(repository.savedUser)

            viewModel.onAction(HomeAction.Refresh)
            runCurrent()
            assertEquals(listOf(true, false), requests)
            assertEquals(true, assertIs<PageState.Success<HomeData>>(viewModel.uiState.value.page).isRefreshing)

            networkReady.complete(Unit)
            runCurrent()
            val freshState = assertIs<PageState.Success<HomeData>>(viewModel.uiState.value.page)
            assertEquals("fresh", freshState.info.page.userId)
            assertEquals("fresh", repository.savedUser)
            assertEquals(false, freshState.isRefreshing)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class TestHomeRepository : HomeRepository {
        override val preferences = MutableStateFlow(HomePreferences(false, false, false, false))
        var savedUser: String? = null

        override fun currentPreferences() = preferences.value
        override suspend fun checkForUpdate() = HomeUpdate(null, null)
        override suspend fun ignoreUpdate(versionCode: Int) = Unit
        override suspend fun visibleAnnouncements(legacy: Announcement?) = emptyList<Announcement>()
        override suspend fun refreshAnnouncements(legacy: Announcement?) = emptyList<Announcement>()
        override suspend fun markAnnouncementsRead(keys: Collection<String>) = Unit
        override suspend fun saveSession(page: HomePage) {
            savedUser = page.userId
        }
        override suspend fun clearExpiredSession() = Unit
        override suspend fun evaluateMirrors() = Unit
        override suspend fun setConnectionMode(mode: HomeConnectionMode) = Unit
    }
}
