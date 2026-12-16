package app.worbus.shared

import app.worbus.ui.core.PlayerUiState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * B-414: the 1 Hz saver and a logout's forget must not interleave. A sample taken before the logout can
 * reach the saver after the saved state was cleared; written then, it would hand the next account the last
 * one's queue. Both go through one lock, and a save re-reads the LIVE state under it: a queue the player no
 * longer holds is not written.
 */
internal class PlayerStateSaveGate {
	private val lock = Mutex()

	/** Writes [sampled] unless the player has meanwhile been emptied ([live] holds no queue). */
	suspend fun save(sampled: PlayerUiState, live: () -> PlayerUiState, write: suspend (PlayerUiState) -> Unit) {
		lock.withLock {
			if (sampled.queue.isNotEmpty() && live().queue.isEmpty()) return
			write(sampled)
		}
	}

	/** Runs [clear] (the player emptied, the saved state removed) with no save in flight or able to start. */
	suspend fun forget(clear: suspend () -> Unit) {
		lock.withLock { clear() }
	}
}
