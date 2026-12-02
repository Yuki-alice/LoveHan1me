package lovehan1me.core.domain.home

import kotlinx.coroutines.flow.Flow
import lovehan1me.core.domain.model.Announcement
import lovehan1me.core.domain.model.AppUpdateInfo
import lovehan1me.core.domain.model.HomePage

internal data class HomePreferences(
    val usageNoticeAccepted: Boolean,
    val isAlreadyLogin: Boolean,
    val alwaysShowUpdateCard: Boolean,
    val isAvSite: Boolean,
)

enum class HomeConnectionMode {
    Automatic,
    Direct,
    Gateway,
}

internal data class HomeUpdate(
    val updateInfo: AppUpdateInfo?,
    val announcement: Announcement?,
)

/** 应用自己的首页状态和操作，与站点提供的内容分开。 */
internal interface HomeRepository {
    val preferences: Flow<HomePreferences>
    fun currentPreferences(): HomePreferences
    suspend fun checkForUpdate(): HomeUpdate
    suspend fun ignoreUpdate(versionCode: Int)
    suspend fun visibleAnnouncements(legacy: Announcement?): List<Announcement>
    suspend fun refreshAnnouncements(legacy: Announcement?): List<Announcement>
    suspend fun markAnnouncementsRead(keys: Collection<String>)
    suspend fun saveSession(page: HomePage)
    suspend fun clearExpiredSession()
    suspend fun evaluateMirrors()
    suspend fun setConnectionMode(mode: HomeConnectionMode)
}
