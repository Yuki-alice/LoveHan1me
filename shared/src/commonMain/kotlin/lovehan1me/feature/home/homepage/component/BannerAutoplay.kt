package lovehan1me.feature.home.homepage.component

import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val IDLE_INTERVAL_MS = 5_000L

@Composable
internal fun BannerAutoplay(pager: PagerState, itemCount: Int, paused: Boolean) {
    if (paused || itemCount < 2 || LocalInspectionMode.current) return

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(pager, itemCount, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            val idlePages = snapshotFlow {
                pager.settledPage.takeUnless { pager.isScrollInProgress }
            }
            while (isActive) {
                val page = idlePages.awaitIdleBannerPage()
                val count = pager.pageCount
                if (count > 1 && pager.settledPage == page && !pager.isScrollInProgress) {
                    val next = (page + 1) % count
                    // A user gesture can cancel this animation without ending autoplay.
                    coroutineScope { launch { pager.animateScrollToPage(next) } }
                }
            }
        }
    }
}

internal suspend fun Flow<Int?>.awaitIdleBannerPage(): Int {
    while (true) {
        val page = filterNotNull().first()
        val changed = withTimeoutOrNull(IDLE_INTERVAL_MS) {
            first { it != page }
            true
        }
        if (changed == null) return page
    }
}
