package app.worbus.ui.screens.external

import app.worbus.domain.manager.ClipAudio
import app.worbus.domain.manager.ClipOutcome
import app.worbus.domain.manager.LbBotManager.LbResult
import app.worbus.domain.manager.LbClip
import app.worbus.domain.manager.clipFindOutcome
import app.worbus.domain.manager.clipOutcome
import app.worbus.shared.ClipPlayer
import app.worbus.shared.ClipPlayerEvent
import app.worbus.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * One row's track as a clip find asks for it. The last five say which album and which recording it is, so
 * lb-bot can find the clip by identity instead of by names (clips by identity, 2026-11-21): the release
 * group, the release whose tracklist the row is from, the track's recording, and its disc and position as
 * a tiebreak. "" and 0 are "not known" (an lb-bot or a tracklist from before); a find sends only what is
 * known, and none of them is part of what a row *is* (the page's reset keys and the gaps box's keys).
 */
data class ClipTrack(
	val artist: String,
	val title: String,
	val album: String,
	val durationMs: Long?,
	val rgid: String = "",
	val release: String = "",
	val recording: String = "",
	val disc: Int = 0,
	val position: Int = 0
)

/** The two clip routes (`LbBotManager.clipFind` / `clipAudio`), as the controller asks them. */
interface ClipSource {
	suspend fun find(track: ClipTrack): LbResult<LbClip>
	suspend fun audio(id: String): LbResult<ClipAudio>
}

/**
 * The main player as a clip sees it. Everything goes through the LOCAL player only (correction 2: the
 * everyday pause routes to the active device when another one plays).
 */
interface ClipMain {
	/** This device's own player plays (or buffers to play) a local queue and no other device holds the session ([clipPausesMain]). */
	fun playingHere(): Boolean

	/** The local player is paused on a queue item. */
	fun pausedHere(): Boolean

	/** Another device holds the session. */
	fun remoteActive(): Boolean

	/** What the local player is on ([playingIdentity]). */
	fun identity(): String?

	fun pause()
	fun resume()

	/** Emits when the local player starts (paused to playing): the notification, a headset button, a transfer here. */
	val localStarts: Flow<Unit>

	/** Emits when another device takes the session. Never caused by the controller's own resume. */
	val remoteTakeovers: Flow<Unit>
}

/**
 * Clips, stage B (design §4): the album page's clip player and its hand-off with the main player, owned
 * by `ExternalAlbumViewModel` and released with it. Every decision is [nextClipState]'s; this runs its
 * effects, all on [scope]'s thread (the main thread: the main player's controller and the clip's
 * ExoPlayer both live there).
 *
 * The hand-off is spike A0's way 1 (ledger Ruling 12): the main player is paused through the local
 * player only, when this device plays and only once the clip's bytes are in (Ruling 13); the clip player
 * takes transient audio focus itself, and any loss of it stops the clip and resumes nothing. A run of
 * clips is one pause and one resume (Ruling 14), and the resume happens only to the queue item that was
 * paused, still paused, with no other device active (Ruling 15). Nothing here touches a queue, a saved
 * queue, a cast session, a scrobble or a hub frame of its own: the hub sees the main player's ordinary
 * paused and playing reports (correction 1).
 */
class ClipController(
	private val scope: CoroutineScope,
	private val player: ClipPlayer,
	private val main: ClipMain,
	private val source: ClipSource,
	/** A find answered 404: no clips on this server for the rest of the session. */
	private val onNoClipsHere: () -> Unit,
	/** Milliseconds on a monotonic clock (review finding 6: wall time jumps with NTP). */
	private val now: () -> Long
) {
	private val _state = MutableStateFlow(ClipState())
	val state: StateFlow<ClipState> = _state.asStateFlow()

	/** The playing clip's position, 0 to 1; read only by the playing row's ring. */
	val progress: StateFlow<Float> get() = player.progress

	/** The page's track list in row order (a row is its index). */
	var tracks: List<ClipTrack> = emptyList()

	private class Fetched(val token: Int, val audio: ClipAudio, val seconds: Double)

	private var fetched: Fetched? = null
	private var loadJob: Job? = null
	/** The queue item the clip paused: the music comes back only to it (Ruling 15). */
	private var pausedIdentity: String? = null
	/** When this controller last gave the music back: that start is its own, not a takeover. */
	private var ownResumeAt: Long? = null
	private var released = false

	init {
		scope.launch {
			player.events.collect { event ->
				when (event) {
					is ClipPlayerEvent.Started -> dispatch(ClipEvent.Started(event.token))
					is ClipPlayerEvent.Ended -> dispatch(ClipEvent.Ended(event.token))
					is ClipPlayerEvent.Failed -> dispatch(ClipEvent.DecodeFailed(event.token))
					// Ruling 12: another app took the audio; it keeps it.
					is ClipPlayerEvent.FocusLost -> if (event.token == _state.value.token) dispatch(ClipEvent.TakenOver)
					// Ruling 16: the screen went off or the phone locked: as leaving, the music comes back.
					is ClipPlayerEvent.ScreenOff -> if (event.token == _state.value.token) dispatch(ClipEvent.Stop)
					// Review finding 4: the headphones came out. Stop, and give nothing back to the loudspeaker.
					is ClipPlayerEvent.BecameNoisy -> if (event.token == _state.value.token) dispatch(ClipEvent.TakenOver)
				}
			}
		}
		// The grace covers only the local start the controller's own resume causes (review finding 6).
		scope.launch {
			main.localStarts.collect {
				val own = ownResumeAt?.let { now() - it < OWN_RESUME_GRACE_MS } == true
				if (!own) dispatch(ClipEvent.TakenOver)
			}
		}
		scope.launch {
			main.remoteTakeovers.collect { dispatch(ClipEvent.TakenOver) }
		}
	}

	fun tap(row: Int) = dispatch(ClipEvent.Tap(row))
	fun playAll() = dispatch(ClipEvent.PlayAll(tracks.size))
	fun stop() = dispatch(ClipEvent.Stop)
	fun reset() = dispatch(ClipEvent.Reset)

	/** The rows were re-read: [before] and [after] are their keys in row order ([ClipEvent.RowsMoved]). */
	fun moveRows(before: List<String>, after: List<String>) = dispatch(ClipEvent.RowsMoved(before, after))

	/** The page is gone for good: stop (giving the music back), then drop the player and its bytes. */
	fun release() {
		if (released) return
		dispatch(ClipEvent.Stop)
		released = true
		loadJob?.cancel()
		fetched = null
		player.release()
	}

	private fun dispatch(event: ClipEvent) {
		if (released) return
		val before = _state.value
		val step = nextClipState(before, event)
		if (step.state == before && !step.stopAudio && step.load == null && step.play == null) return
		_state.value = step.state
		if (step.stopAudio) {
			loadJob?.cancel()
			loadJob = null
			fetched = null
			player.stop()
		}
		// Review finding 11: the clip's focus is asked for BEFORE the main player is paused, so a refusal
		// (a call) costs no pause/play pair. A refusal reads as "This clip couldn't be played".
		val clip = step.play?.let { token -> fetched?.takeIf { it.token == token } }
		val refused = step.play != null && (clip == null || !player.takeFocus())
		if (step.play != null) fetched = null
		if (step.pauseMain && !refused) {
			pausedIdentity = main.identity()
			main.pause()
		}
		step.play?.let { token ->
			if (refused || clip == null) dispatch(ClipEvent.DecodeFailed(token))
			else player.play(token, clip.audio, clip.seconds)
		}
		if (step.resumeMain) {
			val allowed = resumeAllowed(pausedIdentity, main.identity(), main.pausedHere(), main.remoteActive())
			Logger.i("Clips", "the clip is done with the music: ${if (allowed) "resumed" else "left as it is"}")
			if (allowed) {
				ownResumeAt = now()
				main.resume()
			}
		}
		if (!step.state.pausedMain) pausedIdentity = null
		step.load?.let { load ->
			// Stored before it runs: an answer it dispatches at once (a row with no title) may start the next.
			val job = scope.launch(start = CoroutineStart.LAZY) { load(load) }
			loadJob = job
			job.start()
		}
	}

	private fun current(token: Int): Boolean = _state.value.let { it.token == token && it.phase == ClipPhase.LOADING }

	private suspend fun load(load: ClipLoad) {
		val token = load.token
		val track = tracks.getOrNull(load.row)
		if (track == null || track.title.isBlank() || track.artist.isBlank()) {
			dispatch(ClipEvent.Answer(token, ClipOutcome.NONE, main.playingHere()))
			return
		}
		val find = source.find(track)
		if (!current(token)) return
		val first = clipFindOutcome(find)
		if (first == ClipOutcome.NO_CLIPS_HERE) onNoClipsHere()
		if (first != null) {
			dispatch(ClipEvent.Answer(token, first, main.playingHere()))
			return
		}
		val clip = (find as LbResult.Ok).value
		val audio = source.audio(clip.id)
		if (!current(token)) return
		val outcome = clipOutcome(find, audio)
		if (outcome == ClipOutcome.PLAY) fetched = Fetched(token, (audio as LbResult.Ok).value, clip.seconds)
		else Logger.w("Clips", "row ${load.row}: $outcome")
		dispatch(ClipEvent.Answer(token, outcome, main.playingHere()))
	}

	companion object {
		/** A start of the main player this soon after the controller's own resume is that resume. */
		const val OWN_RESUME_GRACE_MS = 1_500L
	}
}
