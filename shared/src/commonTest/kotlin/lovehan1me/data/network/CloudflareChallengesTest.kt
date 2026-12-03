package lovehan1me.data.network

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * 验证通过判定的唯一口径回归（纯函数，零 flake）。
 *
 * 钉住"精确 `cf_clearance`"：`cf_bm` 之类同前缀饼干不算通过，
 * 否则 iOS 验证窗会提前关闭、请求带着错钥匙再撞一次 403。
 */
class CloudflareChallengesTest {

    @Test
    fun `精确clearance才算通过`() {
        assertTrue(CloudflareChallenges.hasClearance(setOf("cf_clearance", "user_lang")))
    }

    @Test
    fun `同前缀的cf_bm不算通过`() {
        assertFalse(CloudflareChallenges.hasClearance(setOf("cf_bm", "user_lang")))
    }

    @Test
    fun `空集合不算通过`() {
        assertFalse(CloudflareChallenges.hasClearance(emptySet()))
    }

    @Test
    fun immediateVerificationResultIsObserved() = runTest {
        val url = "https://immediate-verify.example/data"
        val receiver = launch(start = CoroutineStart.UNDISPATCHED) {
            val challenge = CloudflareChallenges.requests.first { it.url == url }
            assertEquals("test-egress", challenge.egress)
            assertTrue(challenge.claimForUi())
            CloudflareChallenges.abandoned(challenge.host, "other-egress")
            CloudflareChallenges.passed(challenge.host, challenge.egress)
        }

        assertTrue(CloudflareChallenges.requestAndAwait(url, "test-egress", 5_000))
        receiver.join()
        assertFalse(CloudflareChallenges.requests.replayCache.single { it.url == url }.claimForUi())
    }
}
