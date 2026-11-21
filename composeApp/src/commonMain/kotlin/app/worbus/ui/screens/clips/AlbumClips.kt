package app.worbus.ui.screens.clips

import app.worbus.domain.manager.HubManager
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.clipOffered
import app.worbus.shared.ClipPlayer
import app.worbus.shared.MediaPlayerViewModel
import app.worbus.ui.screens.external.ClipController
import app.worbus.ui.screens.external.ClipMain
import app.worbus.ui.screens.external.ClipSource
import app.worbus.ui.screens.external.ClipState
import app.worbus.ui.screens.external.ClipTrack
import app.worbus.ui.screens.external.clipPausesMain
import app.worbus.ui.screens.external.playingIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.time.TimeSource

/** A page's clip rows as one read gives them: each row's track, and the key that follows it to the next read. */
data class ClipRows(
	val tracks: List<ClipTrack>,
	val keys: List<String>,
	/** The rows are ready to offer clips: what each find needs (a length, where one is to be had) has come. */
	val ready: Boolean = true
)

/**
 * Clips (stage B) on an album page, the one block both pages own (gaps and clips, 2026-11-17): the
 * not-owned album page over its tracklist, and the owned album page over its gaps box's missing tracks.
 * It was `ExternalAlbumViewModel`'s own; it moved here whole, so the not-owned page behaves as before.
 *
 * Whether the rows offer a clip is [offered] ([clipOffered]): the full-length preview's probe has answered
 * and it is not there (it wins), the hub names both clip routes, and no find this session answered 404.
 * The controller and its rules are `ClipController`'s and `nextClipState`'s, unchanged: one pause and one
 * resume per run of clips, the resume only to the queue item it left with no remote active, a remote output
 * never touched, the focus taken before the pause, and the clip player's start deadline.
 *
 * Built in a view model's scope (the main thread) and [release]d in its `onCleared`.
 */
class AlbumClips(
	private val scope: CoroutineScope,
	lbBotManager: LbBotManager,
	mediaPlayer: MediaPlayerViewModel,
	hubManager: HubManager,
	player: ClipPlayer,
	/**
	 * The full-length preview's probe: null until it answers, then whether it is there. A row is never a clip
	 * until it has answered, so it cannot turn from a clip into a preview under the finger. The owned album
	 * page has no preview row: `flowOf(false)`.
	 */
	fullPreview: Flow<Boolean?>
) {
	val offered: StateFlow<Boolean> = combine(
		fullPreview, lbBotManager.clipsAnnounced, lbBotManager.noClipsHere
	) { full, routes, none ->
		full != null && clipOffered(fullPreview = full, findRoute = routes, audioRoute = routes, noClipsHere = none)
	}.stateIn(scope, SharingStarted.Eagerly, false)

	/** The main player as a clip sees it: the LOCAL player only, and the hub's word on who plays. */
	private val main = object : ClipMain {
		override fun playingHere() = clipPausesMain(mediaPlayer.clipLocalPlaying(), hubManager.isRemoteActive.value)
		override fun pausedHere() = mediaPlayer.clipLocalPaused()
		override fun remoteActive() = hubManager.isRemoteActive.value
		override fun identity() = mediaPlayer.localUiState.value.let { playingIdentity(it.savedQueueId, it.currentSong?.id) }
		override fun pause() = mediaPlayer.clipPauseLocal()
		override fun resume() = mediaPlayer.clipResumeLocal()

		// The local player going from paused to playing (the notification, a headset button, a transfer
		// here: correction 6). On the owned page, a tap on one of the album's own songs too.
		override val localStarts: Flow<Unit> = mediaPlayer.localUiState
			.map { !it.isPaused && it.currentSong != null }
			.distinctUntilChanged()
			.drop(1)
			.filter { it }
			.map { }

		// Another device taking the session.
		override val remoteTakeovers: Flow<Unit> = hubManager.isRemoteActive.drop(1).filter { it }.map { }
	}

	private val source = object : ClipSource {
		override suspend fun find(track: ClipTrack) =
			lbBotManager.clipFind(
				track.artist, track.title, track.album, track.durationMs,
				rgid = track.rgid, release = track.release, recording = track.recording,
				disc = track.disc, position = track.position
			)

		override suspend fun audio(id: String) = lbBotManager.clipAudio(id)
	}

	/** The controller's clock: monotonic, so an NTP step cannot stretch or skip its grace. */
	private val clock = TimeSource.Monotonic.markNow()

	private val controller = ClipController(
		scope = scope,
		player = player,
		main = main,
		source = source,
		onNoClipsHere = lbBotManager::markNoClipsHere,
		now = { clock.elapsedNow().inWholeMilliseconds }
	)

	val state: StateFlow<ClipState> = controller.state
	val progress: StateFlow<Float> get() = controller.progress

	/** The rows in order (a row is its index), as each find asks for them. */
	var tracks: List<ClipTrack>
		get() = controller.tracks
		set(value) {
			controller.tracks = value
		}

	/** A row's clip control: play that row's clip, or stop it when it is the one loading or playing. */
	fun tap(row: Int) = controller.tap(row)

	/** Play clips: every row's clip in order; while it runs, Stop clips. */
	fun playAll() = controller.playAll()

	/** Leaving the page, or the rows no longer drawn: the clip stops and the music comes back. */
	fun stop() = controller.stop()

	/**
	 * A new track list (another edition): row n is another track now (the desktop's Q2), so a playing clip
	 * stops and the outcomes clear when [keys] changes. Keyed on what a row is, so a revalidated copy of the
	 * same rows keeps a playing clip (review finding 7).
	 */
	fun resetOn(keys: Flow<Any?>): Job = scope.launch {
		keys.distinctUntilChanged().drop(1).collect { controller.reset() }
	}

	/**
	 * Rows that are re-read and shrink as their tracks land (the gaps box): each read's tracks, and the rows
	 * that left or moved followed by key ([ClipController.moveRows]). A track landing mid-clip stops only its
	 * own clip; a poll that changes nothing about the rows changes nothing at all.
	 */
	fun follow(rows: Flow<ClipRows>): Job = scope.launch {
		var before: List<String>? = null
		rows.collect { now ->
			controller.tracks = now.tracks
			val was = before
			before = now.keys
			if (was != null && was != now.keys) controller.moveRows(was, now.keys)
		}
	}

	/** The page is gone for good (popped): stop, give the music back, drop the bytes. */
	fun release() = controller.release()

	init {
		// Clips stopping being offered (the full preview arriving, the hub losing the routes): a playing
		// clip would otherwise lose its control (the desktop's Q9).
		scope.launch {
			offered.collect { offered -> if (!offered) controller.reset() }
		}
	}
}
