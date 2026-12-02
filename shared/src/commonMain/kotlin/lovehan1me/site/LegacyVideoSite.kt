package lovehan1me.site

import io.ktor.http.Url
import lovehan1me.core.domain.source.SiteId

/** 历史记录中只有已知站点的 URL 可以确定来源。来源缺失时沿用 Hanime1。 */
internal fun legacyVideoSite(vararg urls: String): SiteId =
    urls.firstNotNullOfOrNull { raw ->
        runCatching { Url(if (raw.startsWith("//")) "https:$raw" else raw).host }.getOrNull()?.let(SiteCatalog::forDomain)?.id
    } ?: SiteId.Hanime1

/** Room 迁移使用的已知 javchu URL 判据。 */
internal fun javchuUrlSql(column: String) =
    listOf("https://", "http://", "//").flatMap { scheme ->
        listOf("javchu.com", "www.javchu.com").map { host ->
            "lower(trim($column)) GLOB '$scheme$host/*'"
        }
    }.joinToString(" OR ", prefix = "(", postfix = ")")
