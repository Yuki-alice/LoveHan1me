package lovehan1me.app.navigation.main

import androidx.compose.runtime.Composable
import lovehan1me.core.domain.source.VideoKey
import lovehan1me.site.SiteIdentity
import lovehan1me.feature.home.WatchHistoryTabScreen
import lovehan1me.app.sharedViewModel
import lovehan1me.feature.library.LocalWatchHistoryViewModel
import lovehan1me.feature.library.OnlineWatchHistoryViewModel

@Composable
fun WatchHistoryRouteScreen(
    onBack: () -> Unit,
    onNavigateToVideo: (VideoKey) -> Unit,
) {
    val localViewModel = sharedViewModel(::LocalWatchHistoryViewModel)
    val onlineViewModel: OnlineWatchHistoryViewModel = sharedViewModel(::OnlineWatchHistoryViewModel)
    WatchHistoryTabScreen(
        localHistoriesFlow = localViewModel.histories,
        onlineItems = onlineViewModel.items,
        onlineState = onlineViewModel.state,
        onlineSort = onlineViewModel.selectedSort,
        onlineLoadedPageCount = onlineViewModel.loadedPageCount,
        onlineIsLoadingMore = onlineViewModel.isLoadingMore,
        onlineRefreshing = onlineViewModel::isRefreshing,
        onlineDeleteStateFlow = onlineViewModel.deleteFlow,
        onBack = onBack,
        onOpenLocalVideo = { onNavigateToVideo(it.videoKey) },
        onDeleteLocalHistory = localViewModel::delete,
        onDeleteAllLocalHistories = localViewModel::deleteAll,
        onOpenOnlineVideo = { onNavigateToVideo(VideoKey(SiteIdentity.currentVideoSite.id, it.videoCode)) },
        onDeleteOnlineVideo = onlineViewModel::deleteItem,
        onRefreshOnline = onlineViewModel::refresh,
        onLoadMoreOnline = onlineViewModel::loadNextPage,
    )
}
