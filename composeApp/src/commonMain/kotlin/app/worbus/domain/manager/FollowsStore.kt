package app.worbus.domain.manager

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Follow an artist (review M1): the caller's follows as this device holds them, and the guards that keep them the
 * caller's, pure so they are tested (`FollowsStoreTest`). [LbBotManager] owns one and publishes its flows.
 *
 * - **An account change drops everything** ([accountChanged]): the answer, the failure, and every read or write that
 *   left before it ([Ticket.epoch]), so one user's follows are never shown to the next.
 * - **A read that left before a write is not applied** ([Ticket.writes]): the write's echo is newer.
 * - **A code-less 404 or a 405** (an older lb-bot or hub, [FollowsRead.Older]) hides the feature until the next
 *   advert ([advert]).
 *
 * In memory only; nothing here is written to disk.
 */
class FollowsStore {
	private val _answer = MutableStateFlow<LbFollows?>(null)
	val answer: StateFlow<LbFollows?> = _answer.asStateFlow()

	private val _readFailed = MutableStateFlow(false)
	val readFailed: StateFlow<Boolean> = _readFailed.asStateFlow()

	private val _reading = MutableStateFlow(false)

	/** A read is in flight (B-564: the Follow control holds its place only then, as the desktop's `fetching`). */
	val reading: StateFlow<Boolean> = _reading.asStateFlow()

	fun readStarted() {
		_reading.value = true
	}

	fun readStopped() {
		_reading.value = false
	}

	private val _routesMissing = MutableStateFlow(false)
	val routesMissing: StateFlow<Boolean> = _routesMissing.asStateFlow()

	@Volatile
	private var account = ""

	@Volatile
	private var epoch = 0L

	@Volatile
	private var writes = 0L

	/** When a read or a write left: its answer is applied only while this still holds. */
	data class Ticket(val epoch: Long, val writes: Long)

	fun ticket(): Ticket = Ticket(epoch, writes)

	/** The signed-in account's name, as the hub says it; another name drops the answer and what is in flight. */
	fun accountChanged(name: String) {
		if (name == account) return
		account = name
		epoch++
		_answer.value = null
		_readFailed.value = false
	}

	/** A new advert: a server that answered "no such route" is asked again. */
	fun advert() {
		_routesMissing.value = false
	}

	/** A read's outcome; false when it was dropped (another account since, or a write landed after it left). */
	fun readEnded(ticket: Ticket, read: FollowsRead): Boolean {
		if (ticket.epoch != epoch || ticket.writes != writes) return false
		apply(read)
		return true
	}

	/** A write's outcome; false when it was dropped (another account since). */
	fun writeEnded(ticket: Ticket, write: FollowWrite): Boolean {
		if (ticket.epoch != epoch) return false
		when (write) {
			is FollowWrite.Done -> {
				writes++
				apply(FollowsRead.Answer(write.follows))
			}
			is FollowWrite.Failed -> if (write.error == LbBotManager.LbError.RouteUnknown) apply(FollowsRead.Older)
			is FollowWrite.Refused -> Unit
		}
		return true
	}

	private fun apply(read: FollowsRead) {
		when (read) {
			is FollowsRead.Answer -> {
				_answer.value = read.follows
				_readFailed.value = false
			}
			FollowsRead.Older -> {
				_routesMissing.value = true
				_answer.value = null
			}
			FollowsRead.Unavailable -> _readFailed.value = true
		}
	}
}
