package lovehan1me.app.navigation.main

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import lovehan1me.feature.home.preview.getchupreview.GetchuPreviewDetailScreen
import lovehan1me.feature.home.preview.getchupreview.GetchuPreviewScreen
import lovehan1me.feature.home.preview.getchupreview.GetchuPreviewViewModel
import lovehan1me.app.sharedViewModel
import lovehan1me.app.AppFeatureFactory
import lovehan1me.site.SiteIdentity

// M2：自 `:app` 下沉（仅 viewModel() → sharedViewModel，签名不变）。

@Composable
fun GetchuPreviewRouteScreen(
    onBack: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
) {
    val viewModel = getchuPreviewViewModelOrBack(onBack) ?: return
    GetchuPreviewScreen(
        onBack = onBack,
        onNavigateToDetail = onNavigateToDetail,
        viewModel = viewModel,
    )
}

@Composable
fun GetchuPreviewDetailRouteScreen(
    route: GetchuPreviewDetailRoute,
    onBack: () -> Unit,
    onNavigateToDetail: (String) -> Unit,
    onNavigateToVideoUrl: (String) -> Unit,
) {
    val viewModel = getchuPreviewViewModelOrBack(onBack) ?: return
    GetchuPreviewDetailScreen(
        id = route.id,
        onBack = onBack,
        onNavigateToDetail = onNavigateToDetail,
        onNavigateToVideoUrl = onNavigateToVideoUrl,
        viewModel = viewModel,
    )
}

@Composable
private fun getchuPreviewViewModelOrBack(onBack: () -> Unit): GetchuPreviewViewModel? {
    val source = AppFeatureFactory.releasePreviewSource(SiteIdentity.currentVideoSite)
    if (source == null) {
        LaunchedEffect(Unit) { onBack() }
        return null
    }
    return sharedViewModel({ GetchuPreviewViewModel(source) })
}
