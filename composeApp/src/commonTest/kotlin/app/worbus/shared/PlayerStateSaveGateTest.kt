package app.worbus.shared

import app.worbus.domain.models.DomainExplicitStatus
import app.worbus.domain.models.DomainSong
import app.worbus.ui.core.PlayerUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** B-414: the saver cannot write player state again after a logout cleared it. */
class PlayerStateSaveGateTest {
	private val empty = PlayerUiState()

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

	private fun playing(id: String) = PlayerUiState(queue = listOf(song(id)), currentSong = song(id), currentIndex = 0)

	@Test
	fun aSampleTakenBeforeTheLogoutIsNotWrittenAfterIt() = runBlocking {
		val gate = PlayerStateSaveGate()
		var live = playing("a")
		val stale = live
		val log = mutableListOf<String>()
		gate.forget { live = empty; log += "clear" }
		gate.save(stale, { live }) { log += "write" }
		// the saved state is cleared and nothing wrote it back
		assertEquals(listOf("clear"), log)
	}

	@Test
	fun aWriteInFlightFinishesBeforeTheClearStarts() = runBlocking {
		val gate = PlayerStateSaveGate()
		val live = playing("b")
		val release = CompletableDeferred<Unit>()
		val log = mutableListOf<String>()
		val saving = async { gate.save(live, { live }) { log += "write-start"; release.await(); log += "write-end" } }
		while (log.isEmpty()) delay(5)
		val forgetting = async { gate.forget { log += "clear" } }
		delay(50)
		assertEquals(listOf("write-start"), log, "the clear waits for the write")
		release.complete(Unit)
		saving.await(); forgetting.await()
		assertEquals(listOf("write-start", "write-end", "clear"), log)
	}

	@Test
	fun aSaveWhileNothingWasForgottenWritesTheSampledState() = runBlocking {
		val gate = PlayerStateSaveGate()
		val live = playing("c")
		var written: PlayerUiState? = null
		gate.save(live, { live }) { written = it }
		assertEquals(live, written)
	}
}
