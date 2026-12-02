package lovehan1me.site

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.VideoSiteMirror
import lovehan1me.core.constant.HanimeConstants
import lovehan1me.core.platform.rebuildSystemProxy
import lovehan1me.core.util.TagLocalizer
import lovehan1me.data.SettingsRepository
import lovehan1me.data.clearMemoryCookies
import lovehan1me.data.clearWebCookies
import lovehan1me.data.network.CsrfTokenProvider
import lovehan1me.data.network.ensureEchGateway
import lovehan1me.feature.video.PreviewCommentPrefetcher

/**
 * 数据源**热切换**的唯一入口。
 *
 * ---
 *
 * ### 它等价于上游的「改配置 + restart(killProcess = true)」
 *
 * 上游（Han1meViewer）切站靠重启进程来清状态。已核对
 * `references/Han1meViewer-main/.../utils/ActivityManager.kt:13-21`：
 *
 * ```kotlin
 * fun restart(killProcess: Boolean = true) {
 *     ...startActivity(launchIntent)   // 只是重新拉起 Activity
 *     if (killProcess) exitProcess(0)  // 然后杀进程
 * }
 * ```
 *
 * **通篇没有一行碰 Room / DataStore / 磁盘缓存** —— 所以重启清掉的只有**进程内状态**
 * （重启后读写的是同一份文件）。本对象做的事就是：**在进程内把那些状态逐个重建掉**，
 * 效果等价于一次重启，但不退进程、不用等冷启动、也不会出现「起一下就被自己杀掉」的观感。
 *
 * ### 执行顺序不能换
 *
 * 1. **先落配置** —— 站点地址由 service 每次请求实时解析，必须等 `update{}` 落定之后
 *    发起的新请求才会打到新站；
 * 2. **再刷新代理系统属性** —— `rebuildSystemProxy`（JVM 系统属性，让 WebView /
 *    HttpURLConnection 与 OkHttp 走同一出口）；
 * 3. **再清进程级站点凭据（登录态除外）** —— 内存 cookie、WebView cookie、CSRF token；
 * 4. **再清进程级缓存** —— 那些不以站点为键、跨站会串台的 object；
 * 5. **最后递增 [generation]** —— UI 侧据此重建 composition 与 ViewModelStore。
 *
 * ### 持久层为什么不动
 *
 * 与上游一致（依据同 `ActivityManager.kt:13-21`：重启不清任何持久状态，故"等价于重启"
 * 就意味着持久层也该原样保留）：Room 四个库（历史 / 下载 / 收藏 / 打卡）、DataStore、
 * OkHttp 磁盘缓存、下载文件**全部保留**。实测两站 videoCode 数值区间重叠但内容互不覆盖
 * （hanime1 的 code 在 javchu 上返回 302），因此不会"点开看到另一个视频"，
 * 最坏只是列表里混着另一站的条目。跨站隔离是独立议题，不在热切换范围内。
 *
 * @see SiteIdentity
 */
object SiteSwitcher {

    private val _generation = MutableStateFlow(0)
    private val switchMutex = Mutex()

    /**
     * 数据源代次。每次切换完成 +1。
     *
     * UI 侧用它作 `key(...)` 重建整棵 composition、并换一套 `ViewModelStoreOwner`
     * （见 `App.kt`）—— 这一步就是"软重启"。
     */
    val generation: StateFlow<Int> = _generation.asStateFlow()

    /**
     * 切换到 [domain]（形如 `https://javchu.com/`）。
     *
     * @param domain 目标网域，来自网域下拉或「切换站点」按钮的解析结果。
     * @param mirror 为目标站点保存的镜像配置。省略时沿用目标站点已保存的配置。
     * @param onBeforeRecompose 在递增 [generation] **之前**执行的收尾动作
     *   （UI 侧用来撤下对话框等）。切换完成后才触发重组。
     */
    suspend fun switchTo(
        domain: String,
        mirror: VideoSiteMirror? = null,
        onBeforeRecompose: suspend () -> Unit = {},
    ) = switchMutex.withLock {
        val previous = SettingsRepository.domainName
        SettingsRepository.update { selectVideoSite(it, domain, mirror) }

        // 2) 复位"出口现实变了"的全部状态：[rebuildSystemProxy] 现在分两层——
        //    common 层归零各域熔断/择优健康度（跨平台，iOS 同样生效），
        //    平台层管 JVM 系统代理属性 + CDN 探测缓存 + DoH 冷却（见各自 KDoc）。
        //    + 确保 ECH 网关在运行（开着开关但进程死了，借切换复活）。
        //    站点地址由 service 每请求实时解析，切换不需要重建任何实例。
        rebuildSystemProxy()
        ensureEchGateway()

        resetSiteState(previous, domain)
        onBeforeRecompose()
        _generation.value++
    }

    /** 配置恢复修改来源时，与手动切站经过同一套状态重建。 */
    internal suspend fun applyExternalSettings(apply: suspend () -> Unit) = switchMutex.withLock {
        val previous = SettingsRepository.domainName
        try {
            apply()
        } finally {
            withContext(NonCancellable) {
                val current = SettingsRepository.domainName
                rebuildSystemProxy()
                if (SiteIdentity.videoSiteFor(previous).id != SiteIdentity.videoSiteFor(current).id) {
                    ensureEchGateway()
                    resetSiteState(previous, current)
                    _generation.value++
                }
            }
        }
    }

    private suspend fun resetSiteState(previous: String, domain: String) {
        // 3) 清进程级站点凭据，但**保留登录态**。
        //
        //    Hanime1 与 javchu 在目录中使用相同的账号分组；持久会话按分组保存。
        //    之前这里调 `logout()` 是登录丢失的根因 —— 它还跟"等价于重启"矛盾：
        //    上游杀进程根本不清 DataStore，登录本来就该留下来。
        //
        //    只清真正跟"这次进程状态"绑定的：内存 cookie（各端清法见 HanimeAccount，
        //    iOS 顺带把已持久化的 CF cookie 也洗掉 —— CF clearance 本来就按域签发，
        //    旧站的留着对新站无用）、WebView cookie。
        //    CSRF 按站交接（P0-4）：旧站 token 存槽、新站 token 装回，无则 null 等页面重抓，
        //    不再全局丢弃导致回切 419。会话若在新站恰好过期，走原来的登录过期路径重新登录，
        //    与正常过期一致。
        clearMemoryCookies()
        clearWebCookies()
        CsrfTokenProvider.stashForSwitch(previous, domain)

        // 4) 清进程级、非按站点分键的缓存
        TagLocalizer.invalidate()
        PreviewCommentPrefetcher.reset()
    }

    /**
     * 自动切换（轻量，B3-3b）：只改站点坐标 + 复位出口现实，**不递增 [generation]**。
     *
     * 与 [switchTo] 的四处刻意差异（见规划文档 §2.2）：
     * 1. **不动 `selectedBaseUrl`** —— 那是"回程目标"语义（上次离开番剧站时记下的），
     *    自动切换不该改写用户的回程意图；
     * 2. **不清 cookie** —— 登录态是全局 `loginCookie`（对新 host 自动注入），
     *    旧站 host-scoped cookie 存在各自 cookieMap 下天然隔离，清掉反而丢凭据；
     * 3. **不动 CSRF 槽位** —— `CsrfTokenProvider` 本就按站分槽，自动切换天然正确；
     * 4. **不递增 generation** —— 不重建 UI、不丢 nav 栈。用户正在看页面，不能因为
     *    后台换了个镜像就把界面推倒重来。
     *
     * 代价（诚实记录）：其他 VM 可能仍持旧站数据，直到它们各自重新加载。这与既有取舍同级
     * ——[switchTo] 的 KDoc 已声明"跨站隔离是独立议题，不在热切换范围内"。
     *
     * 调用约束：只由"当前域不可达"触发（见 [AutoMirrorSwitch]），且由发起方在切换后
     * 自行刷新当前内容；不做后台静默切换。
     */
    internal suspend fun autoSwitchTo(domain: String, expectedDomain: String): Boolean = switchMutex.withLock {
        val current = SettingsRepository.current
        val site = SiteCatalog.forDomain(expectedDomain) ?: return@withLock false
        if (current.domainName != expectedDomain || current.useCustomMirrorSite ||
            domain == expectedDomain || domain !in site.baseUrls
        ) {
            return@withLock false
        }

        SettingsRepository.update { it.copy(domainName = domain) }
        rebuildSystemProxy()
        ensureEchGateway()
        true
    }

    /**
     * 「切换站点」按钮的目标站点：
     *
     * - 当前在番剧站 → 去 AV 站（[HanimeConstants.AV_URL]）；
     * - 当前在 AV 站 → 回 [SettingsRepository.selectedBaseUrl]，即上次离开番剧站时记下的那个。
     *
     * 兜底：回程目标为空、或本身就指向 AV 站（老数据 / 异常配置）时退回番剧主站 ——
     * 否则会"点了没反应"。
     */
    fun resolveToggleTarget(): String {
        if (!SiteIdentity.isAvSite) return HanimeConstants.AV_URL
        val remembered = SettingsRepository.selectedBaseUrl
        return if (SiteIdentity.isAnimeSite(remembered)) remembered
        else SiteCatalog.Hanime1.primaryBaseUrl
    }

    /** 按 [resolveToggleTarget] 一键切换（「我的」页账号卡按钮的语义）。 */
    suspend fun toggle(onBeforeRecompose: suspend () -> Unit = {}) {
        switchTo(resolveToggleTarget(), onBeforeRecompose = onBeforeRecompose)
    }
}

internal fun selectVideoSite(settings: AppSettings, domain: String, mirror: VideoSiteMirror?): AppSettings {
    val previous = SiteIdentity.videoSiteFor(settings.domainName).id
    val target = SiteIdentity.videoSiteFor(domain).id
    val activeMirror = VideoSiteMirror(
        settings.useCustomMirrorSite, settings.customMirrorSite, settings.appendCustomMirrorPath,
    )
    val inactive = settings.inactiveVideoSiteMirrors
    val nextMirror = mirror ?: if (previous == target) activeMirror else inactive[target.value] ?: VideoSiteMirror()
    val nextInactive = if (previous == target) inactive else {
        inactive - target.value + (previous.value to activeMirror)
    }
    return settings.copy(
        domainName = domain,
        selectedBaseUrl = if (SiteIdentity.isAnimeSite(settings.domainName)) settings.domainName else settings.selectedBaseUrl,
        useCustomMirrorSite = nextMirror.useCustomMirrorSite,
        customMirrorSite = nextMirror.customMirrorSite,
        appendCustomMirrorPath = nextMirror.appendCustomMirrorPath,
        inactiveVideoSiteMirrors = nextInactive,
    )
}
