package app.worbus.ui.screens.external

import app.worbus.domain.manager.ClipOutcome
import app.worbus.domain.manager.LbTrack
import app.worbus.domain.manager.clipFindParams
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Clips, stage B, Task A2: the page's clip state (the desktop's `clip-logic.harness.ts` D2 cases). */
class ClipLogicTest {
	private val idle = ClipState()

	/** Runs [events] from [start], returning every step. */
	private fun run(start: ClipState, vararg events: ClipEvent): List<ClipStep> {
		var s = start
		return events.map { e -> nextClipState(s, e).also { s = it.state } }
	}

	private fun pauses(steps: List<ClipStep>) = steps.count { it.pauseMain }
	private fun resumes(steps: List<ClipStep>) = steps.count { it.resumeMain }

	@Test
	fun aTapLoadsThatRowAndDoesNotPauseTheMainPlayerYet() {
		val step = nextClipState(idle, ClipEvent.Tap(3))
		assertEquals(ClipPhase.LOADING, step.state.phase)
		assertEquals(3, step.state.row)
		assertEquals(ClipLoad(3, 1), step.load)
		// Ruling 13: the main player keeps playing while the find and the fetch are out.
		assertFalse(step.pauseMain)
		assertFalse(step.state.pausedMain)
	}

	@Test
	fun theBytesArrivingWhileThisDevicePlaysPauseTheMainPlayerOnceAndPlayTheClip() {
		val steps = run(idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, mainPlaying = true))
		assertTrue(steps[1].pauseMain)
		assertEquals(1, steps[1].play)
		assertTrue(steps[1].state.pausedMain)
		assertEquals(ClipPhase.LOADING, steps[1].state.phase)
	}

	@Test
	fun withNothingPlayingHereNothingIsPausedOrResumed() {
		// Paused, nothing queued, or another device (a Chromecast) playing: the clip plays here alone.
		val steps = run(
			idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, mainPlaying = false),
			ClipEvent.Started(1), ClipEvent.Ended(1)
		)
		assertEquals(0, pauses(steps))
		assertEquals(0, resumes(steps))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
	}

	@Test
	fun theClipEndingGivesTheMusicBack() {
		val steps = run(
			idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Ended(1)
		)
		assertEquals(1, pauses(steps))
		assertEquals(1, resumes(steps))
		assertTrue(steps.last().stopAudio)
		assertEquals(ClipState(token = 1), steps.last().state)
	}

	@Test
	fun aSecondTapWhileTheFirstIsStillLoadingWinsAndTheFirstAnswerIsDropped() {
		val steps = run(
			idle, ClipEvent.Tap(0), ClipEvent.Tap(1),
			ClipEvent.Answer(1, ClipOutcome.PLAY, true), // the first tap's, late
			ClipEvent.Answer(2, ClipOutcome.PLAY, true)
		)
		assertEquals(ClipLoad(1, 2), steps[1].load)
		assertEquals(steps[1].state, steps[2].state)
		assertNull(steps[2].play)
		assertEquals(2, steps[3].play)
		assertEquals(1, pauses(steps))
	}

	@Test
	fun twoClipsInARowArePausedOnceAndResumedOnce() {
		// Review focus 1, the spike's extra probe: the second clip takes the first one's pause over.
		val steps = run(
			idle,
			ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1),
			ClipEvent.Tap(4), ClipEvent.Answer(2, ClipOutcome.PLAY, mainPlaying = false), ClipEvent.Started(2),
			ClipEvent.Ended(2)
		)
		assertEquals(1, pauses(steps))
		assertEquals(1, resumes(steps))
		// The tap on the other row stops the clip that plays, and carries the pause.
		assertTrue(steps[3].stopAudio)
		assertFalse(steps[3].resumeMain)
		assertTrue(steps[3].state.pausedMain)
	}

	@Test
	fun aSecondTapWhoseClipIsNotThereStillGivesTheMusicBackOnce() {
		val steps = run(
			idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1),
			ClipEvent.Tap(4), ClipEvent.Answer(2, ClipOutcome.COULD_NOT_CHECK, false)
		)
		assertEquals(1, pauses(steps))
		assertEquals(1, resumes(steps))
		assertEquals(ClipPhase.COULD_NOT_CHECK, steps.last().state.phase)
		assertEquals(4, steps.last().state.row)
	}

	@Test
	fun aTapOnThePlayingRowIsItsStop() {
		val steps = run(idle, ClipEvent.Tap(2), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Tap(2))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
		assertTrue(steps.last().resumeMain)
		assertTrue(steps.last().stopAudio)
		assertNull(steps.last().load)
	}

	@Test
	fun aTapOnTheLoadingRowIsItsStopAndThereIsNothingToResume() {
		val steps = run(idle, ClipEvent.Tap(2), ClipEvent.Tap(2))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
		assertFalse(steps.last().resumeMain)
		assertTrue(steps.last().stopAudio)
	}

	@Test
	fun startedMovesLoadingToPlayingForItsOwnTokenOnly() {
		val steps = run(idle, ClipEvent.Tap(0), ClipEvent.Started(7), ClipEvent.Started(1))
		assertEquals(ClipPhase.LOADING, steps[1].state.phase)
		assertEquals(ClipPhase.PLAYING, steps[2].state.phase)
	}

	@Test
	fun stopAndLeavingGiveTheMusicBack() {
		val steps = run(idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Stop)
		assertTrue(steps.last().resumeMain)
		assertTrue(steps.last().stopAudio)
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
	}

	@Test
	fun theMainPlayerStartingOrAnotherDeviceOrAppTakingOverStopsTheClipAndResumesNothing() {
		val steps = run(idle, ClipEvent.Tap(0), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.TakenOver)
		assertFalse(steps.last().resumeMain)
		assertTrue(steps.last().stopAudio)
		assertEquals(ClipState(token = 1), steps.last().state)
		// While loading too: the fetch is dropped.
		val loading = run(idle, ClipEvent.Tap(0), ClipEvent.TakenOver)
		assertTrue(loading.last().stopAudio)
		assertEquals(ClipPhase.IDLE, loading.last().state.phase)
		// And an answer arriving afterwards is dropped.
		assertEquals(loading.last().state, nextClipState(loading.last().state, ClipEvent.Answer(1, ClipOutcome.PLAY, true)).state)
	}

	@Test
	fun aClipThatWillNotDecodeSaysSoAndTheMusicComesBack() {
		val steps = run(idle, ClipEvent.Tap(5), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.DecodeFailed(1))
		assertEquals(ClipPhase.FAILED, steps.last().state.phase)
		assertEquals(5, steps.last().state.row)
		assertTrue(steps.last().resumeMain)
	}

	@Test
	fun theFindsOutcomesShowOnTheRowAndNothingWasPaused() {
		for ((outcome, phase) in listOf(
			ClipOutcome.NONE to ClipPhase.NONE,
			ClipOutcome.FAILED to ClipPhase.FAILED,
			ClipOutcome.COULD_NOT_CHECK to ClipPhase.COULD_NOT_CHECK,
			ClipOutcome.NO_CLIPS_HERE to ClipPhase.IDLE
		)) {
			val steps = run(idle, ClipEvent.Tap(3), ClipEvent.Answer(1, outcome, true))
			assertEquals(phase, steps.last().state.phase, "$outcome")
			assertFalse(steps.last().resumeMain, "$outcome")
			assertEquals(0, pauses(steps), "$outcome")
			if (phase != ClipPhase.IDLE) assertEquals(3, steps.last().state.row)
		}
	}

	@Test
	fun aTapOnARowThatSaidCouldNotCheckIsTheRetry() {
		val steps = run(idle, ClipEvent.Tap(3), ClipEvent.Answer(1, ClipOutcome.COULD_NOT_CHECK, true), ClipEvent.Tap(3))
		assertEquals(ClipPhase.LOADING, steps.last().state.phase)
		assertEquals(ClipLoad(3, 2), steps.last().load)
	}

	@Test
	fun aStopOrTakeoverWithNothingPlayingDoesNothing() {
		for (e in listOf(ClipEvent.Stop, ClipEvent.TakenOver, ClipEvent.Ended(0), ClipEvent.DecodeFailed(0))) {
			val step = nextClipState(idle, e)
			assertEquals(idle, step.state)
			assertFalse(step.stopAudio || step.resumeMain || step.pauseMain)
		}
	}

	// ---- Play clips (A3, the rule is the same function) --------------------------------------- //

	@Test
	fun playClipsStartsAtTheFirstRow() {
		val step = nextClipState(idle, ClipEvent.PlayAll(4))
		assertEquals(ClipLoad(0, 1), step.load)
		assertEquals(4, step.state.walkCount)
	}

	@Test
	fun playClipsOnAnEmptyTrackListDoesNothing() {
		assertEquals(idle, nextClipState(idle, ClipEvent.PlayAll(0)).state)
	}

	@Test
	fun anEndedClipMovesToTheNextRowWithoutGivingTheMusicBackInBetween() {
		val steps = run(
			idle, ClipEvent.PlayAll(3), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Ended(1)
		)
		assertEquals(ClipLoad(1, 2), steps.last().load)
		assertFalse(steps.last().resumeMain)
		assertTrue(steps.last().state.pausedMain)
	}

	@Test
	fun rowsWithNoClipOrThatWouldNotPlayAreSkipped() {
		val steps = run(
			idle, ClipEvent.PlayAll(4),
			ClipEvent.Answer(1, ClipOutcome.NONE, true),
			ClipEvent.Answer(2, ClipOutcome.FAILED, true),
			ClipEvent.Answer(3, ClipOutcome.PLAY, true)
		)
		assertEquals(ClipLoad(1, 2), steps[1].load)
		assertEquals(ClipLoad(2, 3), steps[2].load)
		assertEquals(3, steps[3].play)
		assertEquals(2, steps[3].state.row)
		assertEquals(1, pauses(steps))
	}

	@Test
	fun theWalkStopsOnTheFirstCouldNotCheckThatRowSaysSoAndTheMusicComesBack() {
		val steps = run(
			idle, ClipEvent.PlayAll(5),
			ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Ended(1),
			ClipEvent.Answer(2, ClipOutcome.COULD_NOT_CHECK, false)
		)
		val last = steps.last().state
		assertEquals(ClipPhase.COULD_NOT_CHECK, last.phase)
		assertEquals(1, last.row)
		assertNull(last.walkCount)
		assertTrue(steps.last().resumeMain)
		assertEquals(1, pauses(steps))
		assertEquals(1, resumes(steps))
	}

	@Test
	fun afterTheLastRowTheWalkEndsAndTheMusicComesBackOnce() {
		val steps = run(
			idle, ClipEvent.PlayAll(2),
			ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Ended(1),
			ClipEvent.Answer(2, ClipOutcome.PLAY, false), ClipEvent.Started(2), ClipEvent.Ended(2)
		)
		assertEquals(ClipState(token = 2), steps.last().state)
		assertEquals(1, pauses(steps))
		assertEquals(1, resumes(steps))
	}

	@Test
	fun aWalkWhoseLastRowHasNoClipEndsIdleNotSayingNone() {
		val steps = run(idle, ClipEvent.PlayAll(1), ClipEvent.Answer(1, ClipOutcome.NONE, true))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
	}

	@Test
	fun stopClipsWhileItRunsStopsItAndGivesTheMusicBack() {
		val steps = run(idle, ClipEvent.PlayAll(3), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.PlayAll(3))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
		assertTrue(steps.last().resumeMain)
		assertNull(steps.last().load)
	}

	@Test
	fun theMainPlayerStartingMidWalkEndsItAndResumesNothing() {
		val steps = run(idle, ClipEvent.PlayAll(3), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.TakenOver)
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
		assertNull(steps.last().state.walkCount)
		assertFalse(steps.last().resumeMain)
	}

	@Test
	fun noClipsOnThisServerEndsTheWalk() {
		val steps = run(idle, ClipEvent.PlayAll(3), ClipEvent.Answer(1, ClipOutcome.NO_CLIPS_HERE, true))
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
		assertNull(steps.last().load)
	}

	@Test
	fun aTapOnARowMidWalkEndsTheWalkAndPlaysThatRowKeepingThePause() {
		val steps = run(idle, ClipEvent.PlayAll(5), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.Tap(3))
		assertEquals(ClipLoad(3, 2), steps.last().load)
		assertNull(steps.last().state.walkCount)
		assertTrue(steps.last().state.pausedMain)
		assertFalse(steps.last().resumeMain)
	}

	@Test
	fun playClipsWhileASingleClipPlaysTakesItsPauseOver() {
		val steps = run(idle, ClipEvent.Tap(2), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Started(1), ClipEvent.PlayAll(4))
		assertEquals(ClipLoad(0, 2), steps.last().load)
		assertTrue(steps.last().state.pausedMain)
		assertTrue(steps.last().stopAudio)
		assertFalse(steps.last().resumeMain)
	}

	// ---- Reset (a new track list) ------------------------------------------------------------ //

	@Test
	fun resetClearsARowOutcome() {
		val said = run(idle, ClipEvent.Tap(3), ClipEvent.Answer(1, ClipOutcome.NONE, true)).last().state
		val step = nextClipState(said, ClipEvent.Reset)
		assertEquals(ClipPhase.IDLE, step.state.phase)
		assertNull(step.state.row)
		assertFalse(step.resumeMain)
	}

	@Test
	fun resetDuringAClipStopsItAndGivesTheMusicBack() {
		val steps = run(idle, ClipEvent.PlayAll(3), ClipEvent.Answer(1, ClipOutcome.PLAY, true), ClipEvent.Reset)
		assertTrue(steps.last().resumeMain)
		assertTrue(steps.last().stopAudio)
		assertEquals(ClipPhase.IDLE, steps.last().state.phase)
	}

	@Test
	fun resetWithNothingToClearDoesNothing() {
		assertEquals(ClipStep(idle), nextClipState(idle, ClipEvent.Reset))
	}

	// ---- The hand-off rules -------------------------------------------------------------------- //

	@Test
	fun resumeAllowedOnlyToThePlayerItPausedAsItLeftIt() {
		val q = playingIdentity("sq-1", "song-9")
		assertTrue(resumeAllowed(q, playingIdentity("sq-1", "song-9"), nowPaused = true, remote = false))
		// Already playing again (a media key), or stopped and cleared.
		assertFalse(resumeAllowed(q, q, nowPaused = false, remote = false))
		assertFalse(resumeAllowed(q, null, nowPaused = true, remote = false))
		// Next or Previous while paused, or a new queue.
		assertFalse(resumeAllowed(q, playingIdentity("sq-1", "song-10"), nowPaused = true, remote = false))
		assertFalse(resumeAllowed(q, playingIdentity("sq-2", "song-9"), nowPaused = true, remote = false))
		// Another device took the session.
		assertFalse(resumeAllowed(q, q, nowPaused = true, remote = true))
		// Nothing was paused.
		assertFalse(resumeAllowed(null, q, nowPaused = true, remote = false))
	}

	@Test
	fun aRadioStreamIsItsOwnQueueItem() {
		val radio = playingIdentity(null, "radio_123")
		assertTrue(resumeAllowed(radio, playingIdentity(null, "radio_123"), nowPaused = true, remote = false))
		assertFalse(resumeAllowed(radio, playingIdentity(null, "radio_456"), nowPaused = true, remote = false))
		assertNull(playingIdentity("sq", null))
	}

	@Test
	fun clipPausesMainOnlyThisDevicesOwnPlayingAudio() {
		assertTrue(clipPausesMain(localPlaying = true, remoteActive = false))
		// A Chromecast or another device holding the session is left alone (the owner, 2026-11-16).
		assertFalse(clipPausesMain(localPlaying = true, remoteActive = true))
		assertFalse(clipPausesMain(localPlaying = false, remoteActive = false))
		assertFalse(clipPausesMain(localPlaying = false, remoteActive = true))
	}

	// ---- Fix round 1: what a reset keys on (review finding 7) ------------------------------- //

	@Test
	fun theRowsKeyIsPositionAndTitleSoARevalidatedTracklistKeepsAPlayingClip() {
		val cached = listOf(LbTrack(position = 1, title = "A"), LbTrack(position = 2, title = "B"))
		// The revalidated answer carries durations the cached one (written before this build) lacked.
		val fresh = listOf(LbTrack(position = 1, title = "A", duration = 201.5), LbTrack(position = 2, title = "B", duration = 180.0))
		assertEquals(clipRowsKey(cached), clipRowsKey(fresh))
		// Another edition: row 2 is another track.
		assertTrue(clipRowsKey(cached) != clipRowsKey(listOf(LbTrack(1, "A"), LbTrack(2, "C"))))
		assertTrue(clipRowsKey(cached) != clipRowsKey(listOf(LbTrack(1, "A"))))
		assertTrue(clipRowsKey(cached) != clipRowsKey(listOf(LbTrack(2, "A"), LbTrack(1, "B"))))
	}

	// ---- Clips by identity: the not-owned page's rows carry the album's and the track's identity ---- //

	@Test
	fun theRowsKeyIgnoresIdentityArrivingLater() {
		val cached = listOf(LbTrack(position = 1, title = "A"), LbTrack(position = 2, title = "B"))
		val fresh = listOf(LbTrack(position = 1, title = "A", mbid = "rec-1", disc = 1), LbTrack(position = 2, title = "B", mbid = "rec-2", disc = 1))
		assertEquals(clipRowsKey(cached), clipRowsKey(fresh))
	}

	@Test
	fun theNotOwnedPagesRowsCarryTheReleaseGroupTheShownReleaseAndEachRowsRecording() {
		val list = listOf(
			LbTrack(position = 1, title = "A", duration = 200.0, mbid = "rec-1", disc = 1),
			LbTrack(position = 2, title = "B", duration = 180.0, mbid = "rec-2", disc = 2)
		)
		val rows = externalClipTracks("Artist", "Album", rgid = "rg-1", release = "rel-2", tracks = list)
		assertEquals(
			listOf(
				ClipTrack("Artist", "A", "Album", 200_000, rgid = "rg-1", release = "rel-2", recording = "rec-1", disc = 1, position = 1),
				ClipTrack("Artist", "B", "Album", 180_000, rgid = "rg-1", release = "rel-2", recording = "rec-2", disc = 2, position = 2)
			),
			rows
		)
	}

	@Test
	fun anotherEditionsTracklistCarriesThatEditionsRelease() {
		val deluxe = listOf(LbTrack(position = 1, title = "A", mbid = "rec-1d"), LbTrack(position = 2, title = "Bonus", mbid = "rec-9"))
		val rows = externalClipTracks("Artist", "Album (Deluxe)", rgid = "rg-1", release = "rel-deluxe", tracks = deluxe)
		assertEquals(listOf("rel-deluxe", "rel-deluxe"), rows.map { it.release })
		assertEquals(listOf("rec-1d", "rec-9"), rows.map { it.recording })
	}

	@Test
	fun anOlderAnswerWithoutIdentityIsTodaysRow() {
		val rows = externalClipTracks("Artist", "Album", rgid = "", release = "", tracks = listOf(LbTrack(position = 3, title = "A", duration = 100.0)))
		assertEquals("", rows[0].recording)
		assertEquals(0, rows[0].disc)
		// The row carries its position, but with no MBID the request is exactly today's (Ruling D-1).
		val t = rows.single()
		assertEquals(
			listOf("artist" to "Artist", "title" to "A", "album" to "Album", "durationMs" to "100000"),
			clipFindParams(t.artist, t.title, t.album, t.durationMs, t.rgid, t.release, t.recording, t.disc, t.position)
		)
	}

	@Test
	fun aTracklistBodyAsLbBotWritesItReachesTheFindAsRecordingAndDisc() {
		// `GET /api/album/tracklist` at lb-bot 73d232f: the recording is `mbid`, the medium is `disc`; the rest is ignored.
		val body = """{"release_mbid":"rel-9","presenceKnown":false,"tracks":[
			{"title":"A","mbid":"rec-1","position":1,"duration":200.0,"disc":2,"disc_total":2,"disc_tracks":9,"track_id":"t-1"},
			{"title":"B","mbid":"rec-2","position":2,"duration":180.5,"disc":2,"disc_total":2,"disc_tracks":9,"track_id":"t-2"}]}"""
		val list = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }.decodeFromString<app.worbus.domain.manager.LbTracklist>(body)
		assertEquals(listOf("rec-1", "rec-2"), list.tracks.map { it.mbid })
		assertEquals(listOf(2, 2), list.tracks.map { it.disc })
		val rows = externalClipTracks("Artist", "Album", rgid = "rg-1", release = "rel-9", tracks = list.tracks)
		assertEquals(listOf("rec-1", "rec-2"), rows.map { it.recording })
		assertEquals(listOf(2, 2), rows.map { it.disc })
		assertEquals(listOf(1, 2), rows.map { it.position })
	}
}
