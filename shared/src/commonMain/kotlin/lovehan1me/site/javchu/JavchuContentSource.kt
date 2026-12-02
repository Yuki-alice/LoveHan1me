package lovehan1me.site.javchu

import lovehan1me.core.domain.source.SiteId
import lovehan1me.site.shared.HanimeWebContentSource

internal val JavchuContentSource = HanimeWebContentSource(
    id = SiteId.Javchu,
    useAvHomeLayout = true,
    genreAsset = "files/search_options/genre_av.json",
)
