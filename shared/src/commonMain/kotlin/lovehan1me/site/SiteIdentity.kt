package lovehan1me.site

import lovehan1me.core.domain.source.SiteId
import lovehan1me.data.SettingsRepository

/** 站点身份取自网域设置。自定义镜像只负责提供请求地址。 */
object SiteIdentity {
    val currentVideoSite: VideoSiteConfig
        get() = videoSiteFor(SettingsRepository.domainName)

    internal fun videoSiteFor(domain: String): VideoSiteConfig =
        SiteCatalog.forDomain(domain) ?: SiteCatalog.Hanime1

    val isAvSite: Boolean get() = currentVideoSite.id == SiteId.Javchu

    fun isAvSite(domainName: String): Boolean = SiteCatalog.forDomain(domainName)?.id == SiteId.Javchu

    fun isAnimeSite(domainName: String): Boolean = SiteCatalog.forDomain(domainName)?.id == SiteId.Hanime1

    /**
     * 从网域里提取**用于展示的 host**（如 `https://javchu.com/` → `javchu.com`）。
     *
     * 只做轻量解析，不引 `Uri`/`URL`（commonMain 里没有统一实现）。取不到 host 时
     * 退回原串去掉协议前缀 —— 宁可显示得难看一点，也不要显示空白。
     */
    fun toHostName(domainName: String): String {
        val withoutScheme = domainName.trim()
            .substringAfter("://", domainName.trim())
        val host = withoutScheme.substringBefore('/')
        return host.substringBefore('?').ifBlank { domainName.trim() }
    }
}
