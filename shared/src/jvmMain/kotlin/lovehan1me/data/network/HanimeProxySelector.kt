package lovehan1me.data.network

import lovehan1me.core.domain.model.ProxyMode
import lovehan1me.data.SettingsRepository
import lovehan1me.data.network.egress.DomainClass
import lovehan1me.data.network.egress.EgressPurpose
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.data.network.egress.classifyDomain
import lovehan1me.data.network.egress.currentForceMode
import lovehan1me.data.network.egress.GETCHU_HOST
import lovehan1me.data.network.egress.isRestrictedHost
import lovehan1me.data.network.egress.matchesProxyRule
import lovehan1me.data.network.egress.parseProxyRuleHosts
import okhttp3.internal.proxy.NullProxySelector
import java.io.IOException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/**
 * 受 [EhViewer_CN_SXJ 中 EhProxySelector](https://github.com/xiaojieonly/Ehviewer_CN_SXJ/blob/BiLi_PC_Gamer/app/src/main/java/com/hippo/ehviewer/EhProxySelector.java)
 * 的启发，本项目的 [HanimeProxySelector] 也采用同样的思路实现代理功能。
 *
 * Resolves system and app proxy settings for each destination.
 *
 * @project LoveHan1me
 * @author Yenaly Liew（上游原作者，见 NOTICE）
 * @time 2023/10/07 007 17:32
 */
// #issue-15: 添加系统代理功能
class HanimeProxySelector : ProxySelector() {

    /**
     * Retain the platform selector for when the process default points back to this wrapper.
     * Android can replace the process default when a PAC configuration changes.
     */
    private val alternative: ProxySelector = unwrapDefaultSelector() ?: NullProxySelector

    private fun unwrapDefaultSelector(): ProxySelector? = when (val current = getDefault()) {
        is HanimeProxySelector -> current.alternative
        else -> current
    }

    private fun systemProxySelector(): ProxySelector = unwrapDefaultSelector() ?: alternative

    companion object {
        // P6d-4：常量本体上移 commonMain（HProxyTypes），此处转发保持调用点零改动
        const val TYPE_DIRECT = HProxyTypes.TYPE_DIRECT
        const val TYPE_SYSTEM = HProxyTypes.TYPE_SYSTEM
        const val TYPE_HTTP = HProxyTypes.TYPE_HTTP
        const val TYPE_SOCKS = HProxyTypes.TYPE_SOCKS

        /** Shared by clients so connection reuse and route selection use stable selector objects. */
        val SHARED: HanimeProxySelector by lazy { HanimeProxySelector() }

        /**
         * 回环永不代理（HttpURLConnection/CDP 轮询/网关本地转发共用）。
         * 与 [select] 的判定同源，抽出来供系统属性（nonProxyHosts）对齐。
         */
        const val NON_PROXY_HOSTS = "localhost|127.*|[::1]"

        /**
         * Rules 模式下 JVM 全局路径（WebView / CDP）应绕开的**已知第三方**主机。
         *
         * 只能列"不走代理"的名单 —— `nonProxyHosts` 表达不了"仅受限域走代理"的白名单，
         * 所以这里是最佳努力：弹弹play 与更新/公告 CDN。自有 client 侧的分流更精确，
         * 由 [select] 按 host 判定。
         */
        private const val RULES_BYPASS_HOSTS =
            "api.dandanplay.net|hnm-1258664276.cos.ap-shanghai.myqcloud.com"

        private val ipv4Regex =
            Regex("^(([01]?\\d\\d?|2[0-4]\\d|25[0-5])\\.){3}([01]?\\d\\d?|2[0-4]\\d|25[0-5])$")

        fun validateIp(ip: String): Boolean {
            return ipv4Regex.matches(ip)
        }

        fun validatePort(port: Int): Boolean {
            return port in 0..65535
        }

        /**
         * #issue-39: 代理沒有應用到 WebView 上，只能通過此種方式來全局代理。
         *
         * 写两套键：
         * - 标准键（`http(s).proxyHost/Port`、`socksProxyHost/Port`、
         *   `http.nonProxyHosts`）：`DefaultProxySelector` 与 `HttpURLConnection`
         *   真正读的（此前只写 `proxySet/proxyHost/proxyPort`，JVM 根本不认，
         *   所谓"全局代理"实际未生效）；
         * -  legacy 键（`proxySet/proxyHost/proxyPort`）：保留，历史语义兼容。
         *
         * 回环恒进 `nonProxyHosts`：ECH 网关与 CDP 调试端口都在本机，
         * 开着 HTTP 代理时不能把它们也送往外部代理。
         */
        fun rebuildNetwork() {
            val properties = System.getProperties()
            val mode = runCatching { SettingsRepository.proxyMode }.getOrDefault(ProxyMode.Global)
            // "完全不走代理"由 ProxyType.Direct 表达（本类不做这层覆盖）——
            // 曾经这里有个 ProxyMode.Direct 分支把它再关一次，已删：那是第二个叫"直连"的开关，
            // 且与本行读取的 ProxyType 语义重合（见 AppSettings.ProxyMode 的 KDoc）。
            val type = SettingsRepository.proxyType
            // legacy 键（兼容）
            when (type) {
                TYPE_HTTP, TYPE_SOCKS -> {
                    properties["proxySet"] = true.toString()
                    properties["proxyHost"] = SettingsRepository.proxyIp
                    properties["proxyPort"] = SettingsRepository.proxyPort.toString()
                }

                else -> {
                    properties["proxySet"] = false.toString()
                    properties["proxyHost"] = ""
                    properties["proxyPort"] = ""
                }
            }
            // 标准键（真正生效）。Rules 模式把已知第三方也列入 bypass，让全局路径与
            // select() 的分流口径对齐（nonProxyHosts 只能列"不走代理"的名单，表达不了白名单）。
            val bypass = if (mode == ProxyMode.Rules) "$NON_PROXY_HOSTS|$RULES_BYPASS_HOSTS" else NON_PROXY_HOSTS
            properties["http.nonProxyHosts"] = bypass
            properties["https.nonProxyHosts"] = bypass
            when (type) {
                TYPE_HTTP -> {
                    properties["http.proxyHost"] = SettingsRepository.proxyIp
                    properties["http.proxyPort"] = SettingsRepository.proxyPort.toString()
                    properties["https.proxyHost"] = SettingsRepository.proxyIp
                    properties["https.proxyPort"] = SettingsRepository.proxyPort.toString()
                    properties.remove("socksProxyHost")
                    properties.remove("socksProxyPort")
                }

                TYPE_SOCKS -> {
                    properties["socksProxyHost"] = SettingsRepository.proxyIp
                    properties["socksProxyPort"] = SettingsRepository.proxyPort.toString()
                    properties.remove("http.proxyHost")
                    properties.remove("http.proxyPort")
                    properties.remove("https.proxyHost")
                    properties.remove("https.proxyPort")
                }

                else -> {
                    properties.remove("http.proxyHost")
                    properties.remove("http.proxyPort")
                    properties.remove("https.proxyHost")
                    properties.remove("https.proxyPort")
                    properties.remove("socksProxyHost")
                    properties.remove("socksProxyPort")
                }
            }
        }
    }

    override fun select(uri: URI?): MutableList<Proxy> =
        select(uri, domainClassForHost(uri?.host)?.let(::currentForceMode) ?: ForceMode.Auto)

    internal fun forPurpose(purpose: EgressPurpose): ProxySelector = purposeSelectors.getValue(purpose)

    private val purposeSelectors = EgressPurpose.entries.associateWith { purpose ->
        object : ProxySelector() {
            override fun select(uri: URI?): MutableList<Proxy> {
                val domain = classifyDomain(uri?.toString().orEmpty(), purpose)
                return select(uri, currentForceMode(domain))
            }

            override fun connectFailed(uri: URI?, address: SocketAddress?, failure: IOException?) {
                this@HanimeProxySelector.connectFailed(uri, address, failure)
            }
        }
    }

    private fun select(uri: URI?, force: ForceMode): MutableList<Proxy> {
        val host = uri?.host
        if (host == "127.0.0.1" || host == "localhost" || host == "[::1]" || host == "::1") {
            return mutableListOf(Proxy.NO_PROXY)
        }

        when (force) {
            ForceMode.ForceDirect -> return mutableListOf(Proxy.NO_PROXY)
            ForceMode.ForceProxy -> Unit // 落到下面按配置类型给代理（无可用代理时调度器已表空，到不了这里）
            else -> {
                // F5 规则分流：Rules 档只让受限域走代理（第三方恒直连）。
                // 默认 Global，保证未显式开启的用户行为零变化。
                // （"全直连"不在这里 —— 那是 ProxyType.Direct 的事，见 AppSettings.ProxyMode 的 KDoc。）
                if (runCatching { SettingsRepository.proxyMode }.getOrDefault(ProxyMode.Global) == ProxyMode.Rules &&
                    !restrictedForProxy(host)
                ) {
                    return mutableListOf(Proxy.NO_PROXY)
                }
            }
        }

        return configuredProxies(uri)
    }

    internal fun configuredProxies(uri: URI?): MutableList<Proxy> {
        val type = runCatching { SettingsRepository.proxyType }.getOrDefault(TYPE_SYSTEM)
        when (type) {
            TYPE_SYSTEM -> Unit
            TYPE_HTTP, TYPE_SOCKS -> explicitProxy(type)?.let { return mutableListOf(it) }
            else -> return mutableListOf(Proxy.NO_PROXY)
        }

        return runCatching {
            systemProxySelector().select(uri)
        }.getOrDefault(mutableListOf(Proxy.NO_PROXY))
    }

    private fun domainClassForHost(host: String?): DomainClass? {
        if (host.isNullOrBlank()) return null
        val h = host.lowercase()
        if (h == GETCHU_HOST) return DomainClass.Getchu
        val siteHost = runCatching { URI(SettingsRepository.baseUrl).host }.getOrNull()
        return if (isRestrictedHost(h) || (siteHost != null && siteHost.equals(h, ignoreCase = true))) {
            DomainClass.Hanime
        } else {
            DomainClass.ThirdParty
        }
    }

    /**
     * Rules 模式：该 host 是否受限（应走代理）。
     *
     * 已知 Hanime 四站 / getchu → 受限；此外把**当前站点**也算进来 ——
     * 自定义镜像是用户自己的域名，不在内置表里，但它与站点必须同出口。
     * 其余（弹弹play、更新/公告 CDN 等）一律第三方 → 直连。
     */
    private fun restrictedForProxy(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        if (isRestrictedHost(host)) return true
        val siteHost = runCatching { URI(SettingsRepository.baseUrl).host }.getOrNull()
        if (siteHost != null && siteHost.equals(host, ignoreCase = true)) return true
        // B2-3：用户追加的规则。原文**每次现解析** —— 与 proxyMode 一样是"每请求热读"，
        // 不引入 rebuild，于是"加一条域名并立即生效"才成立（否则用户还得重启）。
        return matchesProxyRule(host, parseProxyRuleHosts(SettingsRepository.proxyRuleHosts))
    }

    /**
     * 手填代理；null = 配置不完整（没填 IP/端口非法），调用方回退委托。
     * `select()` 按契约不应抛异常——解析失败同样回退，绝不把请求打断在这里。
     */
    private fun explicitProxy(type: Int): Proxy? {
        val ip = runCatching { SettingsRepository.proxyIp }.getOrNull() ?: return null
        val port = runCatching { SettingsRepository.proxyPort }.getOrNull() ?: return null
        if (ip.isBlank() || port !in 1..65535) return null
        // InetSocketAddress(String, int) 内部做惰性解析，不阻塞、不抛；
        // createUnresolved 进一步保证 select() 内零 DNS。
        val socketAddress = java.net.InetSocketAddress.createUnresolved(ip, port)
        return Proxy(
            if (type == TYPE_HTTP) Proxy.Type.HTTP else Proxy.Type.SOCKS,
            socketAddress
        )
    }

    override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
        runCatching { systemProxySelector().connectFailed(uri, sa, ioe) }
    }
}
