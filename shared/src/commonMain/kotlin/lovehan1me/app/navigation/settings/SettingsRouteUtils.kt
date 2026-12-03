package lovehan1me.app.navigation.settings

import lovehan1me.cache_usage_summary
import lovehan1me.site.SiteCatalog
import lovehan1me.site.SiteIdentity
import lovehan1me.Res
import lovehan1me.core.util.formatFileSize
import org.jetbrains.compose.resources.getString

// P6d-4：自 :app SettingsRouteUtils.kt 拆分下沉——本文件只保留平台无关函数；
// Android 系统功能（Keyguard/AppOps/Intent 跳转）留在 :app SettingsPlatformUtils.kt。
// P6d-3-C2：context.getString→边界预解析。调用方（remember{} 内 plain builder）
// 无法调 @Composable/suspend，故字符串在 composable 层 stringResource 解析后以 String 传入。

fun buildDomainOptions(defaultLabel: String, alternativeLabel: String): List<Pair<String, String>> =
    SiteCatalog.videoSites.flatMap { site ->
        site.baseUrls.mapIndexed { index, url ->
            val host = SiteIdentity.toHostName(url)
            val label = if (index == 0) defaultLabel else alternativeLabel
            (if (site.baseUrls.size == 1) host else "$host ($label)") to url
        }
    }

suspend fun generateClearCacheSummary(size: Long): String {
    // 原实现为 androidx parseAsHtml 后被调用点 .toString()（span 从未实际生效），
    // 最终行为即"去 HTML 标签取纯文本"；CMP 1.12 ui-text 无跨平台 fromHtml，故直接等价去标签。
    // 模板 cache_usage_summary 仅含 <b> 对
    val raw = getString(Res.string.cache_usage_summary, size.formatFileSize())
    return Regex("<[^>]+>").replace(raw, "")
}

fun toDownloadCountLimitPrettyString(noLimitText: String, value: Int): String {
    return if (value == 0) noLimitText else value.toString()
}

/** 下载限速摘要：`0` = 不限速，否则按 SI 单位加 `/s`（如 `1 MB/s`）。 */
fun toDownloadSpeedPrettyString(noLimitText: String, bytesPerSecond: Long): String {
    return if (bytesPerSecond <= 0L) noLimitText else bytesPerSecond.formatFileSize() + "/s"
}

internal fun normalizeCustomMirrorSite(url: String): String? {
    val trimmed = url.trim().trimEnd('/')
    val uri = SimpleUri(trimmed)
    if (uri.scheme != "https" || uri.host.isNullOrBlank()) return null
    if (uri.query.isNotEmpty() || uri.fragment.isNotEmpty()) return null
    return url.trim()
}

/** A lenient parser shared by site settings and mirror validation. */
internal class SimpleUri(url: String) {
    private val beforeFragment = url.substringBefore('#')
    val fragment: String = url.substringAfter('#', "")
    val query: String = beforeFragment.substringAfter('?', "")
    private val beforeQuery = beforeFragment.substringBefore('?')
    private val schemeCandidate = beforeQuery.substringBefore("://", missingDelimiterValue = "")
    val scheme: String? = schemeCandidate.takeIf { it.isNotEmpty() && it.length < beforeQuery.length }?.lowercase()
    private val afterScheme = if (scheme != null) beforeQuery.substringAfter("://") else beforeQuery
    val authority: String = afterScheme.substringBefore('/')
    val host: String? = authority
        .substringAfterLast('@', authority)
        .substringBefore(':')
        .takeIf { it.isNotBlank() }
        ?.lowercase()
}
