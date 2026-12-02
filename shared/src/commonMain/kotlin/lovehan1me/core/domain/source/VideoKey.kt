package lovehan1me.core.domain.source

import kotlinx.serialization.Serializable

@Serializable
data class VideoKey(val siteId: SiteId, val videoId: String)
