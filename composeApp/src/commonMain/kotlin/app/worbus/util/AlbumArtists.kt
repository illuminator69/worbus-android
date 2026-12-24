package app.worbus.util

import app.worbus.data.database.dao.AlbumDao
import app.worbus.data.database.entities.SongEntity
import app.worbus.data.database.relations.AlbumWithSongs
import app.worbus.domain.models.DomainAlbum
import app.worbus.domain.models.DomainSong
import app.worbus.domain.models.DomainSongArtist
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

/*
 * B-687: a joint album ("JPEGMAFIA & Danny Brown") keeps its text, its `artistId` is the first artist
 * and its songs' `albumArtists` name all of them. These are the rules that go by the songs.
 */

/** Who the album is credited to: its songs' album artists in order; its own artist when there are none. */
fun DomainAlbum.creditedArtists(songs: List<DomainSong>): List<DomainSongArtist> =
	songs.flatMap { it.albumArtists }.filter { it.id.isNotBlank() }.distinctBy { it.id }.ifEmpty {
		if (artistId.isBlank()) emptyList() else listOf(DomainSongArtist(artistId, artistName.orEmpty()))
	}

/** What a tap on an album's artist does. */
sealed interface ArtistOpen {
	data class Page(val artistId: String) : ArtistOpen
	data class Choose(val artists: List<DomainSongArtist>) : ArtistOpen
}

/**
 * One credited artist: the album's own, as ever. Several: a choice of those Room lists ([held]); an
 * artist it does not list has no page to open. A failed read opens the album's own.
 */
suspend fun artistToOpen(
	album: DomainAlbum,
	songs: suspend () -> List<DomainSong>,
	held: suspend (List<String>) -> Set<String>,
	onError: (Exception) -> Unit = { Logger.w("AlbumArtists", "credited artists of ${album.id} could not be read: ${it.message}") }
): ArtistOpen {
	val own = ArtistOpen.Page(album.artistId)
	return try {
		val credited = album.creditedArtists(songs())
		if (credited.size < 2) return own
		val listed = held(credited.map { it.id })
		val offered = credited.filter { it.id in listed }
		when (offered.size) {
			0 -> own
			1 -> ArtistOpen.Page(offered.single().id)
			else -> ArtistOpen.Choose(offered)
		}
	} catch (e: Exception) {
		if (e is CancellationException) throw e
		onError(e)
		own
	}
}

/** A second tap can land before the first push is on screen: the page on top is not added again. */
internal fun <T> MutableList<T>.addUnlessOnTop(page: T) {
	if (lastOrNull() != page) add(page)
}

/** "More by …" lists the albums of the album's own artist, so on a joint album it names that one. */
fun moreByArtistName(album: DomainAlbum, songs: List<DomainSong>): String? {
	val credited = album.creditedArtists(songs)
	if (credited.size < 2) return album.artistName
	return credited.firstOrNull { it.id == album.artistId }?.name?.ifBlank { null } ?: album.artistName
}

/** Whether [artistId]'s page lists this album: filed under it, or credited by a song. */
internal fun AlbumWithSongs.isCreditedTo(artistId: String): Boolean =
	artistId.isNotBlank() &&
		(album.artistId == artistId || songs.any { song -> song.albumArtists.any { it.id == artistId } })

/** A joint album that just landed leaves "Appears on": it is one of the artist's [own] now. */
internal fun appearsOnWithout(appearsOn: List<DomainAlbum>, own: List<DomainAlbum>): List<DomainAlbum> {
	val ids = own.mapTo(HashSet()) { it.id }
	return appearsOn.filter { it.id !in ids }
}

/** The artists a targeted sync's albums name: a second artist of a joint album is only in its songs. */
internal fun syncedArtistIds(albumArtistIds: List<String>, songs: List<SongEntity>): List<String> =
	(albumArtistIds + songs.flatMap { song -> song.albumArtists.map { it.id } }).distinct()

/**
 * An artist with no album filed under its id may have them under another spelling's, so those are
 * read by name. A joint album credits the artist without being one of its own, so the fallback goes by
 * [hasOwn], not by [credited] being empty: then it is both, each once, in the queries' order.
 */
internal suspend fun albumIdsWithNameFallback(
	credited: List<String>,
	hasOwn: suspend () -> Boolean,
	byName: suspend () -> List<String>,
	newestFirst: suspend (List<String>) -> List<String>
): List<String> {
	if (hasOwn()) return credited
	val named = byName()
	return when {
		credited.isEmpty() -> named
		named.isEmpty() -> credited
		else -> newestFirst(named + credited)
	}
}

/** The album ids an artist's page is made of, newest first. */
suspend fun AlbumDao.artistPageAlbumIds(artistId: String, name: String): List<String> =
	albumIdsWithNameFallback(
		credited = getAlbumIdsByArtist(artistId),
		hasOwn = { hasOwnAlbum(artistId) },
		byName = { if (name.isBlank()) emptyList() else getAlbumIdsByArtistName(name) },
		newestFirst = { getAlbumIdsNewestFirst(it) }
	)

/** [artistPageAlbumIds] with each album's songs. */
suspend fun AlbumDao.artistPageAlbums(artistId: String, name: String): List<AlbumWithSongs> {
	if (hasOwnAlbum(artistId)) return getAlbumsByArtist(artistId).first()
	val ids = artistPageAlbumIds(artistId, name)
	return arrangeByIds(ids, getAlbumsByIds(ids)) { it.album.albumId }
}
