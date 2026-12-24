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

	/** Rows of a lazy list or a bar: they hand the tap to their screen. */
	private val rows = listOf(
		"ui/screens/collection/components/HeadingRow.kt",
		"ui/screens/collection/components/TopBar.kt",
		"ui/screens/collection/components/MoreByArtistRow.kt",
		"ui/screens/collection/components/SimilarAlbumsRow.kt",
		"ui/screens/album/components/GridItem.kt",
		"ui/screens/album/components/ListItem.kt"
	)

	/** The screens and lists that hold an opener and host its chooser. */
	private val hosts = listOf(
		"ui/screens/collection/CollectionDetailScreen.kt",
		"ui/screens/album/AlbumListScreen.kt",
		"ui/screens/genre/components/DetailContent.kt",
		"ui/screens/home/HomeScreen.kt",
		"ui/screens/search/SearchScreen.kt",
		"ui/screens/library/LibraryScreen.kt"
	)

	@Test
	fun rowsHandTheTapToTheirScreen() {
		for (row in rows) {
			val text = sources.getValue(row)
			assertTrue("rememberAlbumArtistOpener" !in text, "$row holds its own opener: a lazy list drops it on rotation")
			assertTrue("onViewArtist(" in text || "let(onViewArtist)" in text, "$row passes no tap up")
		}
		assertEquals(hosts.toSortedSet(), sources.filterValues { "= rememberAlbumArtistOpener()" in it }.keys.toSortedSet())
	}

	@Test
	fun eachHostAsksOutsideAnythingThatCloses() {
		for (host in hosts) {
			val text = sources.getValue(host)
			assertTrue(".open(" in text, "$host opens no album's artist through it")
			val calls = Regex("""albumArtist\.Chooser\(\)""").findAll(text).toList()
			assertEquals(1, calls.size, "$host hosts one chooser")
			val lineStart = text.lastIndexOf('\n', calls[0].range.first) + 1
			assertEquals("", text.substring(lineStart, calls[0].range.first).trim(), "$host: a condition on the chooser's line")
			val closing = enclosingBlocks(text, calls[0].range.first).filter { conditional.containsMatchIn(it) }
			assertEquals(emptyList(), closing, "$host: the chooser sits in a block that can go away")
		}
	}

	private val conditional = Regex("""\b(if|else|when|let|item|items|itemsIndexed|stickyHeader)\b""")

	/** What opens each block around [at]: its line, with the lines above while a bracket is still open. */
	private fun enclosingBlocks(text: String, at: Int): List<String> {
		val code = text.replace(Regex("//[^\n]*"), { " ".repeat(it.value.length) })
		val open = ArrayDeque<Int>()
		for (i in 0 until at) when (code[i]) {
			'{' -> open.addLast(i)
			'}' -> open.removeLast()
		}
		return open.map { brace ->
			var start = code.lastIndexOf('\n', brace) + 1
			while (start > 0 && code.substring(start, brace).let { head -> head.count { it == ')' } > head.count { it == '(' } }) {
				start = code.lastIndexOf('\n', start - 2) + 1
			}
			code.substring(start, brace).trim()
		}
	}

	@Test
	fun anArtistsAlbumsAreReadThroughOneFunction() {
		val android = sourceFile("src/androidMain/kotlin/app/worbus").walkTopDown()
			.filter { it.extension == "kt" }
			.associate { it.path.substringAfter("app/worbus/") to it.readText() }
		val read = Regex("""\bgetAlbumsByArtist\s*\(""")
		val readers = (sources + android).mapValues { read.findAll(it.value).count() }.filterValues { it > 0 }
		assertEquals(
			mapOf(
				"data/database/dao/AlbumDao.kt" to 1,
				"util/AlbumArtists.kt" to 1,
				// By id on purpose: it re-reads what a retag of THIS id can have changed (see there).
				"domain/repositories/DbRepository.kt" to 1
			),
			readers
		)
		for (file in listOf("ui/screens/artist/viewmodels/ArtistListViewModel.kt", "shared/MediaPlayer.android.kt")) {
			assertTrue("artistPageAlbums(" in (sources + android).getValue(file), "$file reads an artist's albums by id only")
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
		assertTrue("appearsOnWithout(latest.appearsOn, albums)" in sources.getValue("ui/screens/artist/viewmodels/ArtistDetailViewModel.kt"))
	}
}
