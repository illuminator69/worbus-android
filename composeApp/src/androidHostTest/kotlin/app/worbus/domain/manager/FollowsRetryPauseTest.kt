package app.worbus.domain.manager

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Ruling 29: a failed first follows read's retry waits its backoff, then waits while the app is in the background, and
 * fires only once it is in the foreground again.
 */
class FollowsRetryPauseTest {
	@Test
	fun theRetryPausesWhileTheAppIsInTheBackground() = runBlocking {
		val foreground = MutableStateFlow(false)
		val slept = mutableListOf<Long>()
		val job = launch { awaitFollowsRetry(4_000L, foreground) { slept += it } }
		repeat(5) { yield() }
		assertEquals(listOf(4_000L), slept, "the backoff is waited first")
		assertTrue(job.isActive, "in the background the retry does not fire")
		foreground.value = true
		job.join()
		assertFalse(job.isCancelled)
	}

	@Test
	fun inTheForegroundTheRetryFiresAfterItsBackoff() = runBlocking {
		val foreground = MutableStateFlow(true)
		val slept = mutableListOf<Long>()
		awaitFollowsRetry(1_000L, foreground) { slept += it }
		assertEquals(listOf(1_000L), slept)
	}
}
