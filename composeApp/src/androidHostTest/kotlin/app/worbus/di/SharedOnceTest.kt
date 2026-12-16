package app.worbus.di

import java.util.concurrent.CountDownLatch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** B-386 review 5: Coil's factory and Koin ask for the main loader from two threads at start; one is built. */
class SharedOnceTest {
	@Test
	fun manyThreadsAskingAtOnceBuildOneAndGetTheSame() {
		val once = SharedOnce<Any>()
		val builds = AtomicInteger()
		val start = CountDownLatch(1)
		val got = CopyOnWriteArrayList<Any>()
		val threads = (1..16).map {
			thread {
				start.await()
				got += once.get { builds.incrementAndGet(); Thread.sleep(30); Any() }
			}
		}
		start.countDown()
		threads.forEach { it.join() }
		assertEquals(1, builds.get(), "one build")
		assertEquals(16, got.size)
		assertTrue(got.all { it === got[0] })
	}
}
