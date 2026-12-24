package app.worbus.domain.repositories

import androidx.room3.concurrent.AtomicInt
import dev.zt64.subsonic.api.model.Album as ApiAlbum
import dev.zt64.subsonic.api.model.AlbumListType as ApiAlbumListType
import dev.zt64.subsonic.api.model.SubsonicException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.info_syncing
import worbus.composeapp.generated.resources.info_syncing_albums
import worbus.composeapp.generated.resources.info_syncing_artists
import worbus.composeapp.generated.resources.info_syncing_finished
import worbus.composeapp.generated.resources.info_syncing_genres
import worbus.composeapp.generated.resources.info_syncing_playlists
import worbus.composeapp.generated.resources.info_syncing_radios
import worbus.composeapp.generated.resources.info_syncing_saved
import worbus.composeapp.generated.resources.title_sync_control
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import app.worbus.util.syncedArtistIds
import app.worbus.data.database.dao.AlbumDao
import app.worbus.data.database.dao.AlbumFingerprint
import app.worbus.data.database.dao.ArtistDao
import app.worbus.data.database.dao.ArtistMbidRow
import app.worbus.data.database.dao.GenreDao
import app.worbus.data.database.dao.LbIndexDao
import app.worbus.data.database.dao.LyricDao
import app.worbus.data.database.dao.PlaylistDao
import app.worbus.data.database.dao.RadioDao
import app.worbus.data.database.dao.SongDao
import app.worbus.data.database.entities.AlbumEntity
import app.worbus.data.database.entities.ArtistEntity
import app.worbus.data.database.entities.PlaylistEntity
import app.worbus.data.database.entities.PlaylistSongCrossRef
import app.worbus.data.database.entities.SongEntity
import app.worbus.data.database.mappers.toDomainModel
import app.worbus.data.database.mappers.toEntity
import app.worbus.domain.manager.NotificationIds
import app.worbus.domain.manager.NotificationManager
import app.worbus.domain.manager.SessionManager
import app.worbus.domain.manager.artistListStale
import app.worbus.domain.manager.ArtistListDebt
import app.worbus.domain.manager.WriteQueue
import app.worbus.domain.models.DomainArtist
import app.worbus.util.Logger
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

class DbRepository(
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao,
	private val genreDao: GenreDao,
	private val artistDao: ArtistDao,
	private val radioDao: RadioDao,
	private val lyricDao: LyricDao,
	/** B-373: not wiped here; read so a pull never writes over a change the server has not had. */
	private val writeQueue: WriteQueue,
	private val sessionManager: SessionManager,
	private val notificationManager: NotificationManager,
	private val lbIndexDao: LbIndexDao
) {
	private val concurrentRequestLimit = Semaphore(20)

	private val dbChunkSize = 500 // should be enough

	private suspend fun <T> runDbOp(block: suspend () -> T): Result<T> =
		withContext(Dispatchers.IO) {
			try {
				Result.success(block())
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Result.failure(e)
			}
		}

	/**
	 * A sync notification outlives the process that posted it. One left by a process that was
	 * killed mid-sync has nothing behind it, so the next start takes it down.
	 */
	fun clearStaleSyncNotification() {
		notificationManager.cancelNotification(NotificationIds.SYNC_LIBRARY)
	}

	suspend fun removeEverything(): Result<Unit> = runDbOp {
		albumDao.clearAllAlbums()
		playlistDao.clearAllPlaylists()
		songDao.clearAllSongs()
		genreDao.clearAllGenres()
		artistDao.clearAllArtists()
		radioDao.clearAllRadios()
		lyricDao.clearAllLyrics()
		// Not the offline write queue (B-373): it is not cache, the server does not have it yet, and it
		// lives in writes.db. A logout clears it (LoginManager.logout).
		// The lb-bot index mirror and response cache: lb-bot data about THIS user's library, so
		// it goes with it. The next sync starts a fresh mirror from seq 0 under whatever epoch
		// lb-bot answers.
		lbIndexDao.clearAll()
		Logger.i("DbRepository", "Database wiped completely.")
	}

	/** Room's song count (the library as last cached); follow-up 2 of Q-165 reads it before a full pull. */
	suspend fun cachedSongCount(): Int = songDao.count()

	/**
	 * The whole library. The answer (Q-165) is the song ids the pull listed when it was COMPLETE and
	 * stable (the same condition the prune needs, B-037), else null: what `DownloadUpkeep` may judge
	 * a download gone against.
	 */
	suspend fun syncEverything(
		onProgress: (Float, StringResource) -> Unit = { _, _ -> }
	): Result<Set<String>?> = runDbOp {
		// Deliberately not logged. This fires once per album, tens of times a second on a full
		// pull, and each line was a bare float plus a StringResource's toString — no diagnostic
		// value, and enough volume to bury every other tag in logcat. The per-section
		// "- X Synced" lines below carry the actual progress information. Upstream's Logger.i
		// here is deliberately not taken; its progress NOTIFICATION below is.
		coroutineScope {
			// The album phase calls this once per album, tens of times a second. Android drops
			// notification updates past a few per second, so post on a phase change, and
			// otherwise on a new whole percent no more often than twice a second.
			var lastPosted: TimeMark? = null
			var lastPercent = -1
			var lastMessage: StringResource? = null
			val progressCallback = suspend { progress: Float, message: StringResource ->
				onProgress(progress, message)

				val percent = (progress * 100).toInt()
				val due = message != lastMessage ||
					(percent != lastPercent && (lastPosted?.elapsedNow() ?: Duration.INFINITE) >= 500.milliseconds)
				if (due) {
					lastPosted = TimeSource.Monotonic.markNow()
					lastPercent = percent
					lastMessage = message
					notificationManager.showProgressNotification(
						id = NotificationIds.SYNC_LIBRARY,
						title = "${getString(Res.string.title_sync_control)} ($percent%)",
						message = getString(message),
						progress = progress,
						indeterminate = progress <= 0f
					)
				}
			}

			try {
				progressCallback(0.0f, Res.string.info_syncing)

				progressCallback(0.01f, Res.string.info_syncing_genres)
				syncGenres().getOrThrow()

				progressCallback(0.02f, Res.string.info_syncing_radios)
				try {
					syncRadios().getOrThrow()
				} catch (ex: SubsonicException) {
					Logger.e(
						tag = "DbRepository",
						msg = "could not sync radio stations, maybe this server doesn't support it",
						tr = ex
					)
				}

				progressCallback(0.04f, Res.string.info_syncing_artists)
				syncArtists().getOrThrow()

				progressCallback(0.07f, Res.string.info_syncing_playlists)
				val playlists = syncPlaylists().getOrThrow()

				val validAlbumIds = mutableSetOf<String>()
				val validSongIds = mutableSetOf<String>()

				val libraryResult = syncLibrarySongs { localProgress, message ->
					val globalProgress = 0.10f + (localProgress * 0.65f)
					progressCallback(globalProgress, message)
				}.getOrThrow()

				validAlbumIds.addAll(libraryResult.albumIds)
				validSongIds.addAll(libraryResult.songIds)

				val totalPlaylists = playlists.size
				if (totalPlaylists > 0) {
					val completedPlaylists = AtomicInt(0)

					playlists.map { playlist ->
						async {
							concurrentRequestLimit.withPermit {
								val playlistSongIds =
									syncPlaylistSongs(playlist.playlistId).getOrThrow()
								validSongIds.addAll(playlistSongIds)

								val done = completedPlaylists.incrementAndGet()
								val globalProgress = 0.75f + (0.25f * (done.toFloat() / totalPlaylists))
								progressCallback(globalProgress, Res.string.info_syncing_playlists)
							}
						}
					}.awaitAll()
				}

				// B-037: only a COMPLETE pull may prune. An album whose getAlbum failed twice, or one
				// the album list skipped because Navidrome moved it mid-walk (a scan), is in
				// neither id set, so pruning after a partial pull deleted it (and its songs) from
				// Room while the sync still reported success — an owned album then read as
				// missing until a later sync happened to fetch it. syncLibrarySongs already
				// skipped its own prune on a failure; this second one didn't.
				if (libraryResult.complete) {
					albumDao.deleteObsoleteAlbums(validAlbumIds)
					songDao.deleteObsoleteSongs(validSongIds)
				}

				progressCallback(1.0f, Res.string.info_syncing_finished)
				val listed = if (libraryResult.complete) validSongIds.toSet() else null
				listed
			} finally {
				notificationManager.cancelNotification(NotificationIds.SYNC_LIBRARY)
			}
		}
	}

	/**
	 * What [syncLibrarySongs] read. [complete] is false when any album's fetch failed, or when the
	 * album list itself may have moved while it was walked: the id sets can then lack an album the
	 * server still has, so nothing may be pruned against them (B-037).
	 */
	data class LibrarySync(val albumIds: Set<String>, val songIds: Set<String>, val complete: Boolean)

	/**
	 * Navidrome's whole album list, the one walk both the full sync and [syncChangedAlbums] use.
	 * See [listAllAlbums]: overlapping pages, bracketed by two `getScanStatus` reads.
	 */
	private suspend fun listAlbums(): AlbumListing<ApiAlbum> = listAllAlbums(
		page = { size, offset ->
			sessionManager.api.getAlbums(ApiAlbumListType.AlphabeticalByName, size, offset)
		},
		id = { it.id },
		scanMark = { readScanMark() }
	)

	/** Null when the status can't be read, which leaves the listing unstable rather than failing it. */
	private suspend fun readScanMark(): ScanMark? = try {
		sessionManager.api.getScanStatus().let { ScanMark(it.scanning, it.count) }
	} catch (e: Exception) {
		if (e is CancellationException) throw e
		Logger.w("DbRepository", "scan status unreadable: ${e.message}")
		null
	}

	suspend fun syncLibrarySongs(
		onProgress: suspend (Float, StringResource) -> Unit = { _, _ -> }
	): Result<LibrarySync> = runDbOp {
		onProgress(0.0f, Res.string.info_syncing_albums)
		val listing = listAlbums()
		val allAlbumSummaries = listing.albums
		if (!listing.stable) {
			Logger.w("DbRepository", "album list moved while it was read (a scan?): no prune this sync")
		}

		if (allAlbumSummaries.isEmpty()) return@runDbOp LibrarySync(emptySet(), emptySet(), complete = listing.stable)

		val totalAlbums = allAlbumSummaries.size
		val completedAlbums = AtomicInt(0)
		val failedAlbums = AtomicInt(0)
		var finalSongsSynced = 0

		val allValidAlbumIds = mutableSetOf<String>()
		val allValidSongIds = mutableSetOf<String>()

		onProgress(0.1f, Res.string.info_syncing_albums)

		val albumChannel = Channel<ApiAlbum>(capacity = 100)

		coroutineScope {
			launch(Dispatchers.IO) {
				allAlbumSummaries.map { summary ->
					launch {
						concurrentRequestLimit.withPermit {
							try {
								// Retry once on transient failures (timeouts
								// through the tunnel etc.); skip the album on a
								// second failure rather than aborting the whole
								// sync — which previously meant new albums were
								// never inserted at all.
								val album = try {
									sessionManager.api.getAlbum(summary.id)
								} catch (first: Exception) {
									if (first is SerializationException) throw first
									Logger.e("DbRepository", "retrying album ${summary.id} (${summary.name}): ${first.message}")
									sessionManager.api.getAlbum(summary.id)
								}

								val done = completedAlbums.incrementAndGet()
								// Thousands of getAlbum calls used to log nothing, so a stall read the same as a failure.
								if (done % 250 == 0) Logger.i("DbRepository", "- Albums fetched: $done/$totalAlbums")
								val fetchProgress = 0.1f + (0.8f * (done.toFloat() / totalAlbums))
								onProgress(fetchProgress, Res.string.info_syncing_albums)

								albumChannel.send(album)
							} catch (e: Exception) {
								completedAlbums.incrementAndGet()
								failedAlbums.incrementAndGet()
								Logger.e("DbRepository", "skipping album ${summary.id} (${summary.name}) after failure", e)
							}
						}
					}
				}.joinAll()
				albumChannel.close()
			}

			launch(Dispatchers.IO) {
				val albumBatch = mutableListOf<AlbumEntity>()
				val songBatch = mutableListOf<SongEntity>()
				val summariesMap = allAlbumSummaries.associateBy { it.id }

				for (album in albumChannel) {
					val (albumEntity, songEntities) = album.toEntities(summariesMap[album.id])
					albumBatch.add(albumEntity)
					allValidAlbumIds.add(albumEntity.albumId)

					songEntities.forEach { songEntity ->
						songBatch.add(songEntity)
						allValidSongIds.add(songEntity.songId)
					}

					if (albumBatch.size >= dbChunkSize || songBatch.size >= 1500) {
						writeQueue.withOverlay { overlay ->
							albumDao.insertAlbums(albumBatch.map(overlay::album))
							songDao.insertSongs(songBatch.map(overlay::song))
						}

						finalSongsSynced += songBatch.size
						albumBatch.clear()
						songBatch.clear()
					}
				}

				if (albumBatch.isNotEmpty() || songBatch.isNotEmpty()) {
					writeQueue.withOverlay { overlay ->
						if (albumBatch.isNotEmpty()) albumDao.insertAlbums(albumBatch.map(overlay::album))
						if (songBatch.isNotEmpty()) songDao.insertSongs(songBatch.map(overlay::song))
					}
					finalSongsSynced += songBatch.size
				}
			}
		}

		val complete = failedAlbums.get() == 0 && listing.stable
		if (complete) {
			albumDao.deleteObsoleteAlbums(allValidAlbumIds)
			songDao.deleteObsoleteSongs(allValidSongIds)
		} else if (failedAlbums.get() > 0) {
			Logger.w(
				"DbRepository",
				"skipping obsolete cleanup because ${failedAlbums.get()} album fetches failed"
			)
		}

		Logger.i(
			"DbRepository",
			"- Songs Synced: $totalAlbums albums, $finalSongsSynced songs"
		)

		onProgress(1.0f, Res.string.info_syncing_saved)
		LibrarySync(allValidAlbumIds, allValidSongIds, complete = complete)
	}

	/**
	 * One album and its songs as Room rows. Shared by the full pull and the targeted
	 * one below, so an album synced either way comes out identical.
	 *
	 * [summary] is the album-list entry when there is one; its artist wins over the
	 * detail call's, as it always has in the full pull.
	 */
	private fun ApiAlbum.toEntities(summary: ApiAlbum?): Pair<AlbumEntity, List<SongEntity>> {
		val albumEntity = toEntity(
			artistIdOverride = summary?.artistId,
			artistNameOverride = summary?.artistName
		)
		val songEntities = songs.map { song ->
			// The album's artist is a FALLBACK for a track that doesn't name one, not an
			// override. Forcing it onto every track threw away the credit the server
			// actually sent — on Navidrome the full "A feat. B" string — which is why a
			// featured artist was invisible everywhere in the app, and why the same song
			// could show a different artist depending on whether this sync or the
			// playlist/search path (neither of which overrides) wrote the row last.
			// Still preferred over the mapper's "unknown artist" default, which would
			// otherwise leave such a track with no artist page to open.
			song.toEntity(
				artistIdOverride = song.artistId?.takeIf { it.isNotBlank() }
					?: albumEntity.artistId,
				artistNameOverride = song.artistName?.takeIf { it.isNotBlank() }
					?: albumEntity.artistName
			)
		}
		return albumEntity to songEntities
	}

	/**
	 * Pull exactly these albums into Room — the landing path for an lb-bot fill.
	 *
	 * A fill used to buy a full library pull (one `getAlbum` per album in the library)
	 * after a 90 s debounce, which is minutes between Navidrome having an album and this
	 * app showing it. lb-bot now names the album ids once Navidrome has indexed them, so
	 * the same result costs one request per album.
	 *
	 * Upsert only. An album that gained tracks (a gap fill) is re-read whole, and
	 * nothing here deletes: removals stay the full sync's job.
	 */
	suspend fun syncAlbumsById(ids: Collection<String>): Result<Int> = runDbOp {
		val wanted = ids.filter { it.isNotBlank() }.distinct()
		if (wanted.isEmpty()) return@runDbOp 0
		val albums = coroutineScope {
			wanted.map { id ->
				async {
					concurrentRequestLimit.withPermit {
						try {
							sessionManager.api.getAlbum(id)
						} catch (e: Exception) {
							if (e is CancellationException) throw e
							Logger.w("DbRepository", "targeted sync: album $id failed: ${e.message}")
							null
						}
					}
				}
			}.awaitAll().filterNotNull()
		}
		if (albums.isEmpty()) error("none of ${wanted.size} album(s) could be fetched")
		val entities = albums.map { it.toEntities(it) }
		val newAlbums = albums.size - albumDao.getAlbumRowsByIds(albums.map { it.id }).size
		writeQueue.withOverlay { overlay ->
			albumDao.insertAlbums(entities.map { overlay.album(it.first) })
			entities.flatMap { it.second }.map(overlay::song).chunked(1500).forEach { songDao.insertSongs(it) }
		}
		Logger.i("DbRepository", "- Targeted sync: ${albums.size} album(s)")
		// B-429: the artist list was read by the full pull only, so a new artist (its first album landed) stayed
		// out of Library > Artists until a manual full sync. One `getArtists` brings it, and album counts, in.
		// Stage 2 review M7: a read that fails is owed, and paid by the next pass (or scan tick, [settleArtistList]).
		val artistIds = syncedArtistIds(entities.map { it.first.artistId }, entities.flatMap { it.second })
		readArtistsIf(artistListStale(newAlbums, artistIds, heldArtistIds(artistIds)), "targeted sync")
		albums.size
	}

	/** Stage 2 review M7: Room's artist list re-read when it is stale or a re-read is still owed. */
	private val artistDebt = ArtistListDebt()

	private suspend fun readArtistsIf(stale: Boolean, why: String): Boolean = artistDebt.settle(
		stale,
		read = { replaceArtists(sessionManager.fetchAlbumArtists().map { it.toEntity() }) },
		onFailure = { e -> Logger.w("DbRepository", "$why: the artist list could not be read: ${e.message}") }
	)

	/**
	 * Stage 2 review M7: pay an artist re-read a failed one left owed; nothing when none is. The scan watch calls it at
	 * every reading, so a transient `getArtists` failure is tried again 30 s on, not at the next full pull.
	 */
	suspend fun settleArtistList(): Boolean =
		artistDebt.owed && runDbOp { readArtistsIf(stale = false, why = "artist re-read") }.getOrDefault(false)

	/** What [forgetAlbumIfEmpty] did. */
	enum class AlbumForgotten {
		/** Room held no such album. */
		NOT_THERE,

		/** The row was an empty shell and is gone. */
		REMOVED,

		/** Songs still hang off it: it was left alone. */
		KEPT
	}

	/**
	 * Stop listing an album id that a retag left behind (I-022) — **only once nothing hangs off
	 * it**. lb-bot retags an album to another release, Navidrome gives it a new id, and the
	 * syncs that follow only upsert: without this the album is listed twice until the next
	 * complete full pull prunes the old row.
	 *
	 * The album row has no children of its own: songs point at it through `belongsToAlbumId`,
	 * and a song's playlist entries and its download hang off the SONG id. So when the retag
	 * kept the songs' ids, pulling the album under its new id has already moved every song over,
	 * the old row is an empty shell, and removing it loses nothing. When songs are still filed
	 * under the old id it is not removed, because those are exactly the cases where it is not
	 * dead or not safe to drop:
	 * - files lb-bot left untouched (no slot on the release, or a write that failed) keep their
	 *   old tags, so the old id is still an album on the server, holding them;
	 * - Navidrome gave the songs new ids, and the rows left behind are what a completed
	 *   download of the album is keyed by;
	 * - the album under its new id has not been pulled yet.
	 * Those stay the full pull's to settle, exactly as before.
	 */
	suspend fun forgetAlbumIfEmpty(albumId: String): Result<AlbumForgotten> = runDbOp {
		// One statement decides and deletes: a sync that files a song under the id between a
		// check and a delete cannot lose the album it has just made real again.
		if (albumDao.deleteAlbumIfEmpty(albumId) > 0) {
			Logger.i("DbRepository", "- Forgot album $albumId: a retag left it empty")
			return@runDbOp AlbumForgotten.REMOVED
		}
		// Nothing was deleted: there was no such row, or songs hang off it. Read only to say which.
		if (albumDao.getAlbumById(albumId) == null) AlbumForgotten.NOT_THERE else AlbumForgotten.KEPT
	}

	/** Library artists tagged with one of [mbids] (P3: which MusicBrainz hit the library already holds). */
	suspend fun artistsTaggedWith(mbids: List<String>): List<ArtistMbidRow> =
		if (mbids.isEmpty()) emptyList() else artistDao.idsByMusicBrainzId(mbids)

	/** Which of [ids] Room lists: an id is a page only while it does. */
	suspend fun heldArtistIds(ids: Collection<String>): Set<String> =
		if (ids.isEmpty()) emptySet()
		else artistDao.getArtistsByIds(ids.distinct()).mapTo(HashSet()) { it.artistId }

	/** Whether Room lists [artistId]: an id is only worth re-reading while it does. */
	suspend fun holdsArtist(artistId: String): Result<Boolean> = runDbOp {
		artistId.isNotBlank() && artistDao.getArtistById(artistId) != null
	}

	/**
	 * Bring Room to agree with Navidrome about one artist after lb-bot rewrote an artist name on
	 * some files (I-023, "Merge into one name") — and answer whether Room still lists [artistId].
	 *
	 * Navidrome keys artists by name, so a merge moves the rewritten spelling's albums to the
	 * kept artist and an undo moves some of the kept artist's back. Two things in Room do not
	 * follow on their own until the next full pull:
	 * - **the albums.** Room files an album under the artist it had when it was last read, and
	 *   the syncs that follow a retag only re-read an album whose id is new or whose track count
	 *   or cover changed — which a renamed artist changes none of. So every album Room files
	 *   under [artistId] is read again; the ones that moved are re-filed by the upsert.
	 * - **the artist list.** It is read by the full pull and the artist list's own refresh
	 *   only, so the rewritten spelling would stay listed, with a page that opens on nothing.
	 *   It is read here the way [syncArtists] reads it: one `getArtists`, and an artist is
	 *   dropped only when the SERVER no longer lists it. That is why this is not a "forget when
	 *   empty" guess like [forgetAlbumIfEmpty] — a merge that could not write every file leaves
	 *   the old spelling a real artist, and the server is the one that knows.
	 *   **An answer that lists nobody drops nobody** ([artistListMayReplace]): `fetchAlbumArtists`
	 *   reads a Subsonic error envelope as an empty list, and this runs while Navidrome is still
	 *   indexing a retag.
	 *
	 * An album Navidrome re-keyed in the process is not found under its old id and is left as
	 * it is, for the changed-albums sweep and the full pull.
	 */
	suspend fun resyncArtist(artistId: String): Result<Boolean> = runDbOp {
		// Blank: the caller cannot name the artist by id. The artist list is read all the same.
		// By id on purpose, unlike an artist's page (B-687): a retag of this artist changes the albums
		// filed under or crediting this id, which this query is; another spelling's are its own.
		val ids = if (artistId.isBlank()) emptyList()
		else albumDao.getAlbumsByArtist(artistId).first().map { it.album.albumId }
		// A failure here is albums that could not be read; they stay as they are.
		if (ids.isNotEmpty()) syncAlbumsById(ids)
		replaceArtists(sessionManager.fetchAlbumArtists().map { it.toEntity() })
		artistDao.getArtistById(artistId) != null
	}

	/**
	 * Pull albums Navidrome added since the last sync, for a landing that didn't name
	 * its album ids (an older lb-bot, or files placed some other way).
	 *
	 * Walks the `newest` list until a page is entirely known to Room, bounded by
	 * [maxPages] — a first run on a stale cache is the full sync's job, not this one's.
	 */
	suspend fun syncNewestAlbums(pageSize: Int = 50, maxPages: Int = 4): Result<Int> = runDbOp {
		val known = albumDao.getAllAlbumIds().toHashSet()
		val unknown = mutableListOf<String>()
		var offset = 0
		for (page in 0 until maxPages) {
			val batch = sessionManager.api.getAlbums(ApiAlbumListType.Newest, pageSize, offset)
			val fresh = batch.map { it.id }.filterNot { it in known }
			unknown += fresh
			if (fresh.isEmpty() || batch.size < pageSize) break
			offset += pageSize
		}
		if (unknown.isEmpty()) 0 else syncAlbumsById(unknown).getOrThrow()
	}

	/**
	 * Bring Room up to date with whatever changed in Navidrome, from anywhere.
	 *
	 * The lb-bot events only cover fills lb-bot announces, and only while the hub is
	 * reachable: an album downloaded from lb-bot's own page, a gap filled from Worbus for desktop, or
	 * files matched by hand arrived in Navidrome and stayed invisible here until the hourly
	 * full sync. Worse for a gap fill: the lb-bot row said the album was whole again while
	 * Room still held the old tracklist, and [syncNewestAlbums] can't see it because the
	 * album isn't new.
	 *
	 * Cheap by construction: the album *list* is a handful of paged requests even for a
	 * large library (the full sync's cost is one `getAlbum` per album), and only albums that
	 * are new, or whose track count or cover changed, are re-read. Above [maxChanged] it
	 * gives up and leaves the job to the full sync. Upsert only; removals stay its job too.
	 */
	suspend fun syncChangedAlbums(maxChanged: Int = 300): Result<Int> = runDbOp {
		// Upsert only, so an unstable listing is still worth acting on: it can only under-report.
		val listing = listAlbums()
		val remote = listing.albums
		if (!listing.stable) Logger.i("DbRepository", "- album list moved while it was read; the next sweep catches the rest")
		val local = albumDao.getAlbumFingerprints().associateBy { it.albumId }
		val changed = remote.filter { album -> albumChanged(local[album.id], album.toListingEntry()) }.map { it.id }
		when {
			changed.isEmpty() -> 0
			changed.size > maxChanged -> {
				Logger.i("DbRepository", "- ${changed.size} changed albums: leaving it to the full sync")
				0
			}
			else -> {
				Logger.i("DbRepository", "- Changed albums: ${changed.size}")
				syncAlbumsById(changed).getOrThrow()
			}
		}
	}

	suspend fun syncPlaylists(): Result<List<PlaylistEntity>> = runDbOp {
		val remotePlaylists = sessionManager.api.getPlaylists()
		val playlistEntities = remotePlaylists.map { it.toEntity() }
		val validPlaylistIds = playlistEntities.map { it.playlistId }.toSet()

		playlistEntities.chunked(dbChunkSize).forEach { chunk ->
			playlistDao.insertPlaylists(chunk)
		}

		playlistDao.deleteObsoletePlaylists(validPlaylistIds)

		Logger.i("DbRepository", "- Playlists Synced: ${playlistEntities.size} playlists found")

		playlistEntities
	}

	/**
	 * The playlist's song ids in playlist order. [strict] fails on a playlist that cannot be
	 * deserialized instead of answering an empty set, for a caller that would otherwise read
	 * "skipped" as "this playlist is empty" (the download policies).
	 */
	suspend fun syncPlaylistSongs(
		playlistId: String,
		strict: Boolean = false
	): Result<Set<String>> = runDbOp {
		val playlist = try {
			sessionManager.api.getPlaylist(playlistId)
		} catch (e: Exception) {
			if (e is SerializationException && !strict) {
				Logger.e(
					"DbRepository",
					"could not deserialize playlist $playlistId; skipping it",
					e
				)
				return@runDbOp emptySet<String>()
			} else {
				throw e
			}
		}
		val songEntities = playlist.songs.map { it.toEntity() }
		val songIds = songEntities.map { it.songId }.toSet()

		if (songEntities.isNotEmpty()) {
			writeQueue.withOverlay { overlay ->
				songEntities.chunked(dbChunkSize).forEach { chunk ->
					songDao.insertSongs(chunk.map(overlay::song))
				}
			}

			val crossRefs = songEntities.mapIndexed { index, it ->
				PlaylistSongCrossRef(playlistId = playlistId, songId = it.songId, position = index)
			}

			playlistDao.replacePlaylistSongs(playlistId, crossRefs)
		} else {
			playlistDao.deletePlaylistSongCrossRefs(playlistId)
		}

		Logger.i("DbRepository", "- Playlist [$playlistId] synced: ${songEntities.size} songs")
		songIds
	}

	suspend fun syncGenres(): Result<Unit> = runDbOp {
		val remoteGenres = sessionManager.api.getGenres()
		val entities = remoteGenres.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			genreDao.insertGenres(chunk)
		}
		genreDao.deleteObsoleteGenres(entities.map { it.genreName }.toSet())

		Logger.i("DbRepository", "- Genres Synced: ${entities.size} genres found")
	}

	suspend fun syncArtists(): Result<Unit> = runDbOp {
		// ALBUM artists via getArtists (canonical list, like Worbus for desktop). search3
		// returns every track/featured artist too — a 7k mess — and its
		// albumCount is populated for those, so an albumCount filter doesn't
		// distinguish them. fetchAlbumArtists hits getArtists with a lenient
		// raw parse (the library's getArtists deserializer was broken).
		val flatArtists = sessionManager.fetchAlbumArtists()
		val entities = flatArtists.map { it.toEntity() }
		replaceArtists(entities)

		Logger.i("DbRepository", "- Artists Synced: ${entities.size} artists found")
	}

	/**
	 * Make Room's artist list the one the server [listed]: upsert those, drop the rest.
	 *
	 * Throws instead when the answer lists nobody and Room holds artists
	 * ([artistListMayReplace], B-069), so nothing is pruned on the strength of it and the
	 * caller's `Result` is a failure: the full pull stops there and is reported as failed, to
	 * be tried again on the next cycle; the artist tab's refresh shows its error over the list
	 * it had.
	 */
	private suspend fun replaceArtists(listed: List<ArtistEntity>) {
		val held = artistDao.getAllArtistIds().size
		if (!artistListMayReplace(listed.size, held)) {
			error("the server listed no artists; keeping the $held in the library")
		}
		writeQueue.withOverlay { overlay ->
			listed.map(overlay::artist).chunked(dbChunkSize).forEach { chunk -> artistDao.insertArtists(chunk) }
		}
		artistDao.deleteObsoleteArtists(listed.map { it.artistId }.toSet())
		artistDebt.paid()
	}

	suspend fun syncRadios(): Result<Unit> = runDbOp {
		val remoteRadios = sessionManager.api.getInternetRadioStations()
		val entities = remoteRadios.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			radioDao.insertRadios(chunk)
		}
		radioDao.deleteObsoleteRadios(entities.map { it.radioId }.toSet())

		Logger.i("DbRepository", "- Radios Synced: ${entities.size} stations found")
	}

	/**
	 * Biography, Last.fm link and similar artists for one artist.
	 *
	 * Goes through [SessionManager.fetchArtistInfo2], not the bundled client. The
	 * client's `getArtistInfo` is the **non-ID3** endpoint and was being handed
	 * ID3 ids — Navidrome answers, so nothing ever errored; it simply answered
	 * about the wrong thing. Its `getArtistInfoID3` is not a fix either: it
	 * issues `getArtistInfo` too.
	 *
	 * The ID3 endpoint also returns full `similarArtist[]` entries rather than
	 * bare ids. Only the ones carrying an `id` are in the library and can be
	 * stored here; an entry with no id is an artist the library does not have,
	 * which is a discovery lead rather than noise — but this table holds local
	 * ids, so it is filtered out at the boundary rather than stored as "".
	 */
	suspend fun fetchArtistMetadata(artistId: String): Result<DomainArtist> = runDbOp {
		val artistInfo = sessionManager.fetchArtistInfo2(artistId)
			?: throw Exception("Artist info unavailable")
		val simIds = artistInfo.similarArtist.map { it.id }.filter { it.isNotBlank() }

		val currentEntity = artistDao.getArtistById(artistId)
			?: throw Exception("Artist not found in local DB")

		val updatedEntity = currentEntity.copy(
			biography = artistInfo.biography,
			similarArtistIds = simIds,
			lastFmUrl = artistInfo.lastFmUrl
		)

		artistDao.insertArtist(updatedEntity)

		updatedEntity.toDomainModel()
	}
}

/** One album-list entry as the changed-albums sweep compares it with Room's row (Q-165). */
data class AlbumListingEntry(
	val id: String,
	val songCount: Int,
	val coverArtId: String?,
	val name: String? = null,
	val artistName: String? = null,
	val artistId: String? = null,
	val year: Int? = null,
	val genre: String? = null,
	val duration: Duration? = null
)

/**
 * Through the same mapper the pulls write with, so a field the mapper fills in (an album with no
 * artist id is filed under "unknown artist") compares equal to what Room holds instead of reading as
 * a change on every sweep.
 */
internal fun ApiAlbum.toListingEntry(): AlbumListingEntry = toEntity().let {
	AlbumListingEntry(
		id = it.albumId, songCount = it.songCount, coverArtId = it.coverArtId, name = it.name,
		artistName = it.artistName, artistId = it.artistId, year = it.year, genre = it.genre, duration = it.duration
	)
}

/**
 * Whether the sweep re-reads an album (Q-165): it is new, or any field the album list carries and
 * Room holds differs. Navidrome's cover id suffix hashes the picture, not the album, so the count
 * and cover alone missed every tag edit that kept both (a title, year, genre or credit) and a file
 * replaced by one of the same count (the duration moves). Compared in whole seconds: the list and
 * the album detail round the duration alike, and Room stores what the detail said.
 *
 * Still invisible here, by what the list carries: an edit inside one track that changes no album
 * field (a track title). The hourly full pull catches that.
 */
internal fun albumChanged(known: AlbumFingerprint?, remote: AlbumListingEntry): Boolean =
	known == null ||
		known.songCount != remote.songCount ||
		known.coverArtId != remote.coverArtId ||
		known.name != remote.name ||
		known.artistName != remote.artistName ||
		known.artistId != remote.artistId ||
		known.year != remote.year ||
		known.genre != remote.genre ||
		known.duration?.inWholeSeconds != remote.duration?.inWholeSeconds

