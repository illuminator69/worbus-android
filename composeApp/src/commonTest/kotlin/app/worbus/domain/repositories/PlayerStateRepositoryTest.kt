package app.worbus.domain.repositories

import kotlinx.serialization.json.Json
import app.worbus.domain.models.DomainExplicitStatus
import app.worbus.domain.models.DomainSong
import app.worbus.ui.core.PlayerUiState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/*
 * Q-049: what a launch reads back and what it does with it. "Nothing persisted" and "no longer
 * decodes" both have to come out as an answer — the launch used to wait for a state that did
 * decode, and on a fresh install that wait never ended and nothing was ever persisted behind it.
 */
class PlayerStateRepositoryTest {
	private fun song(id: String) = DomainSong(
		id = id, title = "Song $id", artistName = "Artist", artistId = "ar", albumTitle = "Album",
		albumId = "al", parentId = null, comment = null, trackNumber = 1, discNumber = 1,
		isrc = emptyList(), year = null, genre = null, genres = emptyList(), moods = emptyList(),
		duration = 200.seconds, bpm = null, contributors = emptyList(), userRating = null,
		averageRating = null, bitRate = null, bitDepth = null, sampleRate = null,
		audioChannelCount = null, replayGain = null, fileSize = 0, fileExtension = null,
		mimeType = null, filePath = null, starredAt = null, coverArtId = null, musicBrainzId = null,
		explicitStatus = DomainExplicitStatus.Unknown, artists = emptyList(), albumArtists = emptyList()
	)

	private val playing = PlayerUiState(
		queue = listOf(song("a"), song("b"), song("c")),
		currentSong = song("b"),
		currentIndex = 1,
		isPaused = false,
		isLoading = true,
		progress = 0.4f,
		savedQueueId = "q1"
	)

	@Test
	fun nothingPersistedIsAnAnswer() {
		val decoded = decodePlayerState(null)
		assertTrue(decoded.isSuccess)
		assertNull(decoded.getOrThrow())
	}

	@Test
	fun aStateThatNoLongerDecodesIsAFailureNotAWait() {
		assertTrue(decodePlayerState("not json at all").isFailure)
		// Well-formed, but not this build's shape.
		assertTrue(decodePlayerState("""{"queue": "not a list"}""").isFailure)
	}

	@Test
	fun whatWasPersistedComesBackAsItWas() {
		assertEquals(playing, decodePlayerState(Json.encodeToString(playing)).getOrThrow())
	}

	@Test
	fun aFieldFromANewerBuildIsIgnored() {
		assertEquals(
			PlayerUiState(currentIndex = 2),
			decodePlayerState("""{"currentIndex": 2, "addedLater": true}""").getOrThrow()
		)
	}

	@Test
	fun aSavedQueueIsRestoredPausedIntoAnEmptyPlayer() {
		assertEquals(
			playing.copy(isPaused = true, isLoading = false),
			stateToRestore(playing, current = PlayerUiState())
		)
	}

	@Test
	fun nothingSavedRestoresNothing() {
		assertNull(stateToRestore(null, current = PlayerUiState()))
	}

	@Test
	fun aQueueAlreadyStartedIsNotReplaced() {
		val started = PlayerUiState(queue = listOf(song("x")), currentIndex = 0)
		assertNull(stateToRestore(playing, current = started))
	}

	// ---- B-580: resuming Worbus from the saved queue (the shade's resume player, a media button).

	@Test
	fun theResumptionPlanIsTheSavedQueueItsIndexAndTheSongsPosition() {
		val plan = resumptionPlan(playing)!!
		assertEquals(listOf("a", "b", "c"), plan.ids)
		assertEquals(1, plan.index)
		assertEquals(80_000L, plan.positionMs) // 0.4 of 200 s
	}

	@Test
	fun anIndexThatPointsNowhereResumesAtTheFirstSong() {
		val plan = resumptionPlan(playing.copy(currentIndex = 9))!!
		assertEquals(0, plan.index)
		assertEquals(80_000L, plan.positionMs)
	}

	@Test
	fun nothingSavedOrAnEmptyQueueHasNoResumptionPlan() {
		assertNull(resumptionPlan(null))
		assertNull(resumptionPlan(PlayerUiState()))
	}

	@Test
	fun theRestoreRuleRefusesAPlayerThatAlreadyHoldsItems() {
		assertNull(stateToRestore(playing, current = PlayerUiState(), playerItemIds = listOf("a", "b", "c")))
		// and still restores into an empty player
		assertEquals(
			playing.copy(isPaused = true, isLoading = false),
			stateToRestore(playing, current = PlayerUiState(), playerItemIds = emptyList())
		)
	}

	@Test
	fun theQueueTheServiceLoadedIsAdoptedAsTheScreensQueue() {
		val adopted = adoptedState(playing.copy(isShuffleEnabled = true, repeatMode = 2, playbackSpeed = 1.5f), PlayerUiState(), PlayerHeld(listOf("a", "b", "c")))!!
		assertEquals(playing.queue, adopted.queue)
		assertEquals(false, adopted.isShuffleEnabled)
		assertEquals(0, adopted.repeatMode)
		assertEquals(false, adopted.isLoading)
	}

	@Test
	fun anotherQueueInThePlayerOrAScreenThatShowsOneIsNotAdopted() {
		assertNull(adoptedState(playing, PlayerUiState(), PlayerHeld(listOf("x", "y"))))
		assertNull(adoptedState(playing, PlayerUiState(queue = listOf(song("x"))), PlayerHeld(listOf("a", "b", "c"))))
		assertNull(adoptedState(playing, PlayerUiState(), PlayerHeld()))
		assertNull(adoptedState(null, PlayerUiState(), PlayerHeld(listOf("a"))))
	}

	@Test
	fun theScreenTakesTheModesOfThePlayerNotTheSavedOnes() {
		val saved = playing.copy(isShuffleEnabled = true, repeatMode = 2, playbackSpeed = 1.5f)
		val adopted = adoptedState(saved, PlayerUiState(), PlayerHeld(listOf("a", "b", "c"), shuffle = true, repeatMode = 1, speed = 1.25f))!!
		assertEquals(true, adopted.isShuffleEnabled)
		assertEquals(1, adopted.repeatMode)
		assertEquals(1.25f, adopted.playbackSpeed)
		assertNull(adopted.playOrder)
		val plain = adoptedState(saved, PlayerUiState(), PlayerHeld(listOf("a", "b", "c")))!!
		assertEquals(false, plain.isShuffleEnabled)
		assertEquals(0, plain.repeatMode)
	}

	// ---- N-A: a skipped restore keeps the saved queue and shows the player's own queue.

	@Test
	fun aSkippedRestoreWithAnEmptyScreenDoesNotSave() {
		assertEquals(false, shouldPersistState(PlayerUiState(), restoreSkipped = true))
		assertEquals(true, shouldPersistState(PlayerUiState(), restoreSkipped = false)) // a Clear queue still saves
		assertEquals(true, shouldPersistState(playing, restoreSkipped = true)) // the screen holds a queue again
	}

	@Test
	fun thePlayersQueueIsRebuiltInItsOrderWithItsCurrentSongAndModes() {
		val held = PlayerHeld(listOf("x", "y", "z"), shuffle = true, repeatMode = 2, speed = 1.5f, index = 1, positionMs = 50_000)
		val r = rebuiltFromPlayer(PlayerUiState(), held, listOf(song("z"), song("x"), song("y")))!!
		val st = r.state!!
		assertEquals(listOf("x", "y", "z"), st.queue.map { it.id })
		assertEquals(1, st.currentIndex)
		assertEquals("y", st.currentSong?.id)
		assertEquals(0.25f, st.progress)
		assertEquals(true, st.isShuffleEnabled)
		assertEquals(2, st.repeatMode)
		assertEquals(0, r.missing)
	}

	@Test
	fun aSongRoomLacksLeavesTheScreenEmptyRatherThanOutOfStep() {
		val held = PlayerHeld(listOf("x", "gone", "z"), index = 2)
		val r = rebuiltFromPlayer(PlayerUiState(), held, listOf(song("x"), song("z")))!!
		assertNull(r.state) // a two-song screen queue over a three-item player would put every index after "gone" out of step
		assertEquals(1, r.missing)
		assertNull(rebuiltFromPlayer(PlayerUiState(), PlayerHeld(listOf("gone")), emptyList())!!.state)
		assertNull(rebuiltFromPlayer(playing, PlayerHeld(listOf("a")), listOf(song("a"))))
		assertNull(rebuiltFromPlayer(PlayerUiState(), PlayerHeld(), listOf(song("a"))))
	}
}
