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
	val speed: Float = 1f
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
