package lovehan1me.site.getchu

import lovehan1me.core.domain.source.ReleasePreviewSource
import lovehan1me.core.domain.source.SiteId

internal object GetchuContentSource : ReleasePreviewSource {
    override val id = SiteId.Getchu

    override fun loadPreview(date: String) = GetchuNetworkRepo.getGetchuPreview(date)

    override fun loadPreviewDetail(id: String) = GetchuNetworkRepo.getGetchuPreviewDetail(id)
}
