package lovehan1me.feature.home.homepage

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import lovehan1me.feature.home.homepage.component.awaitIdleBannerPage
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BannerAutoplayTest {
    @Test
    fun dragRestartsTimerEvenWhenPageDoesNotChange() = runTest {
        val pages = MutableStateFlow<Int?>(1)
        val ready = async { pages.awaitIdleBannerPage() }
        advanceTimeBy(4_999)
        assertFalse(ready.isCompleted)

        pages.value = null
        advanceTimeBy(10_000)
        assertFalse(ready.isCompleted)

        pages.value = 1
        advanceTimeBy(4_999)
        assertFalse(ready.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(ready.isCompleted)
        assertEquals(1, ready.await())
    }

    @Test
    fun switchingPagesRestartsTimer() = runTest {
        val pages = MutableStateFlow<Int?>(1)
        val ready = async { pages.awaitIdleBannerPage() }
        advanceTimeBy(4_000)

        pages.value = 2
        advanceTimeBy(4_999)
        assertFalse(ready.isCompleted)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(ready.isCompleted)
        assertEquals(2, ready.await())
    }
}
