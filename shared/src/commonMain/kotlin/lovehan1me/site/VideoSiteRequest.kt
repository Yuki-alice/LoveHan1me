package lovehan1me.site

import kotlinx.coroutines.CancellationException
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.source.SiteId
import lovehan1me.data.SettingsRepository
import lovehan1me.data.sessionFor

/** 一次请求使用同一份设置。镜像重试重新取值，切到其他来源后停止。 */
internal class VideoSiteRequest(
    private val siteId: SiteId,
    settings: AppSettings = SettingsRepository.current,
) {
    init {
        if (SiteIdentity.videoSiteFor(settings.domainName).id != siteId) {
            throw CancellationException("Video source changed")
        }
    }

    val baseUrl = SettingsRepository.baseUrlFor(settings)
    val homeUrl = SettingsRepository.homeUrlFor(settings)
    private val session = settings.sessionFor(siteId)
    val loggedIn = session.isLoggedIn
    val userId = session.userId.takeIf { loggedIn }.orEmpty()
}
