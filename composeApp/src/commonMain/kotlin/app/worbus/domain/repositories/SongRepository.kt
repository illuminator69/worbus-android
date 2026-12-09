package app.worbus.domain.repositories

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import app.worbus.data.database.dao.SongCoverId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import app.worbus.data.database.dao.AlbumDao
import app.worbus.data.database.dao.DownloadDao
import app.worbus.data.database.dao.SongDao
import app.worbus.data.database.entities.DownloadStatus
import app.worbus.data.database.entities.SyncActionType
import app.worbus.data.database.mappers.toDomainModel
import app.worbus.data.database.mappers.toEntity
import app.worbus.domain.manager.SyncManager
import app.worbus.domain.models.DomainFilter
import app.worbus.domain.models.DomainSong
import app.worbus.domain.models.DomainSongListType
import app.worbus.ui.core.UiState
import app.worbus.util.rowsInOrder
import app.worbus.util.idsAsJson
import app.worbus.util.songListSql
import kotlin.time.Clock
import app.worbus.domain.manager.ratingWrite

/** A song was starred ([starred]) or unstarred on this device. */
data class StarChange(val songId: String, val starred: Boolean)

/**
 * The artist a song list is scoped to. Upstream's paging revert (d6671510) dropped the artist from
 * the song list, so an artist's "see all" songs opened the whole library; it is a type of its own
 * so Koin can tell it from the other parameters.
 */
data class SongListArtist(val id: String, val name: String = "")

/** N1: song ids per `IN (:ids)` query, well under SQLite's bound-variable limit (999 before 3.32, 32,766 after). */
internal const val COVER_IDS_CHUNK = 900

/**
 * B-437: [ids]' cover ids as Room holds them, from [query] (one `IN (:ids)` query per list), again on every write.
 * Stage 2 review N1: one query over the whole queue, which has no cap, so a queue past SQLite's variable limit threw.
 */
internal fun chunkedCoverIds(
	ids: List<String>,
	chunk: Int,
	query: (List<String>) -> Flow<List<SongCoverId>>
): Flow<Map<String, String?>> =
	if (ids.isEmpty()) flowOf(emptyMap())
	else combine(ids.chunked(chunk).map(query)) { parts -> parts.flatMap { it.asIterable() }.associate { it.songId to it.coverArtId } }

class SongRepository(
	private val songDao: SongDao,
	private val albumDao: AlbumDao,
	private val downloadDao: DownloadDao,
	private val dbRepository: DbRepository,
	private val syncManager: SyncManager
) {
	private val _starChanges = MutableSharedFlow<StarChange>(extraBufferCapacity = 16)

	/**
	 * Every star given or taken back here, as it is made. A station bound to the queue is steered
	 * by it (`RadioManager`, a `like` / `unlike` signal): the star goes to Navidrome, which the
	 * hub's station engine never hears from (navi-connect PROTOCOL §18.1).
	 */
	val starChanges: SharedFlow<StarChange> = _starChanges.asSharedFlow()
	/**
	 * B-437: each of [ids]' cover id as Room holds it (a song Room does not hold is absent), and again
	 * whenever a sync writes songs.
	 */
	fun observeCoverIds(ids: List<String>): Flow<Map<String, String?>> =
		chunkedCoverIds(ids, COVER_IDS_CHUNK, songDao::observeCoverIds)

	/** B-580: these songs as Room holds them (a song it does not hold is absent); a local read, no network. */
	suspend fun songsByIds(ids: List<String>): List<DomainSong> =
		ids.distinct().chunked(COVER_IDS_CHUNK).flatMap { songDao.getSongsByIds(it) }.map { it.toDomainModel() }

	suspend fun getAllSongs(): List<DomainSong> {
		return songDao.getAllSongs().map { it.toDomainModel() }
	}

	suspend fun getRandomSongs(count: Int): List<DomainSong> {
		return songDao.getRandomSongs(count).map { it.toDomainModel() }
	}

	/**
	 * The Songs list: sorted and filtered in SQL (row 4a), where it used to read every song, map
	 * every one and sort in Kotlin. Same rows, same order (`SongAndAlbumListSqlTest`), an
	 * artist's list ("See more") included: its ties go by album year, disc and track as before.
	 */
	private suspend fun getLocalData(
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet(),
		artist: SongListArtist? = null
	): ImmutableList<DomainSong> {
		val downloadedSongIdsJson = if (filters.contains(DomainFilter.Downloaded)) {
			idsAsJson(downloadDao.getSongIdsByStatus(DownloadStatus.DOWNLOADED))
		} else null
		val query = listType.songListSql(
			reversed = reversed,
			starredOnly = filters.contains(DomainFilter.Starred),
			downloadedSongIdsJson = downloadedSongIdsJson,
			albumIdsJson = artist?.let { idsAsJson(artistAlbumIds(it)) }
		)
		val ids = songDao.getSongIdsByQuery(query.toRoomRawQuery())
		return rowsInOrder(ids, { songDao.getAllSongs() }, { songDao.getSongsByIds(it) }) { it.songId }
			.map { it.toDomainModel() }
			.toImmutableList()
	}

	/**
	 * The albums whose songs make [artist]'s list, as the artist page's Frequently played picks
	 * them (by the album's artist id, else by name for an album filed under another spelling).
	 */
	private suspend fun artistAlbumIds(artist: SongListArtist): List<String> =
		albumDao.getAlbumIdsByArtist(artist.id).ifEmpty {
			artist.name.takeIf { it.isNotBlank() }?.let { albumDao.getAlbumIdsByArtistName(it) }.orEmpty()
		}

	private suspend fun refreshLocalData(
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>,
		artist: SongListArtist?
	): ImmutableList<DomainSong> {
		dbRepository.syncLibrarySongs().getOrThrow()
		return getLocalData(listType, reversed, filters, artist)
	}

	fun getSongsFlow(
		fullRefresh: Boolean,
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>,
		/** One artist's songs (an artist page's "See more"); null for the whole library. */
		artist: SongListArtist? = null
	): Flow<UiState<ImmutableList<DomainSong>>> = flow {
		val localData = getLocalData(listType, reversed, filters, artist)
		if (fullRefresh) {
			emit(UiState.Loading(data = localData))
			try {
				emit(UiState.Success(data = refreshLocalData(listType, reversed, filters, artist)))
			} catch (error: Exception) {
				emit(UiState.Error(error = error, data = localData))
			}
		} else {
			emit(UiState.Success(data = localData))
		}
	}.flowOn(Dispatchers.IO)

	suspend fun isSongStarred(song: DomainSong) = songDao.isSongStarred(song.id)
	suspend fun getSongRating(song: DomainSong) = songDao.getSongRating(song.id) ?: 0
	suspend fun starSong(song: DomainSong) {
		val now = Clock.System.now()
		// Queued before Room is written (review minor 6): a pull's batch in between then sees it.
		syncManager.enqueue(SyncActionType.STAR, song.id, now)
		if (songDao.setSongStarredAt(song.id, now.toEpochMilliseconds()) == 0) {
			songDao.insertSong(song.toEntity().copy(starredAt = now))
		}
		_starChanges.tryEmit(StarChange(song.id, starred = true))
	}

	suspend fun unstarSong(song: DomainSong) {
		syncManager.enqueue(SyncActionType.UNSTAR, song.id)
		if (songDao.setSongStarredAt(song.id, null) == 0) {
			songDao.insertSong(song.toEntity().copy(starredAt = null))
		}
		_starChanges.tryEmit(StarChange(song.id, starred = false))
	}

	suspend fun rateSong(song: DomainSong, rating: Int) {
		ratingWrite(rating)?.let { syncManager.enqueue(it, song.id) }
		if (songDao.setSongRating(song.id, rating) == 0) {
			songDao.insertSong(song.toEntity().copy(userRating = rating))
		}
	}
}
