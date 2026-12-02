package lovehan1me.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import lovehan1me.core.domain.model.AccountSession
import lovehan1me.core.domain.model.AppSettings
import lovehan1me.core.domain.model.SettingsStore
import lovehan1me.core.domain.source.SiteId
import lovehan1me.data.datastore.migrateLegacySession
import lovehan1me.site.SiteCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SourceAccountSessionTest {
    @Test
    fun oldAccountIsSharedOnlyByHanimeSources() = runTest {
        val other = SiteId("other-site")
        val old = migrateLegacySession(true, "session=legacy", "42")
        assertEquals(setOf(SiteCatalog.HANIME_ACCOUNT_SCOPE), old.keys)
        val initial = AppSettings(accountSessions = old + (other.value to AccountSession(true, "session=other", "73")))
        SettingsRepository.install(TestStore(initial))
        assertEquals(initial.sessionFor(SiteId.Hanime1), initial.sessionFor(SiteId.Javchu))
        assertEquals("session=legacy", SettingsRepository.loginCookieFor("hanime1.me"))
        assertEquals("session=legacy", SettingsRepository.loginCookieFor("javchu.com"))
        assertEquals("", SettingsRepository.loginCookieFor("www.getchu.com"))
        assertEquals("", SettingsRepository.loginCookieFor("unrelated.example"))
        SettingsRepository.updateAccountSession(SiteId.Javchu) { AccountSession() }
        assertEquals("", SettingsRepository.loginCookieFor("hanime1.me"))
        assertEquals("session=other", SettingsRepository.current.sessionFor(other).cookie)
    }

    @Test
    fun sessionCookiesReachOnlyConfiguredMirrorHost() {
        val site = SiteCatalog.Javchu
        val initial = AppSettings(
            domainName = site.primaryBaseUrl,
            accountSessions = migrateLegacySession(true, "session=legacy", "42"),
            useCustomMirrorSite = true,
            customMirrorSite = "https://mirror.example/edge/",
        )
        SettingsRepository.install(TestStore(initial))
        assertTrue(SettingsRepository.isAlreadyLogin)
        assertEquals("session=legacy", SettingsRepository.loginCookieFor("mirror.example"))
        assertEquals("", SettingsRepository.loginCookieFor("mirror.example.attacker.invalid"))
    }

    private class TestStore(initial: AppSettings) : SettingsStore {
        override val settings = MutableStateFlow(initial)
        override suspend fun update(transform: (AppSettings) -> AppSettings) {
            settings.value = transform(settings.value)
        }
    }
}
