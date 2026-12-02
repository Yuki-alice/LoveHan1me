package lovehan1me.site

import lovehan1me.core.domain.source.SiteId

object SiteCatalog {
    const val HANIME_ACCOUNT_SCOPE = "hanime1"

    val Hanime1 = VideoSiteConfig(
        id = SiteId.Hanime1,
        accountScope = HANIME_ACCOUNT_SCOPE,
        baseUrls = listOf(
            "https://hanime1.me/",
            "https://hanime1.com/",
            "https://hanimeone.me/",
        ),
        releasePreviewSourceId = SiteId.Getchu,
    )

    val Javchu = VideoSiteConfig(
        id = SiteId.Javchu,
        accountScope = HANIME_ACCOUNT_SCOPE,
        baseUrls = listOf("https://javchu.com/"),
    )

    val videoSites: List<VideoSiteConfig> = listOf(Hanime1, Javchu)

    fun byId(id: SiteId): VideoSiteConfig? = videoSites.firstOrNull { it.id == id }

    fun forDomain(domain: String): VideoSiteConfig? {
        val host = SiteIdentity.toHostName(domain).lowercase().removePrefix("www.")
        return videoSites.firstOrNull { site ->
            site.hostnames.any { it.lowercase().removePrefix("www.") == host }
        }
    }
}
