package lovehan1me.feature.player

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import lovehan1me.feature.player.PlayerMpvOptions
import lovehan1me.feature.player.PlayerNetworkConfig

/**
 * 桌面 mpv 的**真实播放**冒烟（默认 skip，手工开启）。
 *
 * 为什么需要它：本轮定位到"页面能开、视频打不开（mpv_error=-13）"的根因是
 * **mpv 是独立原生网络栈，不继承 OkHttp 的代理**（实测同一流地址：
 * 直连 = `Connection was reset`；经 `127.0.0.1:7897` = **206** 0.3 秒）。
 * 这类结论只能在"真引擎 + 真流 + 真代理"下验证，纯逻辑单测证明不了。
 *
 * 默认 **skip**（未设环境变量时立即返回），因为它要联网、要起 mpv 原生库。
 *
 * 跑法（PowerShell）——注意必须先 `--stop`，否则新环境变量传不进已在运行的守护进程：
 * ```
 * $env:HAN1ME_MPV_LIVE_URL='https://vdownload.hembed.com/xxx-1080p.mp4?secure=...'
 * $env:HAN1ME_MPV_LIVE_PROXY='http://127.0.0.1:7897'
 * ./gradlew --stop
 * ./gradlew :shared:desktopTest --tests '*DesktopMpvPlaybackLiveTest*'
 * ```
 * `HAN1ME_MPV_LIVE_PROXY` 留空验证普通直连。可传入本地 HTTP 服务上的测试片源。
 */
class DesktopMpvPlaybackLiveTest {

    @Test
    fun playsProgressiveMedia() = verifyPlayback("HAN1ME_MPV_LIVE_URL")

    @Test
    fun playsHlsPlaylist() = verifyPlayback("HAN1ME_MPV_LIVE_HLS_URL")

    private fun verifyPlayback(variable: String) {
        val url = System.getenv(variable)?.takeIf { it.isNotBlank() }
        if (url == null) {
            println("[skip] 未设 $variable —— 跳过真实播放冒烟（见类 KDoc）")
            return
        }
        val proxy = System.getenv("HAN1ME_MPV_LIVE_PROXY")?.takeIf { it.isNotBlank() }
        println("[live] proxy=$proxy url=${url.take(90)}")

        val state = playAndWait(url, proxy)
        println("[live] phase=${state.phase} size=${state.videoWidth}x${state.videoHeight} err=${state.errorMessage}")
        assertEquals(
            PlaybackPhase.Ready,
            state.phase,
            "视频流未进入 Ready（proxy=$proxy）：${state.errorMessage}",
        )
    }

    /** 载入并等到 Ready/Error/超时，返回那一刻的状态。 */
    private fun playAndWait(url: String, proxy: String?): PlaybackEngineState = runBlocking {
        val engine = DesktopMpvPlaybackEngine(
            network = liveNetwork(proxy),
            mpvOptions = { PlayerMpvOptions() },
        )
        try {
            engine.load(PlaybackRequest(uri = url, playWhenReady = true))
            withTimeoutOrNull(30_000) {
                engine.state.first { it.phase == PlaybackPhase.Ready || it.phase == PlaybackPhase.Error }
            } ?: engine.state.value
        } finally {
            engine.release()
        }
    }
}

/**
 * live 冒烟用的网络配置：代理走环境变量直给，不读设置、不走网关
 * （Gate3-P1 后引擎构造必须显式传参，原 `mediaProxyUrl = { proxy }` 形参已删）。
 */
internal fun liveNetwork(proxy: String?): PlayerNetworkConfig = object : PlayerNetworkConfig {
    override val userAgent: String = "live-probe"
    override fun proxyUrlFor(mediaUri: String): String? = proxy
}
