package lovehan1me.ui.component

import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshState
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import lovehan1me.ui.refresh.LocalPageRefreshHub
import lovehan1me.video.player.ui.support.LocalActiveInputSource

/** The touch gesture and the page refresh shortcut share a callback. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HanimePullRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    state: PullToRefreshState = rememberPullToRefreshState(),
    contentAlignment: Alignment = Alignment.TopStart,
    indicatorTopPadding: Dp = 0.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    val input = LocalActiveInputSource.current
    val scope = rememberCoroutineScope()
    val pullEnabled by rememberUpdatedState(enabled)
    val refreshing by rememberUpdatedState(isRefreshing)
    val refresh by rememberUpdatedState(onRefresh)
    val threshold = with(LocalDensity.current) { PullToRefreshDefaults.PositionalThreshold.toPx() }
    val gesture = remember(state, input, scope, threshold) {
        RefreshPull(
            state = state,
            scope = scope,
            triggerDistance = threshold / PullResistance,
            canDrag = { pullEnabled && !refreshing && input.latest == PointerType.Touch },
            onRefresh = { refresh() },
        )
    }
    LaunchedEffect(gesture, isRefreshing, enabled) {
        gesture.followRefreshState(isRefreshing)
    }
    val refreshHub = LocalPageRefreshHub.current
    DisposableEffect(refreshHub) {
        val registration = refreshHub.register { if (pullEnabled) refresh() }
        onDispose { refreshHub.unregister(registration) }
    }

    Box(
        modifier = modifier.nestedScroll(gesture),
        contentAlignment = contentAlignment,
    ) {
        content()
        PullRefreshIndicator(
            state = state,
            isRefreshing = isRefreshing,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = indicatorTopPadding)
                .zIndex(1f),
        )
    }
}

private const val PullResistance = 0.5f

private class RefreshPull(
    private val state: PullToRefreshState,
    private val scope: CoroutineScope,
    private val triggerDistance: Float,
    private val canDrag: () -> Boolean,
    private val onRefresh: () -> Unit,
) : NestedScrollConnection {
    private var pull = 0f
    private var indicatorMotion: Job? = null

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (available.y >= 0f || pull <= 0f || !accepts(source)) return Offset.Zero
        return track(available.y)
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
        if (available.y <= 0f || !accepts(source)) return Offset.Zero
        return track(available.y)
    }

    override suspend fun onPreFling(available: Velocity): Velocity {
        if (pull == 0f) return Velocity.Zero
        val trigger = canDrag() && pull >= triggerDistance
        settle(atThreshold = false)
        if (trigger) onRefresh()
        return Velocity(0f, available.y.coerceAtLeast(0f))
    }

    fun followRefreshState(refreshing: Boolean) {
        settle(refreshing)
    }

    private fun accepts(source: NestedScrollSource): Boolean {
        if (source != NestedScrollSource.UserInput) return false
        if (canDrag()) return true
        if (pull > 0f) settle(atThreshold = false)
        return false
    }

    private fun track(delta: Float): Offset {
        val previous = pull
        pull = (pull + delta).coerceIn(0f, triggerDistance * 2f)
        val fraction = pull / triggerDistance
        indicatorMotion?.cancel()
        indicatorMotion = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            state.snapTo(fraction)
        }
        return Offset(0f, pull - previous)
    }

    private fun settle(atThreshold: Boolean) {
        pull = 0f
        indicatorMotion?.cancel()
        indicatorMotion = scope.launch {
            if (atThreshold) state.animateToThreshold() else state.animateToHidden()
        }
    }
}

/**
 * 下拉指示器：距离分数经缓动映射为缩放，避免"刚拉一点点就蹦出整个进度圈"。
 *
 * 刷新期间恒为 1，不跟随手指 —— 松手后 `distanceFraction` 会回落到阈值附近，
 * 跟着它缩放会让指示器在刷新过程中缩一下。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PullRefreshIndicator(
    state: PullToRefreshState,
    isRefreshing: Boolean,
    modifier: Modifier = Modifier,
) {
    val scaleFraction = if (isRefreshing) {
        1f
    } else {
        LinearOutSlowInEasing.transform(state.distanceFraction).coerceIn(0f, 1f)
    }

    if (isRefreshing || scaleFraction > 0f) {
        Box(
            modifier = modifier.graphicsLayer {
                scaleX = scaleFraction
                scaleY = scaleFraction
            },
        ) {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
            )
        }
    }
}
