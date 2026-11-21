package app.worbus.ui.screens.external

import app.worbus.domain.manager.ClipAudio
import app.worbus.domain.manager.ClipBody
import app.worbus.domain.manager.clipAudioOf
import app.worbus.domain.manager.LbBotManager.LbError
import app.worbus.domain.manager.LbBotManager.LbResult
import app.worbus.domain.manager.LbClip
import app.worbus.shared.ClipPlayer
import app.worbus.shared.ClipPlayerEvent
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Clips, stage B, Task A2: the controller that runs [nextClipState]'s effects, against a fake main
 * player, clip player and server, on an unconfined scope so every answer lands where the test says.
 * Review focus 1, 2 and 4 on the real wiring: one pause and one resume per run, a takeover resumes
 * nothing, a clip that will not play gives the music back. Under Robolectric only for `android.util.Log`,
 * which the controller's log lines reach.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ClipControllerTest {
	private class FakePlayer : ClipPlayer {
		val emitted = MutableSharedFlow<ClipPlayerEvent>(extraBufferCapacity = 16)
		override val events = emitted
		override val progress: StateFlow<Float> = MutableStateFlow(0f)
		val played = mutableListOf<Int>()
		var stops = 0
		var released = false
		var focusGranted = true
		var focusAsks = 0
		override fun takeFocus(): Boolean {
			focusAsks++
			return focusGranted
		}
		override fun play(token: Int, audio: ClipAudio, findSeconds: Double) {
			played += token
		}
		override fun stop() {
			stops++
		}
		override fun release() {
			released = true
		}
	}

	private class FakeMain : ClipMain {
		var playing = true
		var remote = false
		var id: String? = "sq|song-1"
		var pauses = 0
		var resumes = 0
		val starts = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
		val remotes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
		override val localStarts = starts
		override val remoteTakeovers = remotes
		override fun playingHere() = playing && !remote
		override fun pausedHere() = !playing && id != null
		override fun remoteActive() = remote
		override fun identity() = id
		override fun pause() {
			pauses++
			playing = false
		}
		override fun resume() {
			resumes++
			playing = true
		}
	}

	/** Each find and audio answer is held until the test completes it. */
	private class FakeSource : ClipSource {
		val finds = mutableMapOf<String, CompletableDeferred<LbResult<LbClip>>>()
		val audios = mutableMapOf<String, CompletableDeferred<LbResult<ClipAudio>>>()
		override suspend fun find(track: ClipTrack) = finds.getOrPut(track.title) { CompletableDeferred() }.await()
		override suspend fun audio(id: String) = audios.getOrPut(id) { CompletableDeferred() }.await()
		fun found(title: String, id: String) = finds.getOrPut(title) { CompletableDeferred() }
			.complete(LbResult.Ok(LbClip(found = true, id = id, seconds = 30.0)))
		fun bytes(id: String) = audios.getOrPut(id) { CompletableDeferred() }
			.complete(LbResult.Ok(ClipAudio(ByteArray(1000) { 1 }, "audio/mpeg")))
	}

	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
	private val player = FakePlayer()
	private val main = FakeMain()
	private val source = FakeSource()
	private var clock = 10_000L
	private var noClipsHere = 0
	private val controller = ClipController(scope, player, main, source, onNoClipsHere = { noClipsHere++ }, now = { clock }).apply {
		tracks = listOf("A", "B", "C", "D").map { ClipTrack("Artist", it, "Album", 200_000) }
	}

	@AfterTest
	fun end() = scope.cancel()

	private fun playRow(row: Int, title: String, id: String) {
		controller.tap(row)
		source.found(title, id)
		source.bytes(id)
	}

	@Test
	fun theMusicKeepsPlayingUntilTheBytesAreIn() {
		controller.tap(0)
		assertEquals(0, main.pauses)
		source.found("A", "dz:1")
		assertEquals(0, main.pauses)
		source.bytes("dz:1")
		assertEquals(1, main.pauses)
		assertEquals(listOf(1), player.played)
	}

	@Test
	fun twoTapsOnTwoRowsWhileTheFindIsOutPauseOnceAndResumeOnce() {
		controller.tap(0)
		controller.tap(1)
		// The first tap's answers land late: dropped.
		source.found("A", "dz:1")
		source.bytes("dz:1")
		assertEquals(0, main.pauses)
		assertTrue(player.played.isEmpty())
		source.found("B", "dz:2")
		source.bytes("dz:2")
		assertEquals(listOf(2), player.played)
		player.emitted.tryEmit(ClipPlayerEvent.Started(2))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(2))
		assertEquals(1, main.pauses)
		assertEquals(1, main.resumes)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
	}

	@Test
	fun aSecondClipCarriesTheFirstOnesPause() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		playRow(2, "C", "dz:3")
		player.emitted.tryEmit(ClipPlayerEvent.Started(2))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(2))
		assertEquals(1, main.pauses)
		assertEquals(1, main.resumes)
		assertEquals(listOf(1, 2), player.played)
	}

	// ---- Gaps and clips (2026-11-17): the gaps box's rows leave as their tracks land ------------------- //

	@Test
	fun aTrackLandingElsewhereKeepsThePlayingClipAndItsOwnStopsIt() {
		playRow(2, "C", "dz:3")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		val stops = player.stops
		// "A" lands: the rows move up and the clip of "C" plays on, now row 1.
		controller.tracks = listOf("B", "C", "D").map { ClipTrack("Artist", it, "Album", 200_000) }
		controller.moveRows(listOf("A", "B", "C", "D"), listOf("B", "C", "D"))
		assertEquals(ClipPhase.PLAYING, controller.state.value.phase)
		assertEquals(1, controller.state.value.row)
		assertEquals(stops, player.stops, "the playing clip is not touched")
		assertEquals(0, main.resumes)
		// "C" itself lands: its clip stops and the music comes back.
		controller.tracks = listOf("B", "D").map { ClipTrack("Artist", it, "Album", 200_000) }
		controller.moveRows(listOf("B", "C", "D"), listOf("B", "D"))
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertTrue(player.stops > stops)
		assertEquals(1, main.resumes)
	}

	// ---- Clips by identity: the identity is not part of what a row is ------------------------------------ //

	// What this pins: the CONTROLLER stops nothing and asks nothing when its track list is replaced by one that
	// differs only in identity. It does not hold the key rule itself: the stop on a new list comes from
	// `AlbumClips.resetOn` (keyed by `clipRowsKey`) and the move from `AlbumClips.follow` (keyed by `gapClipKeys`),
	// and AlbumClips cannot be built here (it needs the real LbBotManager, HubManager and MediaPlayerViewModel).
	// The key rule is held by `ClipLogicTest.theRowsKeyIgnoresIdentityArrivingLater`,
	// `GapClipsTest.identityArrivingLaterDoesNotMoveTheKeys` and `...theRowsOfTwoReadsDifferingOnlyInIdentityShareTheirKeys`,
	// and `ClipLeavingGuardTest.theViewModelResetsOnPositionAndTitleOnly`.
	@Test
	fun replacingTheTrackListWithTheSameRowsAndTheirIdentityTouchesNoPlayingClipAndAsksNothing() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		val stops = player.stops
		val asked = source.finds.size
		// The tracklist revalidates a moment later and the rows now carry their recording and release.
		controller.tracks = listOf("A", "B", "C", "D").mapIndexed { i, t ->
			ClipTrack("Artist", t, "Album", 200_000, rgid = "rg-1", release = "rel-1", recording = "rec-$i", disc = 1, position = i + 1)
		}
		assertEquals(ClipPhase.PLAYING, controller.state.value.phase)
		assertEquals(stops, player.stops, "the playing clip is not touched")
		assertEquals(asked, source.finds.size, "no find is asked again")
		assertEquals(0, main.resumes)
	}

	@Test
	fun aFindAskedAfterTheIdentityArrivedCarriesIt() {
		val seen = mutableListOf<ClipTrack>()
		val recording = object : ClipSource {
			override suspend fun find(track: ClipTrack): LbResult<LbClip> {
				seen += track
				return LbResult.Ok(LbClip(found = false))
			}
			override suspend fun audio(id: String) = source.audio(id)
		}
		val c = ClipController(scope, player, main, recording, onNoClipsHere = {}, now = { clock })
		c.tracks = listOf(ClipTrack("Artist", "A", "Album", 200_000))
		c.tracks = listOf(ClipTrack("Artist", "A", "Album", 200_000, rgid = "rg-1", release = "rel-1", recording = "rec-0", disc = 1, position = 1))
		c.tap(0)
		assertEquals("rec-0", seen.single().recording)
		assertEquals("rg-1", seen.single().rgid)
	}

	@Test
	fun theMainPlayerStartingStopsTheClipAndResumesNothing() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		val stops = player.stops
		main.playing = true // the notification's Play
		main.starts.tryEmit(Unit)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertTrue(player.stops > stops)
		assertEquals(0, main.resumes)
	}

	@Test
	fun anotherDeviceTakingTheSessionStopsTheClipAndResumesNothing() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		main.remote = true
		main.remotes.tryEmit(Unit)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(0, main.resumes)
	}

	@Test
	fun aRemoteTakeoverRightAfterTheControllersOwnResumeIsNotSwallowed() {
		// Review finding 6: the grace is for the local start the resume itself causes, never a remote.
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(1))
		assertEquals(1, main.resumes)
		controller.tap(1)
		clock += 300
		main.remote = true
		main.remotes.tryEmit(Unit)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
	}

	@Test
	fun aRefusedFocusRequestCostsNoPauseAndSaysTheClipCouldNotPlay() {
		// Review finding 11: the focus is asked for before the main player is paused.
		player.focusGranted = false
		playRow(1, "B", "dz:2")
		assertEquals(1, player.focusAsks)
		assertEquals(0, main.pauses)
		assertEquals(0, main.resumes)
		assertTrue(player.played.isEmpty())
		assertEquals(ClipPhase.FAILED, controller.state.value.phase)
		assertEquals(1, controller.state.value.row)
	}

	@Test
	fun aRefusedFocusOnASecondClipGivesTheFirstOnesPauseBack() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.focusGranted = false
		playRow(1, "B", "dz:2")
		assertEquals(1, main.pauses)
		assertEquals(1, main.resumes)
		assertEquals(ClipPhase.FAILED, controller.state.value.phase)
	}

	@Test
	fun audioBecomingNoisyStopsTheClipAndResumesNothing() {
		// Review finding 4: headphones out mid-clip; the main player must not start on the loudspeaker.
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.BecameNoisy(1))
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(0, main.resumes)
	}

	@Test
	fun aFocusLossStopsTheClipAndResumesNothing() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.FocusLost(1))
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(1, main.pauses)
		assertEquals(0, main.resumes)
	}

	@Test
	fun aClipThatWillNotDecodeSaysSoAndGivesTheMusicBack() {
		playRow(1, "B", "dz:2")
		player.emitted.tryEmit(ClipPlayerEvent.Failed(1))
		assertEquals(ClipPhase.FAILED, controller.state.value.phase)
		assertEquals(1, controller.state.value.row)
		assertEquals(1, main.resumes)
	}

	@Test
	fun theMusicIsNotGivenBackToAnotherSong() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		main.id = "sq|song-2" // Next from the notification while paused
		player.emitted.tryEmit(ClipPlayerEvent.Ended(1))
		assertEquals(0, main.resumes)
	}

	@Test
	fun withNothingPlayingHereNothingIsPausedOrResumed() {
		main.playing = false
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(1))
		assertEquals(0, main.pauses)
		assertEquals(0, main.resumes)
	}

	@Test
	fun aRemoteDeviceIsLeftAlone() {
		main.remote = true
		playRow(0, "A", "dz:1")
		assertEquals(listOf(1), player.played)
		assertEquals(0, main.pauses)
	}

	@Test
	fun a502OnTheAudioSaysCouldNotCheckAndNothingWasPaused() {
		controller.tap(0)
		source.found("A", "dz:1")
		source.audios.getOrPut("dz:1") { CompletableDeferred() }.complete(LbResult.Failed(LbError.Busy))
		assertEquals(ClipPhase.COULD_NOT_CHECK, controller.state.value.phase)
		assertEquals(0, main.pauses)
		assertEquals(0, main.resumes)
	}

	@Test
	fun anAnswerThatIsNotAudioSaysSoWithTheMusicUntouched() {
		// Ruling 20 R3: refused at the fetch, so there is no pause, no focus asked and no start deadline.
		controller.tap(2)
		source.found("C", "dz:3")
		source.audios.getOrPut("dz:3") { CompletableDeferred() }
			.complete(clipAudioOf(ClipBody.WHOLE, ByteArray(100) { 1 }, "application/json"))
		assertEquals(ClipPhase.FAILED, controller.state.value.phase)
		assertEquals(2, controller.state.value.row)
		assertEquals(0, main.pauses)
		assertEquals(0, player.focusAsks)
		assertTrue(player.played.isEmpty())
	}

	@Test
	fun a404FindMeansNoClipsOnThisServer() {
		controller.tap(0)
		source.finds.getOrPut("A") { CompletableDeferred() }.complete(LbResult.Failed(LbError.RouteUnknown))
		assertEquals(1, noClipsHere)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
	}

	@Test
	fun theStartTheControllersOwnResumeCausesIsNotATakeover() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(1))
		assertEquals(1, main.resumes)
		// A new tap at once; the main player's "playing" edge from that resume arrives after it.
		controller.tap(1)
		clock += 300
		main.starts.tryEmit(Unit)
		assertEquals(ClipPhase.LOADING, controller.state.value.phase)
		// Well after it, a start is a takeover again.
		clock += 5_000
		main.starts.tryEmit(Unit)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
	}

	@Test
	fun releaseStopsTheClipGivesTheMusicBackAndDropsThePlayer() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		controller.release()
		assertEquals(1, main.resumes)
		assertTrue(player.released)
		// Nothing after it reaches the player or the main player.
		controller.tap(1)
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
	}

	@Test
	fun playClipsSkipsARowWithNoClipAndPausesOnce() {
		controller.playAll()
		source.finds.getOrPut("A") { CompletableDeferred() }.complete(LbResult.Ok(LbClip(found = false)))
		source.found("B", "dz:2")
		source.bytes("dz:2")
		assertEquals(listOf(2), player.played)
		assertEquals(1, controller.state.value.row)
		player.emitted.tryEmit(ClipPlayerEvent.Started(2))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(2))
		source.found("C", "dz:3")
		source.bytes("dz:3")
		player.emitted.tryEmit(ClipPlayerEvent.Started(3))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(3))
		source.found("D", "dz:4")
		source.bytes("dz:4")
		player.emitted.tryEmit(ClipPlayerEvent.Started(4))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(4))
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(1, main.pauses)
		assertEquals(1, main.resumes)
	}

	// ---- Task A3: leaving ---------------------------------------------------------------------- //

	@Test
	fun theScreenGoingOffStopsTheClipAndGivesTheMusicBack() {
		playRow(0, "A", "dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.ScreenOff(1))
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(1, main.resumes)
	}

	@Test
	fun aScreenOffForAnEarlierClipIsDropped() {
		playRow(0, "A", "dz:1")
		playRow(1, "B", "dz:2")
		player.emitted.tryEmit(ClipPlayerEvent.ScreenOff(1))
		assertEquals(ClipPhase.LOADING, controller.state.value.phase)
		assertEquals(2, controller.state.value.token)
	}

	@Test
	fun leavingThePageMidWalkStopsItAndGivesTheMusicBackOnce() {
		controller.playAll()
		source.found("A", "dz:1")
		source.bytes("dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		controller.stop()
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertEquals(1, main.pauses)
		assertEquals(1, main.resumes)
		// Coming back: nothing restarts by itself.
		assertEquals(listOf(1), player.played)
	}

	@Test
	fun leavingWhileTheFindIsStillOutResumesNothingAndDropsTheAnswer() {
		controller.tap(0)
		controller.stop()
		source.found("A", "dz:1")
		source.bytes("dz:1")
		assertEquals(ClipPhase.IDLE, controller.state.value.phase)
		assertTrue(player.played.isEmpty())
		assertEquals(0, main.pauses)
		assertEquals(0, main.resumes)
	}

	@Test
	fun playClipsStopsOnTheFirstRowThatCouldNotBeChecked() {
		controller.playAll()
		source.found("A", "dz:1")
		source.bytes("dz:1")
		player.emitted.tryEmit(ClipPlayerEvent.Started(1))
		player.emitted.tryEmit(ClipPlayerEvent.Ended(1))
		source.finds.getOrPut("B") { CompletableDeferred() }.complete(LbResult.Failed(LbError.Unreachable("timeout")))
		assertEquals(ClipPhase.COULD_NOT_CHECK, controller.state.value.phase)
		assertEquals(1, controller.state.value.row)
		assertEquals(1, main.resumes)
		assertEquals(false, source.finds.containsKey("C"))
	}
}
