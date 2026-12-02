package lovehan1me.site.hanime1

import lovehan1me.core.domain.source.SiteId
import lovehan1me.site.shared.HanimeWebContentSource

internal val Hanime1ContentSource = HanimeWebContentSource(
    id = SiteId.Hanime1,
    useAvHomeLayout = false,
    genreAsset = "files/search_options/genre.json",
)
