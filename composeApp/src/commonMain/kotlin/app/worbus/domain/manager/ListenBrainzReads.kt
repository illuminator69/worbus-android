package app.worbus.domain.manager

import kotlinx.serialization.Serializable

/*
 * Discovery stage 2 (PROTOCOL §15.8): three reads lb-bot makes over ListenBrainz and its own review,
 * each marked owned by release-group MBID, never by name. The wire shapes, and the one reading of each
 * that every surface shares (`ListenBrainzReadsTest`). A reader's null is "no such row": an lb-bot older
 * than the route (404), ListenBrainz down (502), a hub without lb-bot — `cachedGet` hands every one of
 * them over as null, and the surface then looks as it did before this feature.
 */

/**
 * `GET /lb/artist/popularity?mbid=`: how much ListenBrainz's users play each of an artist's release
 * groups, in ListenBrainz's order. [known] false is an artist ListenBrainz does not know (its 401),
 * which lb-bot answers as an empty list; a body that is not this answer decodes with [known] false too,
 * so it is never kept.
 */
@Serializable
data class LbArtistPopularity(
	val mbid: String = "",
	val source: String = "",
	val known: Boolean = false,
	val albums: List<LbPopularityRow> = emptyList(),
	/** Unix seconds, lb-bot's fetch from ListenBrainz. */
	val fetchedAt: Double = 0.0
)

/**
 * One release group by listens. [popular] is lb-bot's mark (the three most played of type Album that
 * its index knows have no secondary type): read as given, never recomputed here.
 */
@Serializable
data class LbPopularityRow(
	val rgid: String = "",
	/** `total_listen_count`. A Long: a body that overflowed an Int would lose the whole answer. */
	val plays: Long = 0,
	/** `total_user_count`. */
	val listeners: Long = 0,
	val type: String = "",
	val secondaryTypes: List<String> = emptyList(),
	val popular: Boolean = false
)

/**
 * `GET /lb/charts/listenbrainz?range=&limit=`: ListenBrainz's sitewide top release groups and artists.
 * [ready] false (with empty lists) while ListenBrainz is still computing the range; such an answer is
 * never kept.
 */
@Serializable
data class LbListenBrainzChart(
	val range: String = "",
	val source: String = "",
	val albums: List<LbListenBrainzChartAlbum> = emptyList(),
	val artists: List<LbListenBrainzChartArtist> = emptyList(),
	val ready: Boolean = false,
	val fetchedAt: Double = 0.0
)

@Serializable
data class LbListenBrainzChartAlbum(
	val rgid: String = "",
	val title: String = "",
	val artist: String = "",
	val artistMbids: List<String> = emptyList(),
	val plays: Long = 0,
	val coverUrl: String = "",
	/** By release-group id against lb-bot's index, in any state but missing. */
	val releaseOwned: Boolean = false,
	/** The library album, when the index knows it; may be blank on an owned row. */
	val releaseAlbumId: String = "",
	/** As [LbFreshRelease.hasCover]: ListenBrainz knows art for this release group. Null is not false. */
	val hasCover: Boolean? = null
)

@Serializable
data class LbListenBrainzChartArtist(
	val mbid: String = "",
	val name: String = "",
	val plays: Long = 0,
	val owned: Boolean = false,
	val artistId: String = ""
)

/**
 * `GET /lb/playlists/missing` (the primary user's only): the albums the review's playlist scan named
 * that the library lacks. [scannedAt] null before any scan; [pendingRescan] counts groups scanned before
 * lb-bot recorded their release group, which the next scan lists.
 */
@Serializable
data class LbPlaylistsMissing(
	val albums: List<LbPlaylistMissingAlbum> = emptyList(),
	val looseTracks: Int = 0,
	val scannedAt: Long? = null,
	val pendingRescan: Int = 0
)

@Serializable
data class LbPlaylistMissingAlbum(
	val groupId: String = "",
	val rgid: String = "",
	val artist: String = "",
	val album: String = "",
	val coverUrl: String = "",
	val missingCount: Int = 0,
	val total: Int = 0,
	/** The playlists that named it. */
	val playlists: List<String> = emptyList()
)

/** An artist's ListenBrainz plays by release group (lower-case rgid), and lb-bot's three "Popular". */
data class LbPopularity(
	val plays: Map<String, Long>,
	val popular: Set<String>
)

/**
 * The popularity a page orders and labels by, or null: no answer, an artist ListenBrainz does not
 * know, or no rows. Null changes nothing — the strip keeps today's order, no sort is offered, nothing
 * is labelled.
 */
fun lbPopularityOf(answer: LbArtistPopularity?): LbPopularity? {
	if (answer == null || !answer.known) return null
	val rows = answer.albums.filter { it.rgid.isNotBlank() }
	if (rows.isEmpty()) return null
	val plays = LinkedHashMap<String, Long>()
	rows.forEach { row -> plays.getOrPut(row.rgid.lowercase()) { row.plays } }
	return LbPopularity(
		plays = plays,
		popular = rows.filter { it.popular }.mapTo(LinkedHashSet()) { it.rgid.lowercase() }
	)
}

/**
 * The chart's albums as browse albums, so the Charts page and Discover's stack draw and open them as
 * they do Deezer's (`BrowseResolver`). Empty unless ListenBrainz has computed the range; a row without
 * a release group is dropped (it has nothing to open).
 */
fun lbChartAlbums(chart: LbListenBrainzChart?): List<LbBrowseAlbum> {
	if (chart == null || !chart.ready) return emptyList()
	return chart.albums.filter { it.rgid.isNotBlank() }.map {
		LbBrowseAlbum(
			rgid = it.rgid,
			title = it.title,
			artist = it.artist,
			// A row ListenBrainz has no art for keeps no URL: the group front would only be asked for and 404.
			coverUrl = if (it.hasCover == false) "" else it.coverUrl.ifBlank { LbBotManager.caaCoverUrl(it.rgid) },
			releaseOwned = it.releaseOwned,
			releaseAlbumId = it.releaseAlbumId,
			hasCover = it.hasCover
		)
	}
}

/** What the weekly playlists' row shows: its albums (each with a release group) and the loose tracks. */
data class WeeklyMissing(
	val albums: List<LbPlaylistMissingAlbum>,
	val looseTracks: Int
)

/** The row's content, or null when it has nothing to show: no answer, no scan yet, or no albums. */
fun weeklyMissingOf(answer: LbPlaylistsMissing?): WeeklyMissing? {
	val albums = answer?.albums.orEmpty().filter { it.rgid.isNotBlank() }.distinctBy { it.rgid }
	if (albums.isEmpty()) return null
	return WeeklyMissing(albums, answer?.looseTracks?.coerceAtLeast(0) ?: 0)
}

/**
 * Post-walk fix B-499: the last popularity this process read per artist (lower-case MBID), so a page opened
 * on another page's state, which draws its strip at once, has the answer before its first frame rather than
 * freezing today's order ahead of a read of Room. [Remembered.popularity] null is "read: nothing to order
 * by", apart from never read. At most [max] artists, the oldest read first out. Read and written from the
 * pages' ViewModels, on the main thread only.
 */
class PopularityMemo(private val max: Int = 64) {
	data class Remembered(val popularity: LbPopularity?)

	private val byMbid = LinkedHashMap<String, Remembered>()

	fun peek(mbid: String): Remembered? = byMbid[mbid.lowercase()]

	fun put(mbid: String, popularity: LbPopularity?) {
		val key = mbid.lowercase()
		if (key.isBlank()) return
		byMbid.remove(key)
		byMbid[key] = Remembered(popularity)
		while (byMbid.size > max) byMbid.remove(byMbid.keys.first())
	}
}

/**
 * Post-walk fix B-500: whether a page's popularity is still to come, from its first frame, so a restored
 * "Popular on ListenBrainz" sort holds rather than falling back. Before the artist has [loaded] its MBID
 * is not known yet; loaded without one there will be no answer; with one it is pending until an answer,
 * unless this process has one already ([remembered]). Never without the route.
 */
fun popularityPending(supported: Boolean, mbid: String, loaded: Boolean, remembered: Boolean): Boolean = when {
	!supported -> false
	mbid.isBlank() -> !loaded
	else -> !remembered
}

/**
 * Residual B-516: lb-bot's `/lb/notify` event when the review's playlist origin changed what
 * `/lb/playlists/missing` answers; the hub flushes that read and broadcasts a `library` frame naming no album.
 */
const val EVENT_PLAYLISTS_SCANNED = "playlistsScanned"

/** What a hub `library` frame asks of this device: the library's re-reads, the weekly row's, or both. */
data class LibraryFrameEffect(val library: Boolean, val weeklyRow: Boolean)

/**
 * B-516: a playlist scan re-reads the weekly row and nothing of the library (no ownership watermark, no Room
 * sweep, no artist page's bump: it names no album). A landing is the library's, and re-reads the weekly row too
 * (a filled album leaves it). A discography scan changes neither. An unknown event is the library's, as before.
 */
fun libraryFrameEffect(event: String): LibraryFrameEffect = when (event) {
	EVENT_PLAYLISTS_SCANNED -> LibraryFrameEffect(library = false, weeklyRow = true)
	EVENT_ARTIST_SCANNED -> LibraryFrameEffect(library = true, weeklyRow = false)
	else -> LibraryFrameEffect(library = true, weeklyRow = true)
}

/** The chart's three ranges, in the order the Charts page offers them; the first is lb-bot's default. */
val LB_CHART_RANGES = listOf("week", "month", "year")
