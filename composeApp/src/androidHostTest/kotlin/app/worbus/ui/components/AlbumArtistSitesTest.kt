package app.worbus.ui.components

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B-687: every place that opens an album's artist goes through `AlbumArtistOpener`, which asks on a
 * joint album. A new `ArtistDetail(…)` anywhere in the app fails here until it is listed: if it opens
 * an ALBUM's artist it must use the opener instead.
 */
class AlbumArtistSitesTest {
	private val sources = sourceFile("src/commonMain/kotlin/app/worbus").walkTopDown()
		.filter { it.extension == "kt" }
		.associate { it.path.substringAfter("app/worbus/") to it.readText() }

	/** The argument of each `ArtistDetail(…)` push, by file: a song's, an artist's or lb-bot's own id. */
	private val allowed = mapOf(
		"ui/components/sheets/SongSheet.kt" to listOf("id", "id"),
		"ui/screens/artist/ArtistDetailScreen.kt" to listOf("leave.artistId", "artist.id"),
		"ui/screens/artist/ArtistListScreen.kt" to listOf("artist.id"),
		"ui/screens/artist/components/ListItem.kt" to listOf("artist.id"),
		"ui/screens/collection/CollectionDetailScreen.kt" to listOf("leave.artistId"),
		"ui/screens/collection/components/SongRowDropdown.kt" to listOf("song.artistId"),
		"ui/screens/external/ExternalAlbumScreen.kt" to listOf("target.artistId"),
		"ui/screens/follows/FollowsScreen.kt" to listOf("follow.artistId"),
		"ui/screens/fresh/FreshScreen.kt" to listOf("release.artistId"),
		// Recents' ARTIST entry (and its row for a starred artist's own page), not an album's "View artist".
		"ui/screens/library/LibraryScreen.kt" to listOf("source.artistId"),
		"ui/screens/listening/ListeningStats.kt" to listOf("target.artistId"),
		"ui/screens/matches/LibraryMatchesScreen.kt" to listOf("id"),
		"ui/screens/nowPlaying/components/controls/MoreButton.kt" to listOf("song.artistId", "id"),
		"ui/screens/nowPlaying/components/rows/InfoRow.kt" to listOf("id"),
		"ui/screens/queue/QueueScreen.kt" to listOf("selected.artistId", "id"),
		"ui/screens/search/SearchScreen.kt" to listOf("it.id"),
		"ui/screens/song/components/Item.kt" to listOf("it"),
		"ui/screens/stats/StatisticsScreen.kt" to listOf("stats.artist.id"),
		"ui/util/AlbumArtistOpener.kt" to listOf("id")
	)

	@Test
	fun noNewSitePushesAnArtistPageUnlisted() {
		val push = Regex("""Screen\.ArtistDetail\(\s*([A-Za-z_][\w.]*)""")
		val found = sources.mapValues { (_, text) -> push.findAll(text).map { it.groupValues[1] }.toList() }
			.filterValues { it.isNotEmpty() }
		assertEquals(allowed.toSortedMap(), found.toSortedMap())
	}

	@Test
	fun eachAlbumSiteUsesTheOpenerAndHostsItsChooser() {
		val sites = listOf(
			"ui/screens/collection/components/HeadingRow.kt",
			"ui/screens/collection/components/TopBar.kt",
			"ui/screens/collection/components/MoreByArtistRow.kt",
			"ui/screens/collection/components/SimilarAlbumsRow.kt",
			"ui/screens/album/components/GridItem.kt",
			"ui/screens/album/components/ListItem.kt",
			"ui/screens/search/SearchScreen.kt",
			"ui/screens/library/LibraryScreen.kt"
		)
		for (site in sites) {
			val text = sources.getValue(site)
			assertTrue("rememberAlbumArtistOpener()" in text, "$site makes no opener")
			assertTrue(".open(" in text, "$site opens no album's artist through it")
			assertTrue(".Chooser()" in text, "$site hosts no chooser")
		}
	}

	@Test
	fun theArtistPagesReadTheNameFallbackThroughOneFunction() {
		val readers = sources.filterValues { "getAlbumsByArtistName(" in it || "getAlbumIdsByArtistName(" in it }.keys
		assertEquals(setOf("data/database/dao/AlbumDao.kt", "util/AlbumArtists.kt"), readers)
	}

	@Test
	fun theTargetedSyncSeesTheSongsAlbumArtists() {
		assertTrue("syncedArtistIds(" in sources.getValue("domain/repositories/DbRepository.kt"))
		assertTrue("isCreditedTo(artistId)" in sources.getValue("ui/screens/artist/viewmodels/ArtistDetailViewModel.kt"))
	}
}
