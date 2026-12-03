package lovehan1me.data.network

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

// Internal metadata between the Android Ktor engine and its OkHttp transport.
internal const val CF_EGRESS_HEADER = "X-LoveHan1me-Internal-Verification-Egress"

internal class CloudflareReplayEgress(val value: String) :
    AbstractCoroutineContextElement(CloudflareReplayEgress) {
    companion object Key : CoroutineContext.Key<CloudflareReplayEgress>
}

/**
 * Cloudflare 通过人机验证后签发的那枚 Cookie 名，三端共用一份。
 *
 * 验证流程靠它判定"这一轮过了"，HTTP 层靠它把 clearance 与其它 Cookie 分开处理
 * （clearance 只认持久化那一份，见 `HCookieJar.loadForRequest`）。两端各写一个字面量，
 * 任何一边打错都会静默失效，表现正是"验证过了还是 403"。
 */
const val CF_CLEARANCE_NAME = "cf_clearance"

/** Opens platform verification for a challenged request. Android also carries its connection route. */
data class CloudflareChallenge(
    val url: String,
    val host: String,
    val egress: String? = null,
) {
    private val opened = MutableStateFlow(false)

    // A new navigation collector can receive the same event from the shared flow's replay slot.
    internal fun claimForUi(): Boolean = opened.compareAndSet(expect = false, update = true)
}

object CloudflareChallenges {

    // Keep a challenge emitted before the first UI subscription.
    private val _requests = MutableSharedFlow<CloudflareChallenge>(replay = 1, extraBufferCapacity = 1)
    val requests: SharedFlow<CloudflareChallenge> = _requests.asSharedFlow()

    /**
     * 某个域的验证结局（[passed] / [abandoned]）。
     *
     * 为什么结局也要广播：等信号的请求最怕的不是失败，是**没人再管它**。
     * 用户把验证窗关掉之后，请求要一直挂到超时才报错，界面就定格在转圈上。
     */
    private sealed interface Outcome {
        val host: String
        val egress: String?

        data class Solved(override val host: String, override val egress: String?) : Outcome
        data class GivenUp(override val host: String, override val egress: String?) : Outcome
    }

    /** 验证结局。一次性事件、不留档：留档会让"上次过了"变成"这次不用验"。 */
    private val _outcomes = MutableSharedFlow<Outcome>(extraBufferCapacity = 16)

    /** URL → 主机名（小写、去端口）。全仓只有这一份，别处不要再拆字符串。 */
    fun hostOf(url: String): String = url
        .substringAfter("://", "")
        .substringBefore("/")
        .substringBefore(":")
        .lowercase()

    /**
     * 验证窗判定"过了"的唯一口径：必须见到精确的 [CF_CLEARANCE_NAME]。
     *
     * `cf_bm`（Bot Management 饼干）之类同前缀的不算 —— 拿它们当通过，
     * 请求带着去撞挑战只会再吃一次 403，表现即"验证过了还是不行"。
     */
    fun hasClearance(names: Collection<String>): Boolean = CF_CLEARANCE_NAME in names

    fun request(url: String, egress: String? = null) {
        val host = hostOf(url)
        if (host.isBlank()) return
        _requests.tryEmit(CloudflareChallenge(url, host, egress))
    }

    /** 由 clearance 写入口调用（`SettingsRepository.setCloudFlareCookie`），三端共用一条通知。 */
    fun passed(host: String, egress: String? = null) {
        _outcomes.tryEmit(Outcome.Solved(host.lowercase(), egress))
    }

    /**
     * 用户放弃这个域的验证（关掉验证窗 / 验证页出栈而没通过）。
     * 只叫醒等待方，不改任何凭据状态。
     */
    fun abandoned(host: String, egress: String? = null) {
        _outcomes.tryEmit(Outcome.GivenUp(host.lowercase(), egress))
    }

    /**
     * P0-3：结局是否属于该 host 的纯判定（可单测）。
     *
     * 与 `AppSettings.cfCookieKeyFor` 同一规则：精确命中，或子域以后缀命中父域；
     * 单段父域（TLD，如 `me`）永不命中——否则一条 `me` 的记录会叫醒整棵 .me 树。
     */
    internal fun outcomeMatchesHost(waitHost: String, outcomeHost: String): Boolean {
        val name = waitHost.lowercase()
        val parent = outcomeHost.lowercase()
        if (name == parent) return true
        if (!parent.contains('.')) return false
        return name.endsWith(".$parent")
    }

    /**
     * 等 [host] 的验证结局，最多 [timeoutMs]；超时或被放弃都返回 false。
     *
     * 父域通过也算通过（`www.x` 认 `x` 的 clearance），判定规则与
     * `AppSettings.kt` 的 `cfCookieKeyFor` 保持一致，否则会出现"cookie 能用但没人叫醒"。
     *
     * P0-3 / iOS 分片头专项注记：iOS 的 AVURLAsset 分片请求不经过 Ktor/Darwin，
     * 其 403 无法被 `ioRequest` 续跑。若某 m3u8 在 Android/桌面能播而 iOS 403，
     * 先看 `cfFailureFingerprint` 的 hasClearance，再走
     * `AVAssetResourceLoaderDelegate` 专项（另立项，需 AVFoundation 原生实现，
     * commonMain 只收敛判定语义，不在此硬塞平台代码）。
     */
    suspend fun awaitPassed(host: String, timeoutMs: Long): Boolean {
        val name = host.lowercase()
        return withTimeoutOrNull(timeoutMs) {
            _outcomes.first { outcomeMatchesHost(name, it.host) } is Outcome.Solved
        } ?: false
    }

    internal suspend fun requestAndAwait(url: String, egress: String?, timeoutMs: Long): Boolean {
        val host = hostOf(url)
        if (host.isBlank()) return false
        return withTimeoutOrNull(timeoutMs) {
            _outcomes.onSubscription { request(url, egress) }
                .first {
                    outcomeMatchesHost(host, it.host) &&
                        (egress == null || it.egress == null || egress == it.egress)
                } is Outcome.Solved
        } ?: false
    }
}
