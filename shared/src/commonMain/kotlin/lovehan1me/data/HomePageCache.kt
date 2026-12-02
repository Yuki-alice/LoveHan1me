package lovehan1me.data

import lovehan1me.core.domain.source.SiteId
import okio.ByteString.Companion.encodeUtf8

/** 首页及发现页第一页的缓存按页面、来源、请求入口与登录身份区分。 */
internal fun cacheKeyFor(page: String, site: SiteId, url: String, user: String): String {
    val digest = "$url\n$user".encodeUtf8().sha256().hex().take(32)
    return "$page-${site.value}_$digest"
}

/** 读缓存 HTML；null = 无缓存/不可用（调用方直接走网络）。 */
expect fun readCachedHtml(key: String): String?

/**
 * 写缓存 HTML（含同前缀旧 key 清理）；失败静默（缓存是加速项，不是正确性项）。
 * 清理按 key 前缀自理：`home_x` 只清 `home_*`，不碰 `discover_*`。
 */
expect fun writeCachedHtml(key: String, html: String)
