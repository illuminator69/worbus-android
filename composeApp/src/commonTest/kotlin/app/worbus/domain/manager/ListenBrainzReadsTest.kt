package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Discovery stage 2, Task A1: the three ListenBrainz reads (PROTOCOL §15.8) as this app decodes and
 * reads them. `cachedGet` hands a reader null for anything that is not a 2xx answer (an lb-bot older
 * than the routes answers 404, which reads as RouteUnknown and stores nothing), so each reader's null
 * is "no such row": no order, no label, no tiles. An artist ListenBrainz does not know is an answer
 * (`known: false`), and it changes nothing on the page either.
 */
class ListenBrainzReadsTest {
	private fun popularity(body: String) = lbWireJson.decodeFromString(LbArtistPopularity.serializer(), body)
	private fun chart(body: String) = lbWireJson.decodeFromString(LbListenBrainzChart.serializer(), body)
	private fun missing(body: String) = lbWireJson.decodeFromString(LbPlaylistsMissing.serializer(), body)

	private val radiohead = """
		{"mbid": "a74b1b7f-71a5-4011-9441-d0b5e4122711", "source": "ListenBrainz", "known": true,
		 "albums": [
		  {"rgid": "B1", "plays": 9000000, "listeners": 400000, "type": "Album", "secondaryTypes": [], "popular": true},
		  {"rgid": "b2", "plays": 5000000, "listeners": 300000, "type": "Single", "secondaryTypes": [], "popular": false},
		  {"rgid": "b3", "plays": 3000000000, "listeners": 200000, "type": "Album", "secondaryTypes": ["Live"], "popular": false},
		  {"rgid": "", "plays": 7, "listeners": 1, "type": "Album", "secondaryTypes": [], "popular": true}
		 ],
		 "fetchedAt": 1763330000.25}
	""".trimIndent()

	@Test
	fun aKnownArtistsRowsAreItsPlaysByReleaseGroupAndLbBotsThreePopular() {
		val answer = popularity(radiohead)
		val read = lbPopularityOf(answer)!!
		// Keyed lower-case, as lb-bot's discography rows are; a row without an rgid is dropped.
		assertEquals(mapOf("b1" to 9_000_000L, "b2" to 5_000_000L, "b3" to 3_000_000_000L), read.plays)
		// `popular` is lb-bot's mark, read as given and never recomputed here.
		assertEquals(setOf("b1"), read.popular)
	}

	@Test
	fun anArtistListenBrainzDoesNotKnowChangesNothing() {
		val unknown = popularity("""{"mbid": "x", "source": "ListenBrainz", "known": false, "albums": [], "fetchedAt": 1.0}""")
		assertFalse(unknown.known)
		assertNull(lbPopularityOf(unknown))
		// Known, but with no rows: nothing to order by either.
		assertNull(lbPopularityOf(popularity("""{"known": true, "albums": []}""")))
	}

	@Test
	fun anOlderLbBotsAnswerIsNoRow() {
		// The hub forwards lb-bot's 404; it is RouteUnknown and `cachedGet` emits null for it.
		assertEquals(LbBotManager.LbError.RouteUnknown, lbFailureOf(404, """{"error": "not found"}"""))
		assertNull(lbPopularityOf(null))
		assertTrue(lbChartAlbums(null).isEmpty())
		assertNull(weeklyMissingOf(null))
		// A body that is not one of these answers is never "known" and never "ready", so it is not kept.
		assertFalse(popularity("""{"error": "not found"}""").known)
		assertFalse(chart("""{"error": "not found"}""").ready)
	}

	@Test
	fun theChartIsReadOnlyOnceListenBrainzHasComputedIt() {
		val notReady = chart("""{"range": "week", "source": "ListenBrainz", "albums": [], "artists": [], "ready": false, "fetchedAt": 1.0}""")
		assertFalse(notReady.ready)
		assertTrue(lbChartAlbums(notReady).isEmpty())
		val ready = chart(
			"""
			{"range": "week", "source": "ListenBrainz", "ready": true, "fetchedAt": 1763330000.5,
			 "albums": [
			  {"rgid": "rg1", "title": "OK Computer", "artist": "Radiohead", "artistMbids": ["a7"], "plays": 1200,
			   "coverUrl": "https://coverartarchive.org/release/r1/front-250", "releaseOwned": true, "releaseAlbumId": "nd1"},
			  {"rgid": "rg2", "title": "Kid A", "artist": "Radiohead", "artistMbids": [], "plays": 900,
			   "coverUrl": "", "releaseOwned": false, "releaseAlbumId": ""},
			  {"rgid": "", "title": "No id", "artist": "Nobody", "plays": 5, "coverUrl": "", "releaseOwned": false}
			 ],
			 "artists": [{"mbid": "a7", "name": "Radiohead", "plays": 5000, "owned": true, "artistId": "ar1"}]}
			""".trimIndent()
		)
		val albums = lbChartAlbums(ready)
		// As browse albums, so the Charts page and Discover's stack draw and open them as Deezer's rows.
		assertEquals(listOf("rg1", "rg2"), albums.map { it.rgid })
		assertEquals(LbBrowseAlbum(
			rgid = "rg1", title = "OK Computer", artist = "Radiohead",
			coverUrl = "https://coverartarchive.org/release/r1/front-250", releaseOwned = true, releaseAlbumId = "nd1"
		), albums[0])
		// No cover given: the Archive's front of the release group.
		assertEquals(LbBotManager.caaCoverUrl("rg2"), albums[1].coverUrl)
		assertEquals("Radiohead", ready.artists.single().name)
	}

	@Test
	fun theWeeklyPlaylistsMissingAlbums() {
		val answer = missing(
			"""
			{"albums": [
			  {"groupId": "g1", "rgid": "rg1", "artist": "Wolf Alice", "album": "Blue Weekend",
			   "coverUrl": "https://coverartarchive.org/release-group/rg1/front-250", "missingCount": 3, "total": 11,
			   "playlists": ["Weekly Exploration for x"]},
			  {"groupId": "g2", "rgid": "", "artist": "Old", "album": "Scan", "missingCount": 1, "total": 9}
			 ],
			 "looseTracks": 4, "scannedAt": 1763300000, "pendingRescan": 2}
			""".trimIndent()
		)
		val read = weeklyMissingOf(answer)!!
		assertEquals(listOf("rg1"), read.albums.map { it.rgid })
		assertEquals(listOf("Weekly Exploration for x"), read.albums.single().playlists)
		assertEquals(4, read.looseTracks)
		// Before any scan: `scannedAt: null`, and the row has nothing to show.
		val before = missing("""{"albums": [], "looseTracks": 0, "scannedAt": null, "pendingRescan": 0}""")
		assertNull(before.scannedAt)
		assertNull(weeklyMissingOf(before))
		// A scan that found nothing: nothing to show either, loose tracks or not.
		assertNull(weeklyMissingOf(missing("""{"albums": [], "looseTracks": 6, "scannedAt": 1763300000}""")))
	}

	/*
	 * Post-walk fix B-499: a page opened on another page's state draws its strip at once, before a read of
	 * Room can answer, so the answer this process has already read is kept in memory and handed to the next
	 * page synchronously; a new visit then orders by plays when the answer is there.
	 */
	@Test
	fun theLastPopularityThisProcessReadIsHandedToTheNextVisit() {
		val memo = PopularityMemo(max = 2)
		assertNull(memo.peek("a"))
		val read = lbPopularityOf(popularity(radiohead))
		memo.put("A", read)
		assertEquals(read, memo.peek("a")?.popularity)
		// "Nothing to order by" is remembered too, apart from "never read".
		memo.put("b", null)
		assertTrue(memo.peek("b") != null)
		assertNull(memo.peek("b")?.popularity)
		// The oldest goes past the bound; a read refreshes an artist's place.
		memo.peek("a")
		memo.put("a", read)
		memo.put("c", null)
		assertNull(memo.peek("b"))
		assertTrue(memo.peek("a") != null)
		assertTrue(memo.peek("c") != null)
		// Blank is never remembered.
		memo.put("", read)
		assertNull(memo.peek(""))
	}

	/* Post-walk fix B-500: a restored "Popular on ListenBrainz" sort holds until the answer, from the page's first frame. */
	@Test
	fun thePopularityIsPendingFromTheFirstFrameUntilItIsKnownOrCannotBe() {
		// Before the artist has loaded, its MBID is not known yet: pending where the route is.
		assertTrue(popularityPending(supported = true, mbid = "", loaded = false, remembered = false))
		// Loaded with no MBID: there will be no answer.
		assertFalse(popularityPending(supported = true, mbid = "", loaded = true, remembered = false))
		// An MBID: pending until an answer, unless this process already has one.
		assertTrue(popularityPending(supported = true, mbid = "m", loaded = true, remembered = false))
		assertFalse(popularityPending(supported = true, mbid = "m", loaded = true, remembered = true))
		// A hub without the route never answers.
		assertFalse(popularityPending(supported = false, mbid = "m", loaded = false, remembered = false))
	}

	/*
	 * Residual B-516: lb-bot tells the hub `playlistsScanned` when the weekly row's answer changes, and the hub
	 * broadcasts it as a `library` frame naming no album. It re-reads the weekly row, and nothing of the
	 * library: no ownership watermark, no Room sweep, no artist page's bump. A frame that does name a landing
	 * is the library's as before, and the weekly row is re-read for it too (a filled album leaves the row).
	 */
	@Test
	fun aPlaylistScanReReadsTheWeeklyRowAndNothingOfTheLibrary() {
		assertEquals(LibraryFrameEffect(library = false, weeklyRow = true), libraryFrameEffect(EVENT_PLAYLISTS_SCANNED))
		assertEquals("playlistsScanned", EVENT_PLAYLISTS_SCANNED)
		assertEquals(LibraryFrameEffect(library = true, weeklyRow = true), libraryFrameEffect(EVENT_PLACED))
		assertEquals(LibraryFrameEffect(library = true, weeklyRow = true), libraryFrameEffect(EVENT_INDEXED))
		assertEquals(LibraryFrameEffect(library = true, weeklyRow = false), libraryFrameEffect(EVENT_ARTIST_SCANNED))
		// An event from a newer lb-bot is the library's, as every unknown frame was.
		assertEquals(LibraryFrameEffect(library = true, weeklyRow = true), libraryFrameEffect("somethingNew"))
	}
}
