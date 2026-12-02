package lovehan1me.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import lovehan1me.data.SettingsRepository
import lovehan1me.data.datastore.DataStoreManager
import lovehan1me.feature.onboarding.OnboardingWizard
import lovehan1me.app.navigation.main.CloudflareRoute
import lovehan1me.app.navigation.main.MainScaffold
import lovehan1me.data.network.CloudflareChallenges
import lovehan1me.app.navigation.main.PlatformScreens
import lovehan1me.app.crash.CRASH_PACKAGE_FILTER
import lovehan1me.app.crash.clearCrashReport
import lovehan1me.app.crash.takePendingCrashReport
import lovehan1me.app.crash.CrashScreen
import lovehan1me.app.navigation.main.VideoRoute
import lovehan1me.core.util.LogUtil
import lovehan1me.core.util.rememberCopyTextToClipboard
import lovehan1me.feature.home.homepage.HomePageViewModel
import lovehan1me.feature.home.homepage.HomeAction
import lovehan1me.app.navigation.main.MainNavigationViewModel
import lovehan1me.login_state_expired
import lovehan1me.site.SiteSwitcher
import lovehan1me.site.AutoMirrorSwitch
import lovehan1me.data.network.egress.setNetworkChangeHandler
import lovehan1me.ui.theme.HanimeTheme
import lovehan1me.ui.refresh.LocalPageRefreshHub
import lovehan1me.ui.refresh.PageRefreshHub
import lovehan1me.video.player.ui.support.ActiveInputSourceState
import lovehan1me.video.player.ui.support.LocalActiveInputSource
import lovehan1me.video.player.ui.support.trackActiveInputSource
import lovehan1me.app.sharedViewModel
import lovehan1me.core.util.AppToast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lovehan1me.Res
import lovehan1me.loading
import lovehan1me.ui.component.content.LoadingContent

/**
 * 三端共享的真入口。
 *
 * - 门控：首次启动向导（欢迎 → 使用须知 → 基础设置），完成后才进导航；
 *   老用户（已接受须知）直接进；
 * - 导航：`TopLevelBackStack<HanimeScreen>` + `SharedTopNavigation`；
 * - 外壳：**P2 起为 [MainScaffold]**（Compact 贴底 NavigationBar / Medium+ WideNavigationRail）。
 *   旧的 `PermanentNavigationDrawer` / `ModalNavigationDrawer` 双分支与
 *   `drawerContent` 平台注入槽位一并退役 —— 汉堡与抽屉不再是导航形态的一部分。
 * - 登录成功后经提升的 [HomePageViewModel] 刷新首页（与 `:app` `activity.viewModel`
 *   语义一致）。
 */
/**
 * 三段门控未过时的底衬：主题背景 + 加载指示。
 *
 * 刻意保持"哑"：不碰任何门控状态、不抢焦点、不显示进度百分比 ——
 * 它的唯一职责是别让用户在对话框出现前后看到一片空白/白底。
 */
@Composable
private fun StartupGateBackdrop() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        LoadingContent(message = stringResource(Res.string.loading))
    }
}

@Composable
fun App(
    onExit: () -> Unit = {},
    platformScreens: PlatformScreens = PlatformScreens(),
    /**
     * 性能探针（桌面 Main.kt 由 HAN1ME_AUTO_VIDEO 注入）：非空时首页就绪后
     * 自动压入 [VideoRoute]，无人工点击即可采集 PlayerTrace 全链路。
     * 正常运行为 null，零影响。
     */
    autoNavigateVideoCode: String? = null,
    /** 探针配套：进视频页后多久退出应用（毫秒），仅 [autoNavigateVideoCode] 非空时生效。 */
    autoNavigateExitAfterMs: Long = 150_000L,
    /**
     * 「刷新当前页面」的中转站。桌面入口要在**组合之外**（窗口级按键回调）派发刷新，
     * 没法读 CompositionLocal，所以由它自己建实例再传进来；其余端用默认值即可。
     */
    pageRefresh: PageRefreshHub = remember { PageRefreshHub() },
) {
    HanimeTheme {
        // M5-3：上次崩溃残留的报告优先展示（桌面/iOS 崩溃后进程已退出，
        // 只能在下次启动时告知）。Android 走 CrashActivity，通常无残留。
        var crashReport by remember { mutableStateOf(takePendingCrashReport()) }
        if (crashReport != null) {
            val copyText = rememberCopyTextToClipboard()
            CrashScreen(
                crashReport = crashReport ?: "",
                packageName = CRASH_PACKAGE_FILTER,
                onCopyLog = { copyText(crashReport ?: "") },
                onRestartApp = {
                    clearCrashReport()
                    crashReport = null
                },
                onExitApp = {
                    clearCrashReport()
                    onExit()
                },
            )
            return@HanimeTheme
        }

        // Toast 宿主刻意留在 `key(generation)` **之外**。
        // 它是进程级单例（`AppToast.Host` 内部持 SnackbarHostState），一旦被包进
        // key 作用域，切站重建 composition 时正在显示的提示会被一起销毁 ——
        // 而"切站成功"这类提示恰恰是切换动作的反馈，最不该在切换瞬间消失。
        AppToast.Host()

        val settingsLoaded by DataStoreManager.initialSettingsLoaded.collectAsStateWithLifecycle()
        if (!settingsLoaded) {
            StartupGateBackdrop()
            return@HanimeTheme
        }

        // ---- 软重启支点（详见 AppViewModelStore / SiteSwitcher）----
        // 1) 订阅代次：`SiteSwitcher.switchTo` 完成清理后 ++generation；
        // 2) `remember(generation)` 里把进程级 store 对齐到新代次（幂等 + 单调，
        //    因为 remember 的计算块在组合被取消后会重跑）；
        // 3) `key(generation)` 重建整棵 composition —— UI 侧的状态（含 nav 栈上各
        //    路由 VM 的按条目 store）全部重置；
        // 4) 把新 owner 提供给 LocalViewModelStoreOwner，使 `sharedViewModel(...)`
        //    解析到新一代的 App 级 VM。
        //
        // ⚠️ 这里**故意不写** `DisposableEffect { onDispose { storeOwner.viewModelStore.clear() } }`：
        //    Activity 的 `configChanges` 不覆盖 locale/uiMode/fontScale，这些变更会重建
        //    Activity（进程不死）→ composition 被 dispose → 若在此清 store，用户改个
        //    夜间模式就会丢掉整个 `mainBackStack`。store 的释放只走两条路：
        //    代次前进（`alignTo` 内清上一代）与进程退出。
        val generation by SiteSwitcher.generation.collectAsStateWithLifecycle()
        val storeOwner = remember(generation) { AppViewModelStore.alignTo(generation) }

        // 指针类型必须在**整个 App** 范围内被观察：下拉刷新靠它区分"鼠标滚轮过卷"与
        // "手指下拉"。此前只有播放器内部挂了观察，离开播放页后这份状态就停在最后一次的值上，
        // 用它做门控等于按"上次进播放器时用了什么"来决定首页能不能下拉。
        val activeInputSource = remember { ActiveInputSourceState() }

        CompositionLocalProvider(
            LocalActiveInputSource provides activeInputSource,
            LocalPageRefreshHub provides pageRefresh,
            LocalViewModelStoreOwner provides storeOwner,
        ) {
            // 观察点放在内容**之上**：父节点在 Initial 阶段先拿到指针事件。
            // trackActiveInputSource 只读不消费，不改变任何手势的判定结果。
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .trackActiveInputSource(activeInputSource),
            ) {
                key(generation) {
                    AppContent(onExit, platformScreens, autoNavigateVideoCode, autoNavigateExitAfterMs)
                }
            }
        }
    }
}

/**
 * `App()` 的主体内容 —— 抽出来的唯一目的是让 `key(generation)` 能整块包裹它
 * （含 `remember` 状态与 `LaunchedEffect`），从而在切站时彻底重置。
 */
@Composable
private fun AppContent(
    onExit: () -> Unit,
    platformScreens: PlatformScreens,
    autoNavigateVideoCode: String?,
    autoNavigateExitAfterMs: Long,
) {
    val homeViewModel: HomePageViewModel = sharedViewModel(AppFeatureFactory::home)
    // 复用 ViewModel 持有的回退栈：平台壳（Android intent 导航 / 返回键）与
    // 共享导航必须操作同一实例，否则会出现两套互不感知的栈。
    val backStack = sharedViewModel(::MainNavigationViewModel).backStack
    val scope = rememberCoroutineScope()

    // B3-3b：自动镜像切换的两处接线。
    // ① 网络变化 → 让 AutoMirrorSwitch 评估是否换镜像（装配幂等，随 generation 重建即覆盖）；
    // ② 切换发生后刷新当前内容 —— autoSwitchTo 刻意不递增 generation、不重建 UI，
    //    所以"切完没人管"会让用户看着旧站数据。当前页没登记刷新动作时退回刷新首页。
    val refreshHub = LocalPageRefreshHub.current
    LaunchedEffect(Unit) {
        setNetworkChangeHandler { AutoMirrorSwitch.run() }
        AutoMirrorSwitch.switched.collect {
            if (!refreshHub.refresh()) homeViewModel.onAction(HomeAction.Refresh)
        }
    }

    LaunchedEffect(homeViewModel) {
        homeViewModel.sessionExpiredMessage.collect { event ->
            event.message?.let(AppToast::error)
                ?: AppToast.error(getString(Res.string.login_state_expired))
        }
    }

    // CF 挑战统一恢复入口：NetworkRepo 判定挑战页时经总线送达，此处压栈各端
    // 既有验证 UI（桌面 CDP 弹窗 / iOS WKWebView / Android WebView）。
    // 去重按**域**：栈上已有同一个域的 CF 页才不再压（Android 拦截器链路自带开屏，
    // 重试失败才到这里）。不分域去重会把第二个站的挑战吞掉——请求挂在总线上
    // 等一个永远不会出现的验证窗，用户看到的是无限转圈。
    LaunchedEffect(backStack) {
        CloudflareChallenges.requests.collect { challenge ->
            val alreadyOpen = backStack.backStack.any {
                it is CloudflareRoute && it.host == challenge.host
            }
            if (!alreadyOpen) {
                backStack.add(CloudflareRoute(challenge.url, challenge.host))
            }
        }
    }

    var showOnboarding by remember { mutableStateOf(!SettingsRepository.usageNoticeAccepted) }
    var appAccessGranted by remember {
        mutableStateOf(SettingsRepository.usageNoticeAccepted)
    }

    if (appAccessGranted) {
        LaunchedEffect(Unit) { AppViewModel.initializeDownloads() }
        // 导航外壳：Bar / Rail 的选择、全屏路由（视频详情 / 设置）摘掉 chrome、
        // 内容宽度的测量与下发（扣除 Rail 占宽）全部收在 MainScaffold 内部。
        MainScaffold(
            backStack = backStack,
            homeViewModel = homeViewModel,
            platformScreens = platformScreens,
        )
    } else {
        // 首次启动向导未完成时，下面叠加向导页。
        // 此前这里**什么都不画** —— 用户看到的是"白窗 + 弹窗浮在半空"，
        // 分不清"应用在启动"还是"界面挂了"。给一层主题化底衬（不改门控语义）。
        StartupGateBackdrop()
    }

    // 性能探针：首页就绪后自动进视频详情页（见 App 参数 KDoc）。
    autoNavigateVideoCode?.let { code ->
        LaunchedEffect(code) {
            delay(4000)
            LogUtil.i("AutoVideoProbe", "进入视频页 $code")
            backStack.add(VideoRoute(code), launchSingleTop = true)
            delay(autoNavigateExitAfterMs)
            onExit()
        }
    }

    if (showOnboarding) {
        OnboardingWizard(
            onFinished = {
                scope.launch {
                    SettingsRepository.setUsageNoticeAccepted(true)
                    showOnboarding = false
                    appAccessGranted = true
                    homeViewModel.onAction(HomeAction.Initialize)
                }
            },
            onExit = onExit,
        )
    }
}
