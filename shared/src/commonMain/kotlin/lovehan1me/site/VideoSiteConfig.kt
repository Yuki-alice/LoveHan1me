package lovehan1me.site

import lovehan1me.core.domain.source.SiteId

/** 视频站点的入口与辅助来源。第一个入口是默认域名。 */
data class VideoSiteConfig(
    val id: SiteId,
    val baseUrls: List<String>,
    val accountScope: String = id.value,
    val releasePreviewSourceId: SiteId? = null,
) {
    val primaryBaseUrl: String get() = baseUrls.first()
    val hostnames: List<String> get() = baseUrls.map(SiteIdentity::toHostName)
}
