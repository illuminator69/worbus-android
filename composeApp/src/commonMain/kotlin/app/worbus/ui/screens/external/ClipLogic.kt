package app.worbus.ui.screens.external

import app.worbus.domain.manager.ClipOutcome
import app.worbus.domain.manager.LbTrack
import app.worbus.domain.manager.durationMsOf

/*
 * Clips, stage B, Task A2: the album page's clip state and the main player's hand-off, pure
 * (`ClipLogicTest`). Worbus for desktop's `nextClipState` (`clip-logic.ts`) is the twin, with one
 * difference this platform's spike decided (A0, Ruling 13): the main player is paused only once the
 * clip's bytes have arrived, so the pause is an effect of the PLAY answer, not of the tap. A find can
 * take seconds and end in a 502; the music keeps playing until there is a clip to hear.
 */

enum class ClipPhase { IDLE, LOADING, PLAYING, NONE, COULD_NOT_CHECK, FAILED }

data class ClipState(
	val phase: ClipPhase = ClipPhase.IDLE,
	/** The row (its index in the track list) the phase is about; null when idle. */
	val row: Int? = null,
	/** Per tap: an answer carrying an older token is dropped when it lands (review focus 1). */
	val token: Int = 0,
	/**
	 * The clip paused the main player and owes it a resume. Only while a clip is loading or playing; a
	 * second clip takes the first one's over (Ruling 14): one pause and one resume per run of clips.
	 */
	val pausedMain: Boolean = false,
	/** Play clips is running over rows 0 until this count; null for a single row's clip. */
	val walkCount: Int? = null
) {
	val active: Boolean get() = phase == ClipPhase.LOADING || phase == ClipPhase.PLAYING
}

sealed interface ClipEvent {
	/** A row's control. */
	data class Tap(val row: Int) : ClipEvent

	/** The header's Play clips over [count] rows (while it runs, its Stop clips). */
	data class PlayAll(val count: Int) : ClipEvent

	/**
	 * The find and the audio answered. [mainPlaying] is sampled when the answer lands: this device's
	 * own player plays a local queue and no other device holds the session.
	 */
	data class Answer(val token: Int, val outcome: ClipOutcome, val mainPlaying: Boolean) : ClipEvent

	/** The clip player is audible. */
	data class Started(val token: Int) : ClipEvent

	data class Ended(val token: Int) : ClipEvent

	/** It would not decode, was shorter than the find said, or could not get audio focus. */
	data class DecodeFailed(val token: Int) : ClipEvent

	/**
	 * Someone else took the audio: the main player started for a reason that is not the clip's (the
	 * notification, a headset button, a transfer here), another device took the session, or another app
	 * took audio focus (Ruling 12). Stop, resume nothing.
	 */
	data object TakenOver : ClipEvent

	/** The user's stop, or leaving: Back, another page on top, the app in the background, the screen off. */
	data object Stop : ClipEvent

	/** The track list changed: stop as [Stop] does and clear a row's outcome (row n is now another track). */
	data object Reset : ClipEvent

	/**
	 * Gaps and clips (2026-11-17): the rows were re-read and some left or moved ([before] and [after] are the
	 * rows' keys, in row order). The row the state is about follows its key; a playing clip whose row left
	 * (its track landed) stops as [Stop] does, and any other row leaving changes nothing it plays.
	 */
	data class RowsMoved(val before: List<String>, val after: List<String>) : ClipEvent
}

data class ClipLoad(val row: Int, val token: Int)

data class ClipStep(
	val state: ClipState,
	/** Fetch this row's clip under this token. */
	val load: ClipLoad? = null,
	/** Play the clip fetched under this token, after [pauseMain]. */
	val play: Int? = null,
	/** Pause the main player, through the local player only. */
	val pauseMain: Boolean = false,
	/** Give the main player back: the clip paused it and is done with it (still subject to [resumeAllowed]). */
	val resumeMain: Boolean = false,
	/** Stop the clip player and drop what it holds, and any fetch still out. */
	val stopAudio: Boolean = false
)

/** Nothing changes. */
private fun same(state: ClipState) = ClipStep(state)

/** The clip is over: the row shows [phase] ([ClipPhase.IDLE] clears it), the music comes back when the
 *  clip paused it and [resume] holds. */
private fun finish(state: ClipState, phase: ClipPhase, resume: Boolean): ClipStep = ClipStep(
	state = state.copy(
		phase = phase,
		row = if (phase == ClipPhase.IDLE) null else state.row,
		pausedMain = false,
		walkCount = null
	),
	resumeMain = resume && state.pausedMain,
	stopAudio = true
)

/** Load [row] under a new token, keeping the main player's pause if a clip held it. */
private fun begin(state: ClipState, row: Int, walkCount: Int?): ClipStep {
	val token = state.token + 1
	return ClipStep(
		state = ClipState(
			phase = ClipPhase.LOADING,
			row = row,
			token = token,
			pausedMain = state.active && state.pausedMain,
			walkCount = walkCount
		),
		load = ClipLoad(row, token),
		stopAudio = state.active
	)
}

/** This row is done (ended, no clip, would not play): Play clips goes on to the next row, a single
 *  clip ends there. The last row ends the walk and gives the music back. */
private fun onward(state: ClipState, phase: ClipPhase): ClipStep {
	val next = (state.row ?: -1) + 1
	val count = state.walkCount
	if (count != null && next < count) return begin(state, next, count)
	return finish(state, if (count != null) ClipPhase.IDLE else phase, resume = true)
}

fun nextClipState(state: ClipState, event: ClipEvent): ClipStep = when (event) {
	is ClipEvent.Answer -> when {
		event.token != state.token || state.phase != ClipPhase.LOADING -> same(state)
		event.outcome == ClipOutcome.PLAY -> {
			// Ruling 13: the pause waits for the bytes. A clip that already holds the pause keeps it.
			val pause = event.mainPlaying && !state.pausedMain
			ClipStep(state.copy(pausedMain = state.pausedMain || pause), play = event.token, pauseMain = pause)
		}
		// Play clips skips a row with no clip, or one that would not play, and stops on the first
		// "couldn't check", which that row then says (review focus 5).
		event.outcome == ClipOutcome.NONE -> onward(state, ClipPhase.NONE)
		event.outcome == ClipOutcome.FAILED -> onward(state, ClipPhase.FAILED)
		event.outcome == ClipOutcome.NO_CLIPS_HERE -> finish(state, ClipPhase.IDLE, resume = true)
		else -> finish(state, ClipPhase.COULD_NOT_CHECK, resume = true)
	}
	is ClipEvent.Started ->
		if (event.token != state.token || state.phase != ClipPhase.LOADING) same(state)
		else ClipStep(state.copy(phase = ClipPhase.PLAYING))
	is ClipEvent.Ended ->
		if (event.token != state.token || !state.active) same(state) else onward(state, ClipPhase.IDLE)
	is ClipEvent.DecodeFailed ->
		if (event.token != state.token || !state.active) same(state) else onward(state, ClipPhase.FAILED)
	ClipEvent.TakenOver -> if (state.active) finish(state, ClipPhase.IDLE, resume = false) else same(state)
	ClipEvent.Stop -> if (state.active) finish(state, ClipPhase.IDLE, resume = true) else same(state)
	is ClipEvent.RowsMoved -> {
		val row = state.row
		val now = row?.let { event.before.getOrNull(it) }?.let { key -> event.after.indexOf(key) }?.takeIf { it >= 0 }
		when {
			row == null -> same(state)
			// The row's own track left (it landed): its clip stops as a stop does, its outcome goes with it.
			now == null && state.active -> finish(state, ClipPhase.IDLE, resume = true)
			now == null -> ClipStep(state.copy(phase = ClipPhase.IDLE, row = null, walkCount = null))
			// Anything else follows its row; Play clips walks the rows as they now stand.
			else -> ClipStep(state.copy(row = now, walkCount = state.walkCount?.let { event.after.size }))
		}
	}
	ClipEvent.Reset -> when {
		state.active -> finish(state, ClipPhase.IDLE, resume = true)
		state.phase == ClipPhase.IDLE && state.row == null -> same(state)
		else -> ClipStep(state.copy(phase = ClipPhase.IDLE, row = null, walkCount = null))
	}
	is ClipEvent.PlayAll -> when {
		// While it runs, the same button is Stop clips.
		state.active && state.walkCount != null -> finish(state, ClipPhase.IDLE, resume = true)
		event.count <= 0 -> same(state)
		else -> begin(state, 0, event.count)
	}
	// A tap on the row that is loading or playing is its stop; on any other row it plays that row's
	// clip alone (a running Play clips ends), and on a row that said "couldn't check" it is the retry.
	is ClipEvent.Tap ->
		if (state.active && state.row == event.row) finish(state, ClipPhase.IDLE, resume = true)
		else begin(state, event.row, null)
}

/**
 * What a row is, for the reset on a new track list (the desktop's Q2): its position and title. A
 * revalidated tracklist that differs only in another field (a duration the cached copy lacked) is the
 * same rows, and must not stop a clip tapped in the first seconds (review finding 7).
 */
fun clipRowsKey(tracks: List<LbTrack>): List<Pair<Int, String>> = tracks.map { it.position to it.title }

/**
 * The not-owned page's clip rows from the tracklist it shows: [release] is the release that tracklist was
 * read from (the picked edition's), [rgid] the page's release group.
 */
fun externalClipTracks(artist: String, album: String, rgid: String, release: String, tracks: List<LbTrack>): List<ClipTrack> =
	tracks.map {
		ClipTrack(
			artist = artist,
			title = it.title,
			album = album,
			durationMs = durationMsOf(it.duration),
			rgid = rgid,
			release = release,
			recording = it.mbid,
			disc = it.disc,
			position = it.position
		)
	}

/**
 * Ruling 15 (the desktop's Q1): the clip gives the music back only to the player it paused, as it left
 * it: still paused, on the same queue item ([playingIdentity]; a radio stream is a queue item here), and
 * with no other device holding the session. Stop, Next, a queue edit or a takeover in between leave it.
 */
fun resumeAllowed(pausedIdentity: String?, nowIdentity: String?, nowPaused: Boolean, remote: Boolean): Boolean =
	!remote && nowPaused && pausedIdentity != null && nowIdentity == pausedIdentity

/**
 * What the main player is playing, for [resumeAllowed]: the queue (its saved-queue id, which a new queue
 * changes and an edit keeps) and the song in it. Null when nothing is.
 */
fun playingIdentity(savedQueueId: String?, songId: String?): String? =
	songId?.let { "${savedQueueId.orEmpty()}|$it" }

/**
 * Whether a clip pauses the main player (the owner, 2026-11-16, ledger Ruling 18): only this device's
 * own audio, while it plays, with no other device holding the session. A Chromecast or any other device
 * this phone controls is left alone: the clip plays here beside it, with no pause and no resume.
 */
fun clipPausesMain(localPlaying: Boolean, remoteActive: Boolean): Boolean = localPlaying && !remoteActive
