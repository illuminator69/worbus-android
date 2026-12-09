package app.worbus.domain.manager.cast

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * One resolve at a time (below API 34 a second `resolveService` in flight fails with
 * FAILURE_ALREADY_ACTIVE), each with a deadline (B-577).
 *
 * [resolver] is NsdManager in production and a stand-in in the test. If it never answers, the
 * deadline abandons it, [onTimeout] runs, and the next find goes on; before this a silent resolve
 * held `draining` for the life of the process and no speaker was ever added again. A resolver is
 * cancelled at its deadline, so it is where a registered listener is released (it sees the
 * cancellation). `draining` is reset in a `finally`, so a cancelled drain does not leave the queue shut.
 */
internal class ResolveQueue<T, R : Any>(
	private val timeoutMs: Long,
	private val resolver: suspend (T) -> R?,
	private val onResolved: (R) -> Unit,
	private val onTimeout: (T) -> Unit = {},
	private val onError: (T, Throwable) -> Unit = { _, _ -> }
) {
	private val mutex = Mutex()
	private val queue = ArrayDeque<T>()
	private var draining = false

	suspend fun enqueue(item: T) {
		mutex.withLock {
			queue.addLast(item)
			if (draining) return
			draining = true
		}
		drain()
	}

	/** For the test: whether a drain currently owns the queue. */
	internal suspend fun isDraining(): Boolean = mutex.withLock { draining }

	private suspend fun drain() {
		var clean = false
		try {
			while (true) {
				// Empty and "not draining" are decided under one lock, so a find that arrives
				// right now either is seen here or starts the next drain itself.
				val next = mutex.withLock {
					queue.removeFirstOrNull().also { if (it == null) draining = false }
				}
				if (next == null) { clean = true; return }
				val resolved = try {
					withTimeout(timeoutMs) { resolver(next) }
				} catch (e: TimeoutCancellationException) {
					onTimeout(next)
					null
				} catch (e: CancellationException) {
					throw e
				} catch (e: Exception) {
					// A resolver that throws costs its own entry only; the drain goes on (M-6).
					onError(next, e)
					null
				}
				try {
					resolved?.let(onResolved)
				} catch (e: CancellationException) {
					throw e
				} catch (e: Exception) {
					onError(next, e)
				}
			}
		} finally {
			if (!clean) withContext(NonCancellable) { mutex.withLock { draining = false } }
		}
	}
}
