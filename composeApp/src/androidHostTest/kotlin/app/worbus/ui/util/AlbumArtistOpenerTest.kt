package app.worbus.ui.util

import androidx.compose.runtime.mutableStateOf
import app.worbus.domain.models.DomainAlbum
import app.worbus.domain.models.DomainSongArtist
import app.worbus.util.ArtistOpen
import app.worbus.util.artistToOpen
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant

/** B-687: the taps of "View artist" on an album, with the read and the screen's state scripted. */
class AlbumArtistOpenerTest {
	private val album = DomainAlbum(
		id = "al", name = "Joint", artistName = "A & B", artistId = "a", year = 2023,
		coverArtId = "cover", genre = null, genres = emptyList(), songCount = 0, duration = null,
		createdAt = Instant.fromEpochMilliseconds(0), starredAt = null, lastPlayedAt = null,
		userRating = null, version = null, musicBrainzId = null, isExternal = false, songs = emptyList()
	)
	private val both = ArtistOpen.Choose(listOf(DomainSongArtist("a", "A"), DomainSongArtist("b", "B")))

	private val asking = mutableStateOf<ArrayList<String>?>(null)
	private val pushed = mutableListOf<String>()
	private var reads = 0
	private var onScreen = true

	private fun opener(resolve: suspend (DomainAlbum) -> ArtistOpen) = AlbumArtistOpener(
		scope = CoroutineScope(Dispatchers.Unconfined),
		asking = asking,
		resolve = { reads++; resolve(it) },
		resumed = { onScreen },
		push = { pushed.add(it) }
	)

	@Test
	fun oneArtistOpensItsPage() {
		opener { ArtistOpen.Page("a") }.open(album)
		assertEquals(listOf("a"), pushed)
		assertNull(asking.value)
	}

	@Test
	fun severalArtistsAreAskedAbout() {
		opener { both }.open(album)
		assertEquals(emptyList<String>(), pushed)
		assertEquals<List<String>?>(listOf("cover", "a", "A", "b", "B"), asking.value)
	}

	@Test
	fun aSecondTapWhileTheFirstIsReadIsTheSameRequest() {
		val answer = CompletableDeferred<ArtistOpen>()
		val opener = opener { answer.await() }
		opener.open(album)
		opener.open(album)
		answer.complete(ArtistOpen.Page("a"))
		assertEquals(1, reads)
		assertEquals(listOf("a"), pushed)
	}

	@Test
	fun aTapWhileAskingReadsNothing() {
		val opener = opener { both }
		opener.open(album)
		opener.open(album)
		assertEquals(1, reads)
	}

	@Test
	fun anAnswerThatArrivesAfterTheScreenWasLeftDoesNothing() {
		for (late in listOf(ArtistOpen.Page("a"), both)) {
			val answer = CompletableDeferred<ArtistOpen>()
			onScreen = true
			opener { answer.await() }.open(album)
			onScreen = false
			answer.complete(late)
			assertEquals(emptyList<String>(), pushed)
			assertNull(asking.value)
		}
	}

	@Test
	fun aFailedReadOpensTheAlbumsOwnArtist() {
		opener {
			artistToOpen(it, songs = { error("no database") }, held = { ids -> ids.toSet() }, onError = {})
		}.open(album)
		assertEquals(listOf("a"), pushed)
		assertNull(asking.value)
	}
}
