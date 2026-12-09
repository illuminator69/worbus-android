package app.worbus.domain.manager.cast

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Real short deadlines: the repo has no kotlinx-coroutines-test, and a 100 ms wait is cheap. */
class ResolveQueueTest {
	@Test
	fun aResolveThatNeverAnswersDoesNotBlockTheNextFind() = runBlocking {
		val resolved = mutableListOf<String>()
		val timedOut = mutableListOf<String>()
		val q = ResolveQueue<String, String>(
			timeoutMs = 100,
			resolver = { if (it == "silent") awaitCancellation() else it },
			onResolved = { resolved += it },
			onTimeout = { timedOut += it }
		)
		val first = launch(Dispatchers.Default) { q.enqueue("silent") }
		delay(20)
		val second = launch(Dispatchers.Default) { q.enqueue("second") }
		withTimeout(5_000) { first.join(); second.join() }
		assertEquals(listOf("second"), resolved)
		assertEquals(listOf("silent"), timedOut)
	}

	@Test
	fun aCancelledDrainDoesNotLeaveTheQueueShut() = runBlocking {
		val resolved = mutableListOf<String>()
		val gate = CompletableDeferred<Unit>()
		val started = CompletableDeferred<Unit>()
		val q = ResolveQueue<String, String>(
			timeoutMs = 60_000,
			resolver = { if (it == "stuck") { started.complete(Unit); gate.await(); it } else it },
			onResolved = { resolved += it }
		)
		val first = launch(Dispatchers.Default) { q.enqueue("stuck") }
		withTimeout(5_000) { started.await() }
		assertTrue(q.isDraining())
		first.cancelAndJoin()
		assertFalse(q.isDraining())
		withTimeout(5_000) { q.enqueue("after") }
		assertEquals(listOf("after"), resolved)
	}

	@Test
	fun findsQueuedBehindOneAreAllResolved() = runBlocking {
		val resolved = mutableListOf<String>()
		val q = ResolveQueue<String, String>(100, { delay(10); it }, { resolved += it })
		val jobs = listOf("a", "b", "c").map { async(Dispatchers.Default) { q.enqueue(it) } }
		withTimeout(5_000) { jobs.forEach { it.await() } }
		assertEquals(listOf("a", "b", "c"), resolved.sorted())
	}

	@Test
	fun aResolverThatThrowsCostsOnlyItsOwnEntry() = runBlocking {
		val resolved = mutableListOf<String>()
		val failed = mutableListOf<String>()
		val q = ResolveQueue<String, String>(
			timeoutMs = 1_000,
			resolver = { if (it == "bad") throw IllegalStateException("boom") else it },
			onResolved = { resolved += it },
			onError = { item, _ -> failed += item }
		)
		withTimeout(5_000) { q.enqueue("bad"); q.enqueue("good") }
		assertEquals(listOf("good"), resolved)
		assertEquals(listOf("bad"), failed)
		assertFalse(q.isDraining())
	}
}
