package lovehan1me.feature.home.homepage

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import lovehan1me.core.domain.exception.LoginStateExpiredException
import lovehan1me.core.domain.home.HomeRepository
import lovehan1me.core.domain.home.LoadHomePage
import lovehan1me.core.domain.source.StaleOrFresh
import lovehan1me.core.domain.state.PageState
import lovehan1me.core.domain.state.WebsiteState
import lovehan1me.core.domain.state.dataOrNull
import lovehan1me.core.platform.currentEpochMillis
import lovehan1me.core.util.StartupTrace
import lovehan1me.ui.foundation.launchSafely

class HomePageViewModel internal constructor(
    private val loadHomePage: LoadHomePage,
    private val repository: HomeRepository,
) : ViewModel() {
    private val state = MutableStateFlow(HomeUiState(repository.currentPreferences()))
    internal val uiState = state.asStateFlow()

    private val sessionExpired = MutableSharedFlow<SessionExpiredMessage>()
    internal val sessionExpiredMessage = sessionExpired.asSharedFlow()

    private var homePageJob: Job? = null
    private var initializationJob: Job? = null
    private var announcementJob: Job? = null

    init {
        launchSafely("HomePageViewModel.preferences") {
            repository.preferences.collect { preferences ->
                state.update { it.copy(preferences = preferences) }
            }
        }
    }

    fun onAction(action: HomeAction) {
        when (action) {
            HomeAction.Initialize -> initialize()
            HomeAction.Reload -> loadPage(isRefresh = false)
            HomeAction.Refresh -> loadPage(isRefresh = true)
            is HomeAction.IgnoreUpdate -> ignoreUpdate(action.versionCode)
            is HomeAction.MarkAnnouncementsRead -> markAnnouncementsRead(action.keys)
            is HomeAction.ChangeConnectionMode -> launchSafely("HomePageViewModel.connectionMode") {
                repository.setConnectionMode(action.mode)
                loadPage(isRefresh = false)
            }
        }
    }

    private fun initialize() {
        if (!repository.currentPreferences().usageNoticeAccepted) return
        if (initializationJob?.isActive == true || !state.value.isCheckingForUpdate) return
        launchSafely("HomePageViewModel.autoMirror") { repository.evaluateMirrors() }
        initializationJob = launchSafely("HomePageViewModel.initialize") {
            StartupTrace.mark("home-update-check-start")
            val update = repository.checkForUpdate()
            StartupTrace.mark("home-update-check-end")
            val announcements = repository.visibleAnnouncements(update.announcement)
            state.update {
                it.copy(
                    isCheckingForUpdate = false,
                    availableUpdate = update.updateInfo,
                    updateAnnouncement = update.announcement,
                    announcements = announcements,
                )
            }
            refreshAnnouncements()
            if (update.updateInfo?.forceUpdate != true) loadPage(isRefresh = false)
        }
    }

    private fun ignoreUpdate(versionCode: Int) {
        val available = state.value.availableUpdate ?: return
        if (available.forceUpdate || available.versionCode != versionCode) return
        launchSafely("HomePageViewModel.ignoreUpdate") {
            repository.ignoreUpdate(versionCode)
            state.update { it.copy(availableUpdate = null) }
        }
    }

    private fun loadPage(isRefresh: Boolean) {
        if (!repository.currentPreferences().usageNoticeAccepted) return
        val current = state.value
        if (current.isCheckingForUpdate) {
            initialize()
            return
        }
        if (current.availableUpdate?.forceUpdate == true) return

        homePageJob?.cancel()
        val previousPage = current.page
        val previousData = previousPage.dataOrNull
        state.update {
            it.copy(
                page = when {
                    isRefresh && previousData != null -> PageState.Success(previousData, isRefreshing = true)
                    !isRefresh && previousPage !is PageState.Success -> PageState.Loading
                    else -> previousPage
                },
            )
        }
        val includeCache = !isRefresh && previousPage !is PageState.Success
        homePageJob = launchSafely("HomePageViewModel.loadPage") {
            StartupTrace.mark("home-fetch-start")
            val startedAt = currentEpochMillis()
            loadHomePage(includeCache).collect { item ->
                currentCoroutineContext().ensureActive()
                when (item) {
                    is StaleOrFresh.Stale -> {
                        state.update { it.copy(page = PageState.Success(HomeData(item.value))) }
                        StartupTrace.mark("home-content-ready")
                    }
                    is StaleOrFresh.Fresh -> when (val fresh = item.value) {
                        is WebsiteState.Error -> handlePageError(fresh.throwable)
                        is WebsiteState.Success -> {
                            state.update { it.copy(page = PageState.Success(HomeData(fresh.info))) }
                            StartupTrace.mark("home-content-ready")
                            StartupTrace.egress("home-fetch", startedAt)
                            if (isRefresh) refreshAnnouncements()
                        }
                        WebsiteState.Loading -> Unit
                    }
                }
            }
        }
    }

    private suspend fun handlePageError(error: Throwable) {
        if (error is LoginStateExpiredException) {
            sessionExpired.emit(SessionExpiredMessage(error.message))
        }
        state.update { it.copy(page = PageState.Error(error, it.page.dataOrNull)) }
    }

    private fun refreshAnnouncements() {
        announcementJob?.cancel()
        announcementJob = launchSafely("HomePageViewModel.refreshAnnouncements") {
            val announcements = repository.refreshAnnouncements(state.value.updateAnnouncement)
            currentCoroutineContext().ensureActive()
            state.update { it.copy(announcements = announcements) }
        }
    }

    private fun markAnnouncementsRead(keys: Collection<String>) {
        if (keys.isEmpty()) return
        launchSafely("HomePageViewModel.markAnnouncementsRead") {
            repository.markAnnouncementsRead(keys)
            val announcements = repository.visibleAnnouncements(state.value.updateAnnouncement)
            state.update { it.copy(announcements = announcements) }
        }
    }
}
