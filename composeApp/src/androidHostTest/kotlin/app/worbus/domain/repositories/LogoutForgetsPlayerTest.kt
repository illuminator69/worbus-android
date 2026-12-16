package app.worbus.domain.repositories

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.worbus.domain.models.DomainExplicitStatus
import app.worbus.domain.models.DomainSong
import app.worbus.sourceFile
import app.worbus.ui.core.PlayerUiState
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** B-414: after Log out the next account is not handed the previous one's queue. */
class LogoutForgetsPlayerTest {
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

	@Test
	fun theSavedPlayerStateIsGoneAfterClear() = runBlocking {
		val file = File.createTempFile("player-state", ".preferences_pb").also { it.delete(); it.deleteOnExit() }
		val repo = PlayerStateRepository(PreferenceDataStoreFactory.create(produceFile = { file }))
		repo.setState(PlayerUiState(queue = listOf(song("a")), currentSong = song("a"), currentIndex = 0))
		assertNotNull(repo.savedState())
		repo.clear()
		assertNull(repo.savedState())
		assertEquals(null, resumptionPlan(repo.savedState()))
	}

	@Test
	fun logoutStopsAndForgetsThePlayerBeforeTheSessionGoes() {
		val logout = sourceFile("src/commonMain/kotlin/app/worbus/domain/manager/LoginManager.kt").readText()
			.substringAfter("fun logout() {")
		assertTrue("mediaPlayer.forgetForLogout()" in logout)
		assertTrue(logout.indexOf("forgetForLogout") < logout.indexOf("sessionManager.logout()"))
		val player = sourceFile("src/commonMain/kotlin/app/worbus/shared/MediaPlayer.kt").readText()
			.substringAfter("suspend fun forgetForLogout()").substringBefore("\n\t}")
		assertTrue("awaitRemoteClear()" in player && "stateRepository.clear()" in player && "setRemoteState(null)" in player)
	}
}
