package lovehan1me.data

import lovehan1me.core.domain.model.AccountSession
import lovehan1me.core.domain.source.SiteId
import lovehan1me.data.network.CsrfTokenProvider
import lovehan1me.site.SiteCatalog
import lovehan1me.site.SiteIdentity

expect fun clearMemoryCookies()

expect fun clearWebCookies()

suspend fun logout() {
    val site = SiteIdentity.currentVideoSite
    SettingsRepository.updateAccountSession(site.id) { AccountSession() }
    SiteCatalog.videoSites.filter { it.accountScope == site.accountScope }
        .flatMap { it.hostnames }
        .forEach(CsrfTokenProvider::clearFor)
    CsrfTokenProvider.clearFor(SettingsRepository.baseUrl)
    CsrfTokenProvider.csrfToken = null
    clearMemoryCookies()
    clearWebCookies()
}

suspend fun login(cookies: String, siteId: SiteId = SiteIdentity.currentVideoSite.id) =
    SettingsRepository.updateAccountSession(siteId) { it.copy(isLoggedIn = true, cookie = cookies) }

suspend fun login(cookies: List<String>, siteId: SiteId = SiteIdentity.currentVideoSite.id) {
    login(cookies.joinToString(";") { it.substringBefore(';') }, siteId)
}
