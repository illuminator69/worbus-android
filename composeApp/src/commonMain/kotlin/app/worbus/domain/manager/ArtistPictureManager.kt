package app.worbus.domain.manager

import app.worbus.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock

/**
 * B-586: Deezer pictures for owned artists Navidrome holds none of, by exact name through the hub's
 * `GET /lb/artist/pictures`. One queue for the app: a screenful of rows is one batch, and a name is
 * asked once per expiry whatever the answer (so an artist with no picture anywhere draws its placeholder
 * from then on and nothing is asked in a loop). The rules are [PictureQueue]'s; this class only drives it.
 * Nothing is asked while no Worbus Server is set up, or when the hub does not serve the route.
 */
class ArtistPictureManager internal constructor(
	private val isServed: () -> Boolean,
	private val fetch: suspend (List<String>) -> PictureAnswer,
	private val scope: CoroutineScope,
	private val clockMs: () -> Long,
	private val settleMs: Long
) {
	constructor(lbBotManager: LbBotManager) : this(
		isServed = { lbBotManager.isConfigured && lbBotManager.advertisesRoute(ROUTE) },
		fetch = { names -> lbBotManager.artistPictures(names) },
		scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
		clockMs = { Clock.System.now().toEpochMilliseconds() },
		settleMs = SETTLE_MS
	)

	private val lock = Mutex()
	private val queue = PictureQueue()
	private var pumpScheduled = false

	private val _pictures = MutableStateFlow<Map<String, String>>(emptyMap())

	/** The urls found so far, by artist name; `""` is "looked, none". */
	val pictures: StateFlow<Map<String, String>> = _pictures.asStateFlow()

	private fun nowMs() = clockMs()

	/** Only while lb-bot is there and the hub serves the route: an older hub is never asked. */
	val served: Boolean
		get() = isServed()

	fun want(name: String) {
		if (!served) return
		scope.launch {
			lock.withLock { queue.want(name, nowMs()) }
			// A screenful of rows composes within a few frames: wait a moment so they go as one batch.
			schedulePump(settleMs)
		}
	}

	fun unwant(name: String) {
		scope.launch { lock.withLock { queue.unwant(name) } }
	}

	private suspend fun pump() {
		while (true) {
			val (batch, waitMs) = lock.withLock {
				val now = nowMs()
				queue.takeBatch(now) to queue.waitMs(now)
			}
			if (batch == null) {
				if (waitMs > 0) scheduleRetry(waitMs)
				return
			}
			scope.launch {
				val answer = try {
					fetch(batch)
				} catch (e: kotlinx.coroutines.CancellationException) {
					throw e
				} catch (e: Exception) {
					Logger.w("ArtistPictureManager", "artist pictures failed", e)
					PictureAnswer.Failed(0)
				}
				val found = lock.withLock {
					val now = nowMs()
					queue.answered(batch, answer, now)
					batch.mapNotNull { n -> queue.cached(n, now)?.let { n to it } }.toMap()
				}
				if (found.isNotEmpty()) _pictures.update { mergePictures(it, found) }
				pump()
			}
		}
	}

	/** One delayed pump at a time: a settle and a retry wait both end in the same [pump]. */
	private fun schedulePump(waitMs: Long) {
		scope.launch {
			if (!lock.withLock { if (pumpScheduled) false else { pumpScheduled = true; true } }) return@launch
			delay(waitMs)
			lock.withLock { pumpScheduled = false }
			pump()
		}
	}

	private fun scheduleRetry(waitMs: Long) = schedulePump(waitMs)

	internal companion object {
		const val SETTLE_MS = 150L
		const val ROUTE = "GET /lb/artist/pictures"
	}
}
