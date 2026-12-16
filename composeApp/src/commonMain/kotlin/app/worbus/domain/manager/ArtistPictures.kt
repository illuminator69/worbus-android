package app.worbus.domain.manager

import app.worbus.util.CoverPlaceholder
import kotlinx.serialization.Serializable

/**
 * B-586: where an artist's picture comes from. A mirror of Worbus for desktop's
 * `src/renderer/features/photos/` (model/artist-picture.ts and model/picture-queue.ts): the same
 * rules, one batching machine, no second rule. Everything here is pure; [ArtistPictureManager]
 * drives it.
 */

/** Whether Navidrome holds a real picture for an artist, from the record it sent. */
enum class PictureHint { None, Real, Unknown }

/**
 * Navidrome hands EVERY artist a cover id and an image url, picture or not (it serves a grey avatar for the
 * ones it holds none of), so the url alone says little: a blank url is "none", and so is a cover id that
 * [CoverPlaceholder] has learned to be that avatar (the library's most-shared image hash). `null` for the
 * url is "the server did not say" (an older cache): trust the server, never replace, unless the cover id is
 * the avatar all the same.
 */
fun pictureHintOf(artistImageUrl: String?, coverArtId: String? = null): PictureHint = when {
	CoverPlaceholder.isPlaceholder(coverArtId) -> PictureHint.None
	artistImageUrl == null -> PictureHint.Unknown
	artistImageUrl.isBlank() -> PictureHint.None
	else -> PictureHint.Real
}

/**
 * The cover id (or absolute url, [app.worbus.ui.components.common.CoverArt] takes either) to draw.
 *  - owned, Navidrome holds a picture or says nothing: Navidrome's, always;
 *  - owned, Navidrome holds none: lb-bot's, else Deezer's, else Navidrome's placeholder (beats a hole);
 *  - not owned: lb-bot's, else Deezer's, else null.
 */
fun artistPictureFor(
	owned: Boolean,
	navidromeCoverArtId: String?,
	hint: PictureHint,
	lbImageUrl: String?,
	deezer: String?
): String? {
	if (owned) {
		if (hint == PictureHint.None) {
			val outside = lbImageUrl?.takeIf { it.isNotBlank() } ?: deezer?.takeIf { it.isNotBlank() }
			if (outside != null) return outside
		}
		return navidromeCoverArtId?.takeIf { it.isNotBlank() }
	}
	return lbImageUrl?.takeIf { it.isNotBlank() } ?: deezer?.takeIf { it.isNotBlank() }
}

/** Whether this artist's picture could come from Deezer at all, so the lookup should ask for it. */
fun artistNeedsDeezer(owned: Boolean, hint: PictureHint, lbImageUrl: String?): Boolean =
	if (owned) hint == PictureHint.None else lbImageUrl.isNullOrBlank()

/** [found] added to [current], newest last; past [max] names the oldest go (the queue's cache holds the same 5,000). */
fun mergePictures(current: Map<String, String>, found: Map<String, String>, max: Int = PictureQueue.CACHE_MAX): Map<String, String> =
	(LinkedHashMap(current).also { merged -> for ((k, v) in found) { merged.remove(k); merged[k] = v } })
		.let { merged -> if (merged.size <= max) merged else merged.entries.toList().takeLast(max).associate { it.key to it.value } }

/** `GET /lb/artist/pictures`: a url per exact name, `""` for "looked, none"; `partial` leaves names out. */
@Serializable
data class LbArtistPictures(
	val pictures: Map<String, String> = emptyMap(),
	val partial: Boolean = false
)

/** What a read of the route came to. A 404 (an older hub or lb-bot) stops the asking for the session. */
sealed interface PictureAnswer {
	data class Got(val pictures: Map<String, String>, val partial: Boolean) : PictureAnswer
	data class Failed(val status: Int) : PictureAnswer
}

/**
 * The batching behind artist photos: which names to ask for, in what batches.
 *  - names are wanted by what is on screen ([want] / [unwant]), never a whole list;
 *  - a batch is at most [BATCH] names, at most [IN_FLIGHT] batches run at once;
 *  - a name is asked once per expiry: an answer (a url or `""`) is remembered, so an artist with no
 *    picture anywhere is asked ONCE, then draws the placeholder (Review Focus 4);
 *  - a `partial` answer leaves names out; those stay wanted and go in the next batch;
 *  - a 404 is "unsupported" for the session: stop asking. Any other failure keeps the names wanted and
 *    waits 30 s, doubling to at most 10 minutes, back to 30 s after an answer.
 *
 * Not thread-safe: one caller at a time (the manager holds a lock).
 */
class PictureQueue {
	private data class Entry(val at: Long, val url: String)

	private val cache = HashMap<String, Entry>()
	private val wanted = LinkedHashSet<String>()
	private val holders = HashMap<String, Int>()
	private val inFlight = HashSet<String>()
	private var running = 0
	private var failures = 0
	private var retryAt = 0L

	var unsupported = false
		private set

	/** The remembered answer for [name]: a url, `""` (looked, none), or null (never asked / expired). */
	fun cached(name: String, now: Long): String? = cache[name]?.takeIf { now - it.at < EXPIRY_MS }?.url

	private fun fresh(name: String, now: Long) = cached(name, now) != null

	fun want(name: String, now: Long) {
		val n = name.trim()
		if (n.isEmpty() || unsupported || fresh(n, now)) return
		holders[n] = (holders[n] ?: 0) + 1
		wanted += n
	}

	fun unwant(name: String) {
		val n = name.trim()
		val left = (holders[n] ?: 1) - 1
		if (left > 0) holders[n] = left else holders.remove(n)
		if (left <= 0 && n !in inFlight) wanted.remove(n)
	}

	/** Milliseconds to wait before the next ask is allowed (0 = now). */
	fun waitMs(now: Long): Long = (retryAt - now).coerceAtLeast(0L)

	/** The next batch to ask, or null: nothing wanted, two already running, backing off, or unsupported. */
	fun takeBatch(now: Long): List<String>? {
		if (unsupported || running >= IN_FLIGHT || now < retryAt) return null
		val names = ArrayList<String>()
		val iterator = wanted.iterator()
		while (iterator.hasNext()) {
			val name = iterator.next()
			if (name in inFlight) continue
			if (fresh(name, now)) {
				iterator.remove()
				continue
			}
			names += name
			if (names.size >= BATCH) break
		}
		if (names.isEmpty()) return null
		inFlight += names
		running++
		return names
	}

	/** The batch [names] came back as [answer]. */
	fun answered(names: List<String>, answer: PictureAnswer, now: Long) {
		running--
		inFlight.removeAll(names.toSet())
		when (answer) {
			is PictureAnswer.Failed -> {
				if (answer.status == 404) {
					unsupported = true
					wanted.clear()
					return
				}
				// A second batch failing in the same window does not double it again.
				if (now >= retryAt) {
					val wait = minOf(BACKOFF_FIRST_MS shl failures.coerceAtMost(10), BACKOFF_MAX_MS)
					failures++
					retryAt = now + wait
				}
			}
			is PictureAnswer.Got -> {
				failures = 0
				retryAt = 0L
				for (n in names) {
					val url = answer.pictures[n]
					when {
						url != null -> { cache[n] = Entry(now, url); wanted.remove(n) }
						// A complete answer that omits a name records "looked, none".
						!answer.partial -> { cache[n] = Entry(now, ""); wanted.remove(n) }
					}
				}
				prune(now)
			}
		}
	}

	private fun prune(now: Long) {
		if (cache.size <= CACHE_MAX) return
		cache.entries.removeAll { now - it.value.at >= EXPIRY_MS }
		if (cache.size > CACHE_MAX) {
			val keep = cache.entries.sortedByDescending { it.value.at }.take(CACHE_MAX).map { it.key }.toSet()
			cache.keys.retainAll(keep)
		}
	}

	companion object {
		const val BATCH = 20
		const val IN_FLIGHT = 2
		const val EXPIRY_MS = 7L * 24 * 60 * 60 * 1000
		const val CACHE_MAX = 5000
		const val BACKOFF_FIRST_MS = 30_000L
		const val BACKOFF_MAX_MS = 10L * 60_000
	}
}

/** The HTTP-like status [PictureQueue] reads a failed ask by: 404 stops the asking, the rest backs off. */
fun pictureFailureStatus(error: LbBotManager.LbError): Int = when (error) {
	LbBotManager.LbError.RouteUnknown -> 404
	LbBotManager.LbError.Busy -> 502
	is LbBotManager.LbError.Rejected -> error.status
	else -> 0
}
