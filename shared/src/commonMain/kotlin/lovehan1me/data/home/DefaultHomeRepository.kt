package lovehan1me.data.home

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import lovehan1me.core.domain.home.HomeConnectionMode
import lovehan1me.core.domain.home.HomePreferences
import lovehan1me.core.domain.home.HomeRepository
import lovehan1me.core.domain.home.HomeUpdate
import lovehan1me.core.domain.model.Announcement
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.HomePage
import lovehan1me.core.platform.performAccountLogout
import lovehan1me.core.platform.rebuildSystemProxy
import lovehan1me.data.AnnouncementRepository
import lovehan1me.data.AppUpdateChecker
import lovehan1me.data.SettingsRepository
import lovehan1me.core.domain.source.SiteId
import lovehan1me.data.sessionFor
import lovehan1me.data.network.CsrfTokenProvider
import lovehan1me.data.network.egress.ForceMode
import lovehan1me.site.AutoMirrorSwitch
import lovehan1me.site.SiteIdentity

internal class DefaultHomeRepository(private val siteId: SiteId) : HomeRepository {
    override val preferences
        get() = SettingsRepository.settings.map { it.toHomePreferences() }.distinctUntilChanged()

    override fun currentPreferences() = SettingsRepository.current.toHomePreferences()

    override suspend fun checkForUpdate(): HomeUpdate {
        val result = AppUpdateChecker.checkForUpdate()
        return HomeUpdate(result.updateInfo, result.announcement)
    }

    override suspend fun ignoreUpdate(versionCode: Int) {
        AppUpdateChecker.ignoreUpdate(versionCode)
    }

    override suspend fun visibleAnnouncements(legacy: Announcement?) =
        AnnouncementRepository.visibleFromCache(legacy)

    override suspend fun refreshAnnouncements(legacy: Announcement?) =
        AnnouncementRepository.load(legacy)

    override suspend fun markAnnouncementsRead(keys: Collection<String>) {
        SettingsRepository.markAnnouncementsRead(keys)
    }

    override suspend fun saveSession(page: HomePage) {
        if (SiteIdentity.currentVideoSite.id != siteId) return
        CsrfTokenProvider.csrfToken = page.csrfToken
        if (page.userId.isNotEmpty()) SettingsRepository.setSavedUserId(page.userId, siteId)
    }

    override suspend fun clearExpiredSession() {
        if (SiteIdentity.currentVideoSite.id == siteId) performAccountLogout()
    }

    override suspend fun evaluateMirrors() {
        AutoMirrorSwitch.run()
    }

    override suspend fun setConnectionMode(mode: HomeConnectionMode) {
        val forceMode = when (mode) {
            HomeConnectionMode.Automatic -> ForceMode.Auto
            HomeConnectionMode.Direct -> ForceMode.ForceDirect
            HomeConnectionMode.Gateway -> ForceMode.ForceGate
        }
        SettingsRepository.update { it.copy(egressForceMode = forceMode.name) }
        rebuildSystemProxy()
    }

    private fun AppSettings.toHomePreferences() = HomePreferences(
        usageNoticeAccepted = usageNoticeAccepted,
        isAlreadyLogin = sessionFor(siteId).isLoggedIn,
        alwaysShowUpdateCard = alwaysShowUpdateCard,
        isAvSite = SiteIdentity.isAvSite(domainName),
    )
}
