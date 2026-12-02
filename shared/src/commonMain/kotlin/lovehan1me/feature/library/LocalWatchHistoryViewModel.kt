package lovehan1me.feature.library

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flowOn
import lovehan1me.core.platform.ioDispatcher
import lovehan1me.core.util.LogUtil
import lovehan1me.data.DatabaseRepo
import lovehan1me.site.SiteIdentity
import lovehan1me.data.database.entity.WatchHistoryEntity
import lovehan1me.ui.foundation.launchSafely

internal class LocalWatchHistoryViewModel : ViewModel() {
    private val siteId = SiteIdentity.currentVideoSite.id
    val histories = DatabaseRepo.WatchHistory.loadAll(siteId)
        .catch { LogUtil.e("LocalWatchHistoryViewModel", "Unable to load watch history", it) }
        .flowOn(ioDispatcher)

    fun delete(history: WatchHistoryEntity) {
        launchSafely("LocalWatchHistoryViewModel.delete", ioDispatcher) {
            DatabaseRepo.WatchHistory.delete(history)
        }
    }

    fun deleteAll() {
        launchSafely("LocalWatchHistoryViewModel.deleteAll", ioDispatcher) {
            DatabaseRepo.WatchHistory.deleteAll(siteId)
        }
    }
}
