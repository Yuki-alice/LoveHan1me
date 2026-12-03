package lovehan1me.app

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeUIViewController
import lovehan1me.core.platform.applyAppLanguage
import lovehan1me.data.SettingsRepository
import lovehan1me.data.datastore.DataStoreManager
import lovehan1me.app.navigation.main.PlatformScreens
import lovehan1me.app.web.CloudflareVerificationWebView
import lovehan1me.feature.player.IosVideoPageHost
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.stringResource
import platform.UIKit.UIViewController
import lovehan1me.Res
import lovehan1me.complete_cloudflare_verification_with_warning

/** Installs startup settings before the shell reads the Rust gateway configuration. */
fun prepareIosApp() {
    runCatching {
        runBlocking {
            DataStoreManager.initialize()
            SettingsRepository.install(DataStoreManager)
            // M5-2：语言在启动时应用（对齐 Android 的 AppLanguageManager.applyStoredLanguage）。
            // iOS 语义：写 AppleLanguages，**下次启动**才会被 Foundation 采纳 —— 见 actual 的 KDoc。
            applyAppLanguage(SettingsRepository.current.appLanguage)
        }
    }
}

fun MainViewController(): UIViewController {
    return ComposeUIViewController {
        App(
            // M5-5：CF 人机验证走系统 WebKit（WKWebView 直嵌），替代占位页
            platformScreens = PlatformScreens(
                // 阶段一⑨：iOS 画中画宿主（退后台自动进 PiP；桌面明确不做，见注释）
                videoPageHost = IosVideoPageHost,
                // 下载设置真页（路径只读展示 + 并发数；此前 NavPlaceholder 随 P7）。
                downloadSettings = {
                    lovehan1me.app.navigation.settings.DownloadSettingsRouteScreen()
                },
                // 「网络与下载」分类内嵌卡片（对齐上游内嵌）。
                downloadSettingsEmbedded = {
                    lovehan1me.app.navigation.settings.DownloadSettingsRouteScreen(
                        embedded = true,
                    )
                },
                cloudflare = { route ->
                    Column(modifier = Modifier.fillMaxSize()) {
                        Text(
                            text = stringResource(Res.string.complete_cloudflare_verification_with_warning),
                            modifier = Modifier.padding(12.dp),
                        )
                        CloudflareVerificationWebView(
                            url = route.url,
                            onVerificationPassed = { onBack() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize(),
                        )
                    }
                },
            ),
        )
    }
}
