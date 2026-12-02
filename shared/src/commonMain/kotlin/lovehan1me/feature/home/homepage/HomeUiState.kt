package lovehan1me.feature.home.homepage

import lovehan1me.core.domain.home.HomeConnectionMode
import lovehan1me.core.domain.home.HomePreferences
import lovehan1me.core.domain.model.Announcement
import lovehan1me.core.domain.model.AppUpdateInfo
import lovehan1me.core.domain.state.PageState

sealed interface HomeAction {
    data object Initialize : HomeAction
    data object Reload : HomeAction
    data object Refresh : HomeAction
    data class IgnoreUpdate(val versionCode: Int) : HomeAction
    data class MarkAnnouncementsRead(val keys: Collection<String>) : HomeAction
    data class ChangeConnectionMode(val mode: HomeConnectionMode) : HomeAction
}

internal data class HomeUiState(
    val preferences: HomePreferences,
    val page: PageState<HomeData> = PageState.Loading,
    val isCheckingForUpdate: Boolean = true,
    val availableUpdate: AppUpdateInfo? = null,
    val updateAnnouncement: Announcement? = null,
    val announcements: List<Announcement> = emptyList(),
)

internal data class SessionExpiredMessage(val message: String?)
