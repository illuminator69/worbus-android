package app.worbus.util

import app.worbus.data.database.entities.AlbumEntity
import app.worbus.data.database.entities.SongEntity
import app.worbus.data.database.mappers.toEntity
import app.worbus.data.database.relations.AlbumWithSongs
import app.worbus.domain.models.DomainAlbum
import app.worbus.domain.models.DomainExplicitStatus
import app.worbus.domain.models.DomainSong
import app.worbus.domain.models.DomainSongArtist
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

class AlbumArtistsTest {
	private val peggy = DomainSongArtist("ar1", "JPEGMAFIA")
	private val danny = DomainSongArtist("ar2", "Danny Brown")
	private val joint = DomainSongArtist("ar9", "JPEGMAFIA & Danny Brown")

	private fun song(id: String, vararg albumArtists: DomainSongArtist) = DomainSong(
		id = id, title = "Song $id", artistName = "Artist", artistId = "ar1", albumTitle = "Album",
		albumId = "al", parentId = null, comment = null, trackNumber = 1, discNumber = 1,
		isrc = emptyList(), year = null, genre = null, genres = emptyList(), moods = emptyList(),
		duration = 200.seconds, bpm = null, contributors = emptyList(), userRating = null,
		averageRating = null, bitRate = null, bitDepth = null, sampleRate = null,
		audioChannelCount = null, replayGain = null, fileSize = 0, fileExtension = null,
		mimeType = null, filePath = null, starredAt = null, coverArtId = null, musicBrainzId = null,
		explicitStatus = DomainExplicitStatus.Unknown, artists = emptyList(), albumArtists = albumArtists.toList()
	)

	private fun album(artistId: String = "ar1", artistName: String? = "JPEGMAFIA & Danny Brown", songs: List<DomainSong> = emptyList()) =
		DomainAlbum(
			id = "al", name = "Scaring the Hoes", artistName = artistName, artistId = artistId, year = 2023,
			coverArtId = null, genre = null, genres = emptyList(), songCount = songs.size, duration = null,
			createdAt = Instant.fromEpochMilliseconds(0), starredAt = null, lastPlayedAt = null,
			userRating = null, version = null, musicBrainzId = null, songs = songs
		)

	// ---- who an album is credited to ----

	@Test
	fun theSongsAlbumArtistsInOrderEachOnce() {
		assertEquals(listOf(peggy, danny), album().creditedArtists(listOf(song("1", peggy, danny), song("2", danny, peggy))))
		assertEquals(listOf(peggy), album().creditedArtists(listOf(song("1", peggy), song("2", peggy))))
		// Songs that differ: every one of them, first seen first.
		assertEquals(listOf(peggy, danny), album().creditedArtists(listOf(song("1", peggy), song("2", peggy, danny))))
	}

	@Test
	fun theAlbumsOwnArtistWhenTheSongsCreditNobody() {
		val own = listOf(DomainSongArtist("ar1", "JPEGMAFIA & Danny Brown"))
		assertEquals(own, album().creditedArtists(emptyList()))
		assertEquals(own, album().creditedArtists(listOf(song("1"), song("2", DomainSongArtist("", "x")))))
		assertEquals(emptyList(), album(artistId = "").creditedArtists(emptyList()))
	}

	// ---- what a tap on the artist opens ----

	private suspend fun open(album: DomainAlbum, songs: List<DomainSong>, held: Set<String>) =
		artistToOpen(album, { songs }, { ids -> ids.filterTo(HashSet()) { it in held } })

	@Test
	fun twoCreditedArtistsHeldAreAChoice() = runBlocking<Unit> {
		assertEquals(ArtistOpen.Choose(listOf(peggy, danny)), open(album(), listOf(song("1", peggy, danny)), setOf("ar1", "ar2")))
	}

	@Test
	fun oneCreditedArtistOpensTheAlbumsOwnWhateverTheSongsSay() = runBlocking<Unit> {
		assertEquals(ArtistOpen.Page("ar1"), open(album(), listOf(song("1", danny)), setOf("ar1", "ar2")))
		assertEquals(ArtistOpen.Page("ar9"), open(album(artistId = "ar9"), listOf(song("1", joint)), setOf("ar9")))
		assertEquals(ArtistOpen.Page("ar1"), open(album(), emptyList(), emptySet()))
		assertEquals(ArtistOpen.Page("ar1"), open(album(), listOf(song("1", peggy, DomainSongArtist("", "x"))), setOf("ar1")))
	}

	@Test
	fun onlyArtistsRoomHoldsAreOffered() = runBlocking<Unit> {
		val songs = listOf(song("1", peggy, danny))
		assertEquals(ArtistOpen.Page("ar2"), open(album(), songs, setOf("ar2")))
		assertEquals(ArtistOpen.Page("ar1"), open(album(), songs, setOf("ar1")))
		assertEquals(ArtistOpen.Page("ar1"), open(album(), songs, emptySet()))
	}

	@Test
	fun aReadThatFailsOpensTheAlbumsOwnArtist() = runBlocking<Unit> {
		assertEquals(ArtistOpen.Page("ar1"), artistToOpen(album(), { error("no") }, { it.toSet() }, onError = {}))
		assertEquals(ArtistOpen.Page("ar1"), artistToOpen(album(), { listOf(song("1", peggy, danny)) }, { error("no") }, onError = {}))
	}

	@Test
	fun aSecondTapDoesNotStackTheSamePageTwice() {
		val stack = mutableListOf("album")
		stack.addUnlessOnTop("artist:1")
		stack.addUnlessOnTop("artist:1")
		assertEquals(listOf("album", "artist:1"), stack)
		// The same page further down is another visit.
		stack.addUnlessOnTop("album")
		stack.addUnlessOnTop("artist:1")
		assertEquals(listOf("album", "artist:1", "album", "artist:1"), stack)
	}

	// ---- "More by …" ----

	@Test
	fun moreByNamesTheArtistWhoseAlbumsItListsOnAJointAlbum() {
		assertEquals("JPEGMAFIA", moreByArtistName(album(), listOf(song("1", peggy, danny))))
		assertEquals("Danny Brown", moreByArtistName(album(artistId = "ar2"), listOf(song("1", peggy, danny))))
		// One credited artist: unchanged, whatever that artist is called in the songs.
		assertEquals("JPEGMAFIA & Danny Brown", moreByArtistName(album(), listOf(song("1", joint))))
		assertEquals("JPEGMAFIA & Danny Brown", moreByArtistName(album(artistId = "ar7"), listOf(song("1", peggy, danny))))
		assertEquals(null, moreByArtistName(album(artistName = null), emptyList()))
	}

	// ---- the artist page's read ----

	private fun row(artistId: String, vararg songs: List<DomainSongArtist>) = AlbumWithSongs(
		album = AlbumEntity(
			albumId = "al", name = null, artistName = null, artistId = artistId, year = null, coverArtId = "",
			genre = null, genres = emptyList(), songCount = 0, duration = null,
			createdAt = Instant.fromEpochMilliseconds(0), starredAt = null, lastPlayedAt = null,
			userRating = null, version = null, musicBrainzId = null, isExternal = false
		),
		songs = songs.mapIndexed { i, credits -> song("s$i", *credits.toTypedArray()).toEntity() }
	)

	@Test
	fun aLandedAlbumConcernsEachCreditedArtist() {
		val landed = row("ar1", listOf(peggy, danny))
		assertTrue(landed.isCreditedTo("ar1"))
		assertTrue(landed.isCreditedTo("ar2"))
		assertFalse(landed.isCreditedTo("ar3"))
		assertTrue(row("ar1").isCreditedTo("ar1"))
		assertFalse(row("ar1").isCreditedTo(""))
	}

	private suspend fun pageIds(credited: List<String>, hasOwn: Boolean, byName: List<String>) =
		albumIdsWithNameFallback(
			credited = credited,
			hasOwn = { hasOwn },
			byName = { byName },
			// The store's order for this test: the ids' own.
			newestFirst = { ids -> ids.distinct().sorted() }
		)

	@Test
	fun theNameFallbackSurvivesAJointAlbum() = runBlocking<Unit> {
		// Albums of its own: the id's answer alone.
		assertEquals(listOf("b", "a"), pageIds(listOf("b", "a"), hasOwn = true, byName = listOf("c")))
		// None at all: by name, as before.
		assertEquals(listOf("c", "a"), pageIds(emptyList(), hasOwn = false, byName = listOf("c", "a")))
		// Only credited ones: the by-name rows and those, each once, in the store's order.
		assertEquals(listOf("a", "b", "c"), pageIds(listOf("b", "a"), hasOwn = false, byName = listOf("c", "a")))
		assertEquals(listOf("j"), pageIds(listOf("j"), hasOwn = false, byName = emptyList()))
	}

	// ---- the targeted sync ----

	@Test
	fun aSongsAlbumArtistsMakeTheArtistListStaleToo() {
		val songs: List<SongEntity> = listOf(song("1", peggy, danny).toEntity())
		val ids = syncedArtistIds(listOf("ar1"), songs)
		assertEquals(listOf("ar1", "ar2"), ids)
		assertTrue(app.worbus.domain.manager.artistListStale(0, ids, setOf("ar1")))
		assertFalse(app.worbus.domain.manager.artistListStale(0, ids, setOf("ar1", "ar2")))
	}

	@Test
	fun aLandedAlbumLeavesAppearsOn() {
		val landed = album().copy(id = "joint")
		val guest = album().copy(id = "guest")
		assertEquals(listOf(guest), appearsOnWithout(listOf(landed, guest), own = listOf(landed)))
		assertEquals(listOf(landed, guest), appearsOnWithout(listOf(landed, guest), own = emptyList()))
	}
}
