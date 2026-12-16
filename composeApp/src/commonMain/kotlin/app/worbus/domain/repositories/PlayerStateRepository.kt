package app.worbus.domain.repositories

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import app.worbus.domain.models.DomainSong
import app.worbus.ui.core.PlayerUiState
import app.worbus.util.Logger
import kotlin.coroutines.cancellation.CancellationException

class PlayerStateRepository(
	private val preferences: DataStore<Preferences>
) {
	/**
	 * What was persisted, read once. Null is an answer, not "not loaded yet": nothing was
	 * persisted (a fresh install), or what was no longer decodes or cannot be read.
	 *
	 * This used to be a `StateFlow` that started null and stayed null in exactly those cases,
	 * and its one reader waited for the first non-null value (Q-049) — forever, with the code
	 * that persists the state queued behind that wait. So an install that began with nothing
	 * never saved a queue at all, and one whose state stopped decoding never replaced it.
	 *
	 * Off the caller's thread, as that flow's decode was: the blob holds the whole queue, and
	 * the caller is the player's view model on Main, during a cold start.
	 */
	suspend fun savedState(): PlayerUiState? = withContext(Dispatchers.Default) {
		val raw = try {
			preferences.data.first()[KEY_STATE]
		} catch (ex: CancellationException) {
			throw ex
		} catch (ex: Exception) {
			Logger.e("PlayerStateRepository", "failed to read state", ex)
			return@withContext null
		}
		decodePlayerState(raw).getOrElse {
			Logger.e("PlayerStateRepository", "failed to deserialise state", it)
			null
		}
	}

	suspend fun setState(value: PlayerUiState) {
		try {
			// Encoded off the main thread (I-041): the whole queue's songs go into the string, once a
			// second while playing, and the caller collects on the main dispatcher.
			val encoded = withContext(Dispatchers.Default) { playerStateJson.encodeToString(value) }
			preferences.edit { it[KEY_STATE] = encoded }
		} catch (ex: SerializationException) {
			Logger.e("PlayerStateRepository", "failed to serialise state", ex)
		} catch (ex: Exception) {
			Logger.e("PlayerStateRepository", "failed to save state", ex)
		}
	}

	/** B-414: a logout forgets the saved player state; the next account must not be handed this one's queue. */
	suspend fun clear() {
		try {
			preferences.edit { it.remove(KEY_STATE) }
		} catch (ex: CancellationException) {
			throw ex
		} catch (ex: Exception) {
			Logger.e("PlayerStateRepository", "failed to clear state", ex)
		}
	}

	private companion object {
		val KEY_STATE = stringPreferencesKey("player_state")
	}
}

private val playerStateJson = Json {
	ignoreUnknownKeys = true
}

/**
 * [raw] as it was persisted. A success holding null is "nothing persisted"; a failure is a
 * state this build can no longer decode. Kept apart from the repository so it runs in a test
 * (`PlayerStateRepositoryTest`); the caller does the logging.
 */
internal fun decodePlayerState(raw: String?): Result<PlayerUiState?> =
	runCatching { raw?.let { playerStateJson.decodeFromString<PlayerUiState>(it) } }

/**
 * What a launch puts back into the player: the [saved] state, paused — or nothing, when
 * nothing usable was saved, a queue is [current]ly loaded, or the player already holds items
 * ([playerItemIds], B-580: a media button or the shade's resume player started it through the
 * service with no UI, and the saved queue pushed over it would reload it, a gap in the music).
 * Restoring is for an empty player only; a queue somebody has started since the process came up
 * is never replaced by last session's.
 */
internal fun stateToRestore(
	saved: PlayerUiState?,
	current: PlayerUiState,
	playerItemIds: List<String> = emptyList()
): PlayerUiState? =
	saved
		?.takeIf { current.queue.isEmpty() && playerItemIds.isEmpty() }
		?.copy(isPaused = true, isLoading = false)

/** What the local player holds and is set to when the restore runs (B-580). */
data class PlayerHeld(
	val ids: List<String> = emptyList(),
	val shuffle: Boolean = false,
	val repeatMode: Int = 0,
	val speed: Float = 1f,
	/** The player's current item index and position in it. */
	val index: Int = 0,
	val positionMs: Long = 0L
)

/**
 * B-580: the UI state to take over when the service already loaded the saved queue before the view
 * model's restore ran. The queue and the rest come from [saved]; the modes (shuffle, repeat, speed) are
 * the PLAYER's, never the saved ones, so the screen does not claim a mode the player is not in (a
 * resume from the shade or a headset plays the saved queue in queue order). The play-or-pause state is
 * left to the first `updatePlaybackState`, which derives it from the player. Null when there is nothing
 * to adopt: the screen already shows a queue, nothing was saved, or the player holds some other queue.
 */
internal fun adoptedState(
	saved: PlayerUiState?,
	current: PlayerUiState,
	held: PlayerHeld
): PlayerUiState? =
	saved
		?.takeIf { current.queue.isEmpty() && held.ids.isNotEmpty() && it.queue.map { s -> s.id } == held.ids }
		?.copy(
			isLoading = false,
			isShuffleEnabled = held.shuffle,
			playOrder = null,
			repeatMode = held.repeatMode,
			playbackSpeed = held.speed
		)

/** The screen state rebuilt from the player's own items (null when Room lacks any), and how many Room could not give. */
internal class RebuiltQueue(val state: PlayerUiState?, val missing: Int)

/**
 * B-580 (N-A): when the player already holds a queue that is not the saved one (a browse play from
 * Android Auto or a headset started it with no UI), the screen shows THAT queue: the songs [known] to
 * Room, in the player's order, the current song and position the player has, and its shuffle, repeat
 * and speed ([adoptedState]'s rule). When any song is not in Room the screen is left empty and the count
 * says why: a shorter screen queue would put the screen's indices out of step with the player's, so the
 * current song would stop tracking and an index edit would hit the wrong row. Null when the screen
 * already shows a queue or the player holds none. Nothing is sent to the player.
 */
internal fun rebuiltFromPlayer(current: PlayerUiState, held: PlayerHeld, known: Collection<DomainSong>): RebuiltQueue? {
	if (current.queue.isNotEmpty() || held.ids.isEmpty()) return null
	val byId = known.associateBy { it.id }
	val queue = held.ids.mapNotNull { byId[it] }
	if (queue.size < held.ids.size) return RebuiltQueue(null, held.ids.size - queue.size)
	val playingId = held.ids.getOrNull(held.index)
	val index = queue.indexOfFirst { it.id == playingId }.takeIf { it >= 0 } ?: 0
	val durationMs = queue[index].duration.inWholeMilliseconds
	val progress = if (durationMs > 0) (held.positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
	val state = current.copy(
		queue = queue,
		currentSong = queue[index],
		currentIndex = index,
		progress = progress,
		isLoading = false,
		isShuffleEnabled = held.shuffle,
		playOrder = null,
		repeatMode = held.repeatMode,
		playbackSpeed = held.speed
	)
	return RebuiltQueue(state, 0)
}

/**
 * Whether the periodic save may write [state]. While the restore was skipped (the player holds a queue
 * that is not the saved one) and the screen's queue is still empty, the empty state would replace the
 * saved queue for good, so nothing is written; as soon as the screen holds a queue (the user started
 * one, or it was rebuilt from the player) saving resumes, and a later Clear queue saves its empty state.
 */
internal fun shouldPersistState(state: PlayerUiState, restoreSkipped: Boolean): Boolean =
	!(restoreSkipped && state.queue.isEmpty())

/** Where playback resumes: the saved queue, the index and the position in the current song. */
internal class ResumptionPlan(val songs: List<DomainSong>, val index: Int, val positionMs: Long) {
	val ids: List<String> get() = songs.map { it.id }
}

/**
 * B-580: what the app's own restore and the service's `onPlaybackResumption` both start from: the
 * [saved] queue, the current index (the first song when it points nowhere) and the position
 * (`progress` of that song's length). Null when nothing was saved or the queue is empty.
 */
internal fun resumptionPlan(saved: PlayerUiState?): ResumptionPlan? {
	if (saved == null || saved.queue.isEmpty()) return null
	val index = if (saved.currentIndex in saved.queue.indices) saved.currentIndex else 0
	val durationMs = saved.queue[index].duration.inWholeMilliseconds
	val positionMs = if (durationMs > 0) (saved.progress * durationMs).toLong() else 0L
	return ResumptionPlan(saved.queue, index, positionMs)
}

/**
 * B-437 (the owner, 2026-11-14: refresh the queue's songs' cover ids): the [state] with every queued song's
 * cover id as Room now holds it ([covers]: song id to cover id, from [SongRepository.observeCoverIds]), or
 * null when none differs. A song keeps the id it was queued with, and Navidrome's cover ids are versioned
 * (`al-<album>_<hash>`) and answered `immutable`, so a cover changed outside the app stayed old in the
 * queue, the player and the persisted queue, across restarts. A song Room does not hold (a preview, an
 * `ext:` row) is left alone; Room's null (the cover is gone) is taken as it is.
 */
internal fun withCurrentCovers(state: PlayerUiState, covers: Map<String, String?>): PlayerUiState? {
	if (covers.isEmpty()) return null
	var changed = false
	fun fresh(song: DomainSong): DomainSong {
		if (song.isExternal || !covers.containsKey(song.id)) return song
		val id = covers[song.id]
		if (id == song.coverArtId) return song
		changed = true
		return song.copy(coverArtId = id)
	}
	val queue = state.queue.map(::fresh)
	val current = state.currentSong?.let(::fresh)
	return if (changed) state.copy(queue = queue, currentSong = current) else null
}
