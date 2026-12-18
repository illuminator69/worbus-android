package app.worbus.ui.screens.external.viewmodels

import androidx.lifecycle.ViewModel
import app.worbus.domain.manager.HubManager
import app.worbus.domain.manager.clipOffered
import app.worbus.ui.screens.clips.AlbumClips
import app.worbus.shared.ClipPlayer
import app.worbus.ui.screens.external.ClipState
import app.worbus.ui.screens.external.externalClipTracks
import app.worbus.ui.screens.external.clipRowsKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import app.worbus.data.database.dao.AlbumDao
import app.worbus.data.database.dao.ArtistDao
import app.worbus.domain.repositories.DbRepository
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withTimeoutOrNull
import app.worbus.domain.manager.AllFilesNote
import app.worbus.domain.manager.ConnectivityManager
import app.worbus.domain.manager.FillActions
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbCachePolicy
import app.worbus.domain.manager.LbFillStatus
import app.worbus.domain.manager.LbGapSource
import app.worbus.domain.manager.LbMeta
import app.worbus.domain.manager.LbOk
import app.worbus.domain.manager.LbResolvedEdition
import app.worbus.ui.screens.external.AlbumWishlist
import app.worbus.ui.screens.external.WishlistAction
import app.worbus.domain.manager.RemoveAsk
import app.worbus.domain.manager.liveRemoveAsk
import app.worbus.domain.manager.removeAskFor
import app.worbus.ui.screens.external.albumWishlistAfter
import app.worbus.domain.manager.allFilesNote
import app.worbus.domain.manager.AnywayNote
import app.worbus.domain.manager.anywayNote
import app.worbus.ui.screens.external.AnywayAsk
import app.worbus.ui.screens.external.AnywaySend
import app.worbus.ui.screens.external.anywayAskFor
import app.worbus.ui.screens.external.anywaySendOnConfirm
import app.worbus.domain.manager.LbIndexSync
import app.worbus.domain.manager.LbMirroredRelease
import app.worbus.domain.manager.LbRelease
import app.worbus.domain.manager.LbReleaseDetail
import app.worbus.domain.manager.LbTracklist
import app.worbus.domain.manager.PreviewManager
import app.worbus.domain.manager.toDomainSong
import app.worbus.domain.models.SavedQueueSource
import app.worbus.shared.MediaPlayerViewModel
import app.worbus.ui.components.common.FillButton
import app.worbus.ui.screens.external.SourceSearch
import app.worbus.ui.screens.external.fillElsewhere
import app.worbus.ui.screens.external.preselectedSource
import app.worbus.util.Logger
import app.worbus.domain.manager.isDownloadsOffRefusal
import app.worbus.domain.manager.wishlistRefusalRereadsGap

/**
 * Whether opening an album page starts its source search by itself (P4, call 1: it does not). A
 * search is a live slskd fan-out of 30 to 90 s holding one of the hub's four proxy slots, and
 * browsing five albums would hold five; so it is one tap in the request box. True reverses it.
 */
const val SOURCES_AUTO_START = false

/**
 * P6: whether the search Statistics' "Find sources" asked for starts now: asked, not yet done, the
 * edition known, nothing searching or filling for it already, and a hub that carries the route.
 * Worbus P1: and lb-bot can download ([downloadsOn]; a page opened before the mode flipped).
 */
internal fun arrivalSearchShouldStart(
	wanted: Boolean,
	done: Boolean,
	editionKnown: Boolean,
	searching: Boolean,
	fillRunning: Boolean,
	supported: Boolean,
	downloadsOn: Boolean = true
): Boolean = wanted && !done && editionKnown && !searching && !fillRunning && supported && downloadsOn

/**
 * The request box's own state (P4): what used to live in `MissingAlbumSheet`'s `remember`s, moved
 * here so the box on the album page carries it and the page's tracklist and the box agree on the
 * edition. Which stage the box shows is `requestStage`'s, from this and the fill ledger.
 */
data class RequestUi(
	val search: SourceSearch = SourceSearch.Idle,
	/** The source card the user (or the preselection) chose. */
	val selected: Int? = null,
	/** A request tap whose answer has not come back. Taken in the tap itself. */
	val starting: Boolean = false,
	/** lb-bot answered `existing`: this album was already being fetched (another device, maybe). */
	val alreadyRunning: Boolean = false,
	/** What lb-bot's answer said of a "Download all" (B-084); nothing until one is asked for. */
	val allFilesNote: AllFilesNote = AllFilesNote.None,
	/** B-650: what lb-bot's answer said of a "Download it anyway" (its echo); nothing until one is asked for. */
	val anywayNote: AnywayNote = AnywayNote.None,
	/**
	 * B-650: the one confirmation of "Download it anyway…" is open. [AnywayAsk.source] is the picker's
	 * flagged row; null is the failure card's (lb-bot takes the folder from its own record).
	 */
	val anywayAsk: AnywayAsk? = null,
	/** Why the last request or fill action failed. */
	val error: LbBotManager.LbError? = null,
	/** lb-bot took the action's request but did not act on it, and said nothing. */
	val refused: Boolean = false,
	/** A fill action (retry, cancel, allow MP3, wishlist) in flight. */
	val acting: Boolean = false,
	/** The sticky quality preference ("" = lb-bot's default). */
	val quality: String = "",
	/** The version (a different tracklist) and the edition (the same tracklist on other media). */
	val variantIndex: Int = 0,
	val editionMbid: String = "",
	/**
	 * lb-bot's wishlist as this page last read or wrote it (non-admin asks: the row's state, the switch, the
	 * last refusal), null when not read yet or unsupported. The control is `wishlistControl` of its entry.
	 */
	val wishlist: AlbumWishlist? = null,
	/** Statistics' Find sources asked for a search on arrival that has not started yet. */
	val arrivalWanted: Boolean = false,
	/** B-396: a fill of this release-group another device started, as lb-bot reports it ([fillElsewhere]). */
	val elsewhere: LbFillStatus? = null
)

/** A tracklist and the release (an edition's MBID) it was read from. */
data class ShownTracklist(val release: String, val tracklist: LbTracklist)

data class ExternalAlbumUi(
	val loading: Boolean = true,
	val detail: LbReleaseDetail? = null,
	/**
	 * The tracklist on screen and the release it was read from (the picked edition's), as ONE value, so the two
	 * cannot be written apart: a clip find names the release it is from. It moves with the tracklist, not with
	 * the pick, so while another edition's tracklist is on its way the rows still name the release they are from.
	 */
	val shown: ShownTracklist? = null,
	/** The index row for this release-group, once lb-bot has one. Null while the
	 *  artist has never been scanned, or while the single-release add is in flight. */
	val indexed: LbRelease? = null,
	/** A Navidrome album id, if the library turns out to hold this release-group —
	 *  only lb-bot's index knows which album that is. */
	val ownedAlbumId: String? = null,
	/** The single-release index add could not be done: no MusicBrainz artist, an
	 *  older hub that does not proxy the route, or MusicBrainz not answering. */
	val indexAddFailed: Boolean = false,
	/** Where this album's artist opens, once it is known. Null = nowhere to go. */
	val artistTarget: ArtistTarget? = null,
	/**
	 * The title and artist as lb-bot's index mirror has them — read from Room before any
	 * request leaves, so the header is right in the first frame even when the route carried
	 * only an id. [detail] supersedes both once `/lb/album/releases` answers.
	 */
	val mirrorTitle: String = "",
	val mirrorArtist: String = "",
	val request: RequestUi = RequestUi(),
	/** lb-bot's About for the release-group (`/lb/meta/album`); null when it has none. */
	val meta: LbMeta? = null,
	val aboutOpen: Boolean = false
) {
	/** The tracklist on screen, if any (the release it is from is [shown]'s). */
	val tracklist: LbTracklist? get() = shown?.tracklist
}

/**
 * Where the artist credit on this page should lead.
 *
 * Three outcomes rather than an id, for the same reason `BrowseTarget` has three:
 * the artist may be one the library holds, one only MusicBrainz knows, or one
 * nothing here can identify — and a bare string could express only the middle
 * case. This page reached that middle case *or nothing*, which is why an album
 * arrived at from a Deezer row showed its artist's name and refused to open it.
 */
sealed interface ArtistTarget {
	/** The library's own artist page. */
	data class Library(val artistId: String) : ArtistTarget

	/** The `mb:` page — and the only route to "scan this artist's discography". */
	data class External(val artistMbid: String, val name: String) : ArtistTarget
}

/**
 * A release the library does not have, keyed on its MusicBrainz release-group id.
 *
 * The interesting part is the index refresh. lb-bot serves a stored discography
 * immediately even when stale *by design*, so a release published since the last
 * scan is simply absent from it — which is every row arrived at from the Fresh
 * tab. A full rescan for one album is a MusicBrainz request per second per
 * release-group, so instead this asks lb-bot to classify and store that one row.
 *
 * Two things follow from having the row, not just tidiness: an `incomplete` result
 * carries the real `group_id` the gap-fill workspace is reached by, and a release
 * the library actually holds carries its Navidrome album ids — which is the only
 * way this page can know to send the user to the real album instead.
 */
class ExternalAlbumViewModel(
	private val rgid: String,
	private val artistMbid: String,
	private val artistName: String,
	private val artistId: String,
	/** The title the route carried: the last fallback for the release's name. */
	private val title: String,
	private val artistDao: ArtistDao,
	private val albumDao: AlbumDao,
	private val dbRepository: DbRepository,
	private val lbBotManager: LbBotManager,
	private val lbIndexSync: LbIndexSync,
	private val previewManager: PreviewManager,
	private val mediaPlayer: MediaPlayerViewModel,
	private val fillActions: FillActions,
	private val connectivityManager: ConnectivityManager,
	private val hubManager: HubManager,
	/** Clips (stage B): this page's own clip player, released with the page ([onCleared]). */
	clipPlayer: ClipPlayer
) : ViewModel() {
	private val _state = MutableStateFlow(ExternalAlbumUi(request = RequestUi(quality = lbBotManager.preferredQuality)))
	val state = _state.asStateFlow()

	private fun updateRequest(change: (RequestUi) -> RequestUi) {
		_state.value = _state.value.copy(request = change(_state.value.request))
	}

	/** Fired at most once per instance, success or failure: this runs on a page the
	 *  user is looking at, and an older hub 404ing would otherwise retry forever. Spent only
	 *  by a step that asks or answers ([spendsTheVisit]), never by a look the admin check skipped. */
	private var indexAddTried = false

	// Above `init`, which calls load(): a property initialiser placed after it would run
	// afterwards and null out the job load() had just stored.
	private var loadJob: Job? = null
	/** B-396's follower, and whether the page is started (its reads wait for it). Above `init` too. */
	private var elsewhereJob: Job? = null
	private val started = MutableStateFlow(false)
	private var tracklistJob: Job? = null
	private var metaJob: Job? = null
	/** The edition the shown tracklist belongs to: its size is that edition's track count only. */
	private var tracklistFor: String = ""

	init { load() }

	// ---- previews ------------------------------------------------------------ //

	private val _previewsAvailable = MutableStateFlow(false)

	/** Whether to offer a listen at all. False hides the control entirely. */
	val previewsAvailable: StateFlow<Boolean> = _previewsAvailable.asStateFlow()

	private val _previewBusy = MutableStateFlow<Int?>(null)

	/** The track position currently being resolved, so one row can spin. */
	val previewBusy: StateFlow<Int?> = _previewBusy.asStateFlow()

	private val _previewMissing = MutableStateFlow<Int?>(null)

	/**
	 * A position whose resolve came back empty.
	 *
	 * "No preview found" is a legitimate answer, not an error, so it is remembered
	 * per row and shown there rather than raised as a failure — the same rule lb-bot's
	 * `strict=False` metadata chain follows.
	 */
	val previewMissing: StateFlow<Int?> = _previewMissing.asStateFlow()

	/**
	 * Hear one track of a release the library does not have.
	 *
	 * The point is deciding whether to spend an acquisition on it. So this plays
	 * ONE track, not the record: a full preview queue would be a way of listening to
	 * an album without owning it, which is a different product and not this one.
	 *
	 * Resolution is by artist and title because that is all a MusicBrainz tracklist
	 * gives; `durationMs` is deliberately not sent, since lb-bot's tracklist does not
	 * carry it and inventing a length would make the sidecar reject good matches.
	 */
	fun preview(position: Int, title: String) {
		if (_previewBusy.value != null) return
		val artist = _state.value.detail?.artist.orEmpty().ifBlank { artistName }
		val album = _state.value.detail?.title.orEmpty()
		_previewBusy.value = position
		_previewMissing.value = null
		viewModelScope.launch {
			try {
				val track = previewManager.resolve(artist = artist, title = title, album = album)
				if (track == null) {
					_previewMissing.value = position
					return@launch
				}
				// Replaces the queue rather than appending: this is a listen, not a
				// session, and quietly parking an external track at the end of
				// somebody's real queue is how it ends up playing an hour later with
				// no explanation.
				mediaPlayer.loadRemoteQueue(
					listOf(track.toDomainSong()),
					index = 0,
					positionMs = 0L,
					play = true,
					savedQueueKind = SavedQueueSource.MANUAL,
					savedQueueName = title
				)
			} finally {
				_previewBusy.value = null
			}
		}
	}

	/** The full-length preview's probe has answered: until then a row is neither a preview nor a clip. */
	private val _previewsChecked = MutableStateFlow(false)

	// After the preview properties, not beside `init { load() }` above: an init block
	// placed higher runs before they are constructed and would read them as null.
	// RadioManager carries the same note for the same reason.
	init {
		viewModelScope.launch {
			_previewsAvailable.value = previewManager.ensureAvailability()
			_previewsChecked.value = true
		}
	}

	// ---- clips (stage B) --------------------------------------------------------- //

	/**
	 * The page's clips (gaps and clips, 2026-11-17: the block both album pages own, `AlbumClips`). A row is
	 * a clip only once the full-length preview's probe has answered that it is not there: waiting for it keeps
	 * a row from turning from a clip into a preview under the finger.
	 */
	private val clips = AlbumClips(
		scope = viewModelScope,
		lbBotManager = lbBotManager,
		mediaPlayer = mediaPlayer,
		hubManager = hubManager,
		player = clipPlayer,
		fullPreview = combine(_previewsAvailable, _previewsChecked) { full, checked -> full.takeIf { checked } }
	)

	/** Whether the rows offer a 30-second clip ([clipOffered]). */
	val clipsOffered: StateFlow<Boolean> = clips.offered

	val clipState: StateFlow<ClipState> = clips.state
	val clipProgress: StateFlow<Float> get() = clips.progress

	/** A row's clip control: play that row's clip, or stop it when it is the one loading or playing. */
	fun clip(row: Int) = clips.tap(row)

	/** The header's Play clips: every row's clip in order; while it runs, Stop clips. */
	fun playClips() = clips.playAll()

	/** Leaving the page (it stops being started: Back, a page on top, the app in the background). */
	fun stopClips() = clips.stop()

	init {
		// What each row's find asks: the track, with the release's artist and the edition's title.
		viewModelScope.launch {
			_state.collect { ui ->
				val artist = ui.detail?.artist.orEmpty().ifBlank { artistName }
				val album = ui.detail?.releases?.getOrNull(ui.request.variantIndex)?.title?.ifBlank { null }
					?: ui.detail?.title.orEmpty()
				clips.tracks = externalClipTracks(artist, album, rgid, ui.shown?.release.orEmpty(), ui.tracklist?.tracks.orEmpty())
			}
		}
		// Another edition's track list: row n is another track now (the desktop's Q2). Keyed on position
		// and title only, so a revalidated copy of the same rows keeps a playing clip (review finding 7).
		clips.resetOn(_state.map { clipRowsKey(it.tracklist?.tracks.orEmpty()) })
	}

	override fun onCleared() {
		// The page is gone for good (popped): stop, give the music back, drop the bytes.
		clips.release()
		super.onCleared()
	}

	/*
	 * P4 round 3, the owner's note: a request that finished while this page was open ended on
	 * "In your library" with nowhere to go. The page read the index mirror once, at open, so the
	 * Navidrome album lb-bot names after the landing never reached it, and Room (which the album
	 * page reads) may not have had the album yet either. Once this release-group's fill has
	 * landed, the page looks again on every library bump and every [LANDING_POLL_MS], for
	 * [LANDING_FOLLOW_MS]; when the mirror names the album it is pulled into Room if the landing
	 * sync has not done so, and `ownedAlbumId` moves the page to it, as an owned release-group
	 * always did.
	 */
	private var landingJob: Job? = null

	init {
		viewModelScope.launch {
			lbBotManager.ledger
				.map { rows ->
					rows.firstOrNull { it.key == rgid }
						?.let { it.settled && it.outcome == LbBotManager.OUTCOME_DONE } == true
				}
				.distinctUntilChanged()
				.collect { landed -> if (landed) followLanding() }
		}
	}

	/** Set once the page's first answer has run [refreshIndexRow]: a later look needs that answer. */
	private var indexRowAsked = false

	/**
	 * Re-review N-b: an admin who opened this page before the welcome had no admin word yet, so the
	 * index add was skipped. When the hub says admin, the page looks once more.
	 */
	init {
		viewModelScope.launch {
			lbBotManager.roles
				.map { it.admin }
				.distinctUntilChanged()
				.collect { admin -> if (admin && indexRowAsked && !indexAddTried) refreshIndexRow() }
		}
	}

	private fun followLanding() {
		if (landingJob?.isActive == true || _state.value.ownedAlbumId != null) return
		landingJob = viewModelScope.launch {
			withTimeoutOrNull(LANDING_FOLLOW_MS) {
				while (_state.value.ownedAlbumId == null) {
					resolveLandedAlbum()
					if (_state.value.ownedAlbumId != null) break
					withTimeoutOrNull(LANDING_POLL_MS) { lbBotManager.libraryBumps.first() }
				}
			}
		}
	}

	private suspend fun resolveLandedAlbum() {
		val found = runCatching { lbIndexSync.releasesByRgid(rgid, preferArtistKey = artistMbid) }
			.getOrNull()?.firstOrNull() ?: return
		val albumId = found.release.navidromeAlbumIds.firstOrNull { it.isNotBlank() } ?: return
		if (albumDao.getAlbumById(albumId) == null) {
			dbRepository.syncAlbumsById(listOf(albumId))
				.onSuccess { lbBotManager.onLocalLibrarySynced(listOf(albumId)) }
				.onFailure { Logger.w("ExternalAlbumViewModel", "landed album $albumId not pulled yet", it) }
			if (albumDao.getAlbumById(albumId) == null) return
		}
		mirrored = found
		Logger.i("ExternalAlbumViewModel", "request landed: $rgid is album $albumId")
		_state.value = _state.value.copy(indexed = found.release, ownedAlbumId = albumId)
	}

	/**
	 * The mirror's answer for this release-group, if it has one: resolved once, before the
	 * network, and reused by [resolveArtistTarget] and [refreshIndexRow].
	 */
	private var mirrored: LbMirroredRelease? = null

	fun load() {
		if (rgid.isBlank()) return
		loadJob?.cancel()
		loadJob = viewModelScope.launch {
			_state.value = _state.value.copy(loading = true)
			applyMirror()
			// Both reads are stale-while-revalidate over `lb_response_cache` (a month: they are
			// MusicBrainz data), so a release-group opened before paints from Room with no
			// network at all. The first emission is the cached body when there is one; a second
			// arrives only if the revalidation changed something.
			var resolved = false
			lbBotManager.albumReleases(rgid).collect { detail ->
				followEdition(detail)
				// The tracklist follows the edition the request box is on. `presenceKnown` comes
				// back false with no Navidrome album ids supplied, which is the normal case here:
				// every track is missing, and that is not an error and must not render as "0/12".
				val edition = _state.value.request.editionMbid
				val shown = when {
					edition.isBlank() -> null
					edition != tracklistFor -> followTracklist(edition)?.let { ShownTracklist(edition, it) }
					else -> _state.value.shown
				}
				_state.value = _state.value.copy(loading = false, detail = detail, shown = shown)
				// Once: both only need the artist and the rgid, which a revalidated detail
				// does not change — and the index-row add must not be pressed twice.
				if (!resolved) {
					resolved = true
					loadMeta(detail?.releases?.firstOrNull()?.releaseMbid)
					loadWishlisted()
					resolveArtistTarget(detail?.artistMbid.orEmpty(), detail?.artist.orEmpty())
					refreshIndexRow()
					indexRowAsked = true
					if (SOURCES_AUTO_START && lbBotManager.supportsSourcePicker) findSources()
					startArrivalSearchIfDue()
					followElsewhere(detail?.releases.orEmpty().flatMap { variant ->
						listOf(variant.releaseMbid) + variant.editions.map { it.releaseMbid }
					})
				}
			}
		}
	}

	/**
	 * B-396 (the owner's ruling, 2026-11-12): a fill of this release-group that another device (or
	 * lb-bot's own page) started shows here as its progress, from lb-bot's status for the album.
	 *
	 * Two sources, the newest deciding ([fillElsewhere]): `/lb/fills` read over the group's pressings
	 * (the other device may have asked for any of them; one read, 32 at most), and the hub's `fill`
	 * frames, which lb-bot pushes for every step keyed by the rgid and `LbBotManager` keeps in `fills`
	 * whether or not anything here watches it. The read runs when the page opens, every
	 * [ELSEWHERE_POLL_MS] while a fill runs, and again when a frame says one is running; nothing is
	 * read while this device's own fill for it runs (its ledger row is the box's).
	 *
	 * **No watch is started for it**, so it has no Downloads row and settles into no notification:
	 * only `LbBotManager`'s watches do either (`FillElsewhereReadGuardTest`).
	 */

	fun setStarted(started: Boolean) {
		this.started.value = started
	}

	private fun followElsewhere(releaseMbids: List<String>) {
		val asked = releaseMbids.filter { it.isNotBlank() }.distinct().take(32)
		if (asked.isEmpty() || elsewhereJob?.isActive == true) return
		elsewhereJob = viewModelScope.launch {
			var read: LbFillStatus? = null
			fun publish() {
				val views = listOfNotNull(read, lbBotManager.fills.value[rgid])
				val running = fillElsewhere(rgid, views)
				if (running != _state.value.request.elsewhere) updateRequest { it.copy(elsewhere = running) }
				// It landed: the page follows the album into the library as for its own request.
				if (running == null && views.any { it.normalized().state == "verified" }) followLanding()
			}
			launch {
				lbBotManager.fills.map { it[rgid] }.distinctUntilChanged().collect { publish() }
			}
			while (true) {
				// Not from the back stack (review nit): a page under another one reads nothing.
				started.first { it }
				// This device's own fill of it is the box's (its ledger row): nothing is read meanwhile.
				lbBotManager.ledger.first { rows -> rows.none { it.key == rgid && !it.settled } }
				when (val result = lbBotManager.fills(asked, emptyList())) {
					// Kept whatever its state: the newest view decides, and a verified one ends a frame's run.
					is LbBotManager.LbResult.Ok -> read = result.value.albums.values
						.map { it.normalized() }
						.filter { it.state != "unknown" && (it.rgid.isBlank() || it.rgid == rgid) }
						.maxByOrNull { it.updatedAt }
					// A failed read is not an answer: what was shown stays.
					is LbBotManager.LbResult.Failed -> Unit
				}
				publish()
				if (_state.value.request.elsewhere != null) {
					delay(ELSEWHERE_POLL_MS)
				} else {
					// Idle until a NEW frame says a fill of this release-group runs (lb-bot pushes its
					// first step); the frame already held was weighed by the read above.
					lbBotManager.fills.map { it[rgid] }.distinctUntilChanged().drop(1).first { frame ->
						frame != null && fillElsewhere(rgid, listOf(frame)) != null
					}
				}
			}
		}
	}

	/**
	 * The edition the box and the tracklist are on, kept across a revalidated answer.
	 *
	 * Moved verbatim from the missing-album sheet, with the reasons it paid for: only the first
	 * answer picks the edition, and after that the variant follows the edition by MBID, never by
	 * position.
	 */
	private fun followEdition(detail: LbReleaseDetail?) {
		val variants = detail?.releases.orEmpty()
		val editionMbid = _state.value.request.editionMbid
		// Only the first answer picks the edition: a revalidation must not move a pick
		// the user has already made (or that the tracklist below is already following).
		if (editionMbid.isBlank()) {
			updateRequest { it.copy(variantIndex = 0, editionMbid = variants.firstOrNull()?.releaseMbid.orEmpty()) }
			return
		}
		// But the variant is held by *position*, and a revalidated list need not be in the
		// same order, or the same length. Left alone, `chosenEdition()` paired the kept
		// edition with whatever variant now sat at the old index — the wrong title and track
		// count sent to `albumSources` and `download`, silently. So the index follows the
		// edition. An edition the new answer no longer lists at all is a pick that no longer
		// exists: fall back to the first variant, as the first answer did, rather than send
		// an edition next to a variant it does not belong to.
		val found = variants.indexOfFirst { variant ->
			variant.releaseMbid == editionMbid ||
				variant.editions.any { it.releaseMbid == editionMbid }
		}
		if (found >= 0) {
			updateRequest { it.copy(variantIndex = found) }
		} else {
			updateRequest { it.copy(variantIndex = 0, editionMbid = variants.firstOrNull()?.releaseMbid.orEmpty()) }
		}
	}

	/**
	 * The tracklist's first answer (the cached one, when there is one), returned so the page
	 * paints detail and tracks together as it always has; any revalidated answer after it is
	 * applied on its own. One follower at a time — a new edition replaces the last. The tracklist
	 * is per *edition*: two pressings of one release-group can differ, which is the whole reason
	 * the picker exists.
	 */
	private suspend fun followTracklist(releaseMbid: String): LbTracklist? {
		tracklistJob?.cancel()
		val first = CompletableDeferred<LbTracklist?>()
		tracklistJob = viewModelScope.launch {
			lbBotManager.tracklist(releaseMbid).collect { tracks ->
				if (!first.complete(tracks)) {
					_state.value = _state.value.copy(shown = tracks?.let { ShownTracklist(releaseMbid, it) })
				}
			}
			first.complete(null)
		}
		val tracks = first.await()
		tracklistFor = releaseMbid
		return tracks
	}

	// ---- the request box ------------------------------------------------------ //

	/** The release's name as lb-bot's index, then its detail, then the mirror, then the route have it. */
	private fun releaseTitle(): String {
		val ui = _state.value
		return ui.indexed?.title?.ifBlank { null }
			?: ui.detail?.title?.ifBlank { null }
			?: ui.mirrorTitle.ifBlank { null }
			?: title
	}

	// The pressing the pickers have already settled on. Sending it stops lb-bot re-resolving
	// the release-group to "official, earliest" — which both ignored the user's choice silently and
	// dragged the five-minute MusicBrainz failure cooldown into a button press.
	private fun chosenEdition(): LbResolvedEdition? {
		val request = _state.value.request
		val mbid = request.editionMbid.ifBlank { return null }
		val detail = _state.value.detail
		val variant = detail?.releases?.getOrNull(request.variantIndex)
		val tracklist = _state.value.tracklist.takeIf { tracklistFor == mbid }
		return LbResolvedEdition(
			releaseMbid = mbid,
			artist = detail?.artist.orEmpty(),
			title = variant?.title?.ifBlank { null } ?: releaseTitle(),
			// The loaded tracklist is for this exact edition; the variant's count is for the
			// variant, so it is the fallback rather than the source of truth.
			totalTracks = tracklist?.tracks?.size?.takeIf { it > 0 } ?: variant?.trackCount ?: 0
		)
	}

	/**
	 * Pick a version or an edition. The page's tracklist follows it, and sources found for the
	 * previous edition stop being selectable (`requestStage` reads a search for another edition as
	 * idle); what is shown stays until the new tracklist lands.
	 */
	fun selectEdition(variantIndex: Int, editionMbid: String) {
		if (editionMbid.isBlank() || editionMbid == _state.value.request.editionMbid) return
		updateRequest {
			val kept = it.search as? SourceSearch.Found
			it.copy(
				variantIndex = variantIndex,
				editionMbid = editionMbid,
				// Back on the edition the kept answer is for: its preselection with it.
				selected = kept?.takeIf { found -> found.editionMbid == editionMbid }?.let { found -> preselectedSource(found.sources) },
				error = null,
				refused = false
			)
		}
		viewModelScope.launch {
			val tracks = followTracklist(editionMbid)
			if (_state.value.request.editionMbid == editionMbid) {
				_state.value = _state.value.copy(shown = tracks?.let { ShownTracklist(editionMbid, it) })
			}
		}
	}

	/**
	 * Search Soulseek for this edition, once per tap. A live slskd fan-out, tens of seconds; the
	 * hub caches it briefly, so asking again soon is cheap. An answer that comes back for an
	 * edition no longer on screen is dropped: its sources are for the other pressing.
	 */
	/** P6: Statistics' "Find sources" asked for the search on arrival; [startArrivalSearchIfDue] runs it once. */
	private var arrivalSearchWanted = false
	private var arrivalSearchDone = false

	/**
	 * P6: Statistics' "Find sources" on a played album the library lacks. The tap is the consent the
	 * search's cost asks for (P4), so the page starts the one search itself, once, when the edition
	 * is known; never over a fill or a search already running for it.
	 */
	fun findSourcesOnArrival() {
		arrivalSearchWanted = true
		updateRequest { it.copy(arrivalWanted = true) }
		startArrivalSearchIfDue()
	}

	private fun startArrivalSearchIfDue() {
		val request = _state.value.request
		if (!arrivalSearchShouldStart(
				wanted = arrivalSearchWanted,
				done = arrivalSearchDone,
				editionKnown = _state.value.detail != null && request.editionMbid.isNotBlank(),
				searching = request.search is SourceSearch.Searching,
				fillRunning = lbBotManager.isFilling(rgid) || request.elsewhere != null,
				supported = lbBotManager.supportsSourcePicker,
				downloadsOn = lbBotManager.downloadsOn
			)
		) return
		arrivalSearchDone = true
		updateRequest { it.copy(arrivalWanted = false) }
		findSources()
	}

	fun findSources() {
		val request = _state.value.request
		val edition = request.editionMbid
		val search = request.search
		if (search is SourceSearch.Searching && search.editionMbid == edition) return
		// Worbus P1: nothing to search with while lb-bot cannot download (the box says so).
		if (!lbBotManager.downloadsOn) return
		val asked = chosenEdition()
		updateRequest { it.copy(search = SourceSearch.Searching(edition), selected = null, error = null, refused = false) }
		viewModelScope.launch {
			val result = lbBotManager.albumSources(rgid, asked)
			if (_state.value.request.editionMbid != edition) {
				updateRequest { if (it.search == SourceSearch.Searching(edition)) it.copy(search = SourceSearch.Idle) else it }
				return@launch
			}
			when (result) {
				is LbBotManager.LbResult.Ok -> {
					val sources = result.value.sources
					updateRequest { it.copy(search = SourceSearch.Found(edition, sources), selected = preselectedSource(sources)) }
				}
				// lb-bot's 409 `downloads_off` has already turned the mode off and the box reads it
				// first; the search goes back to idle rather than keeping a failure to show later.
				is LbBotManager.LbResult.Failed -> updateRequest {
					it.copy(search = if (isDownloadsOffRefusal(result.error)) SourceSearch.Idle else SourceSearch.Failed(result.error))
				}
			}
		}
	}

	fun selectSource(index: Int) {
		updateRequest { it.copy(selected = index) }
	}

	/** The quality preference. Sticky: someone who wants CD-quality FLAC wants it every time,
	 *  and re-picking per album is a chore nobody does twice. */
	fun setQuality(quality: String) {
		lbBotManager.preferredQuality = quality
		updateRequest { it.copy(quality = quality) }
	}

	/**
	 * Ask lb-bot for this album from [source]. [allFiles] is the selected card's second action
	 * (B-084): the same request, plus "every audio file in this folder". What comes of it is read
	 * off lb-bot's echo, never off the tap.
	 */
	fun request(source: LbGapSource?, allFiles: Boolean = false) {
		// Taken in the tap itself, not inside the coroutine: a card's two actions both stay
		// live until the next frame, and a second tap in that time must start nothing.
		if (_state.value.request.starting) return
		// A request that is already running (from here, another device, before a restart) is
		// the box's Active stage; a POST now would be a second request for it.
		if (lbBotManager.ledger.value.any { it.key == rgid && !it.settled }) return
		// B-396: nor one another device started, which the box shows running.
		if (_state.value.request.elsewhere != null) return
		updateRequest { it.copy(starting = true, error = null, refused = false, allFilesNote = AllFilesNote.None, anywayNote = AnywayNote.None) }
		val quality = _state.value.request.quality
		val edition = chosenEdition()
		val artist = _state.value.detail?.artist.orEmpty()
		val album = releaseTitle()
		viewModelScope.launch {
			// Not fast even with a source chosen: lb-bot resolves the release-group
			// against MusicBrainz before answering.
			when (val result = lbBotManager.download(rgid, quality, source, edition, allFiles = allFiles)) {
				is LbBotManager.LbResult.Failed -> updateRequest {
					// As in [findSources]: a `downloads_off` refusal is the mode, not an error to show.
					it.copy(error = result.error.takeUnless(::isDownloadsOffRefusal))
				}
				is LbBotManager.LbResult.Ok -> {
					updateRequest {
						it.copy(
							alreadyRunning = result.value.existing,
							allFilesNote = allFilesNote(
								asked = allFiles,
								ok = result.value.ok,
								existing = result.value.existing,
								echo = result.value.allFiles,
								peer = source?.peer.orEmpty(),
								fileCount = source?.fileCount ?: 0
							)
						)
					}
					if (result.value.ok && result.value.releaseMbid.isNotBlank()) {
						// Artist and title are carried into the watch, not looked up
						// later: the downloads view may be opened days afterwards, on a
						// screen with no artist page behind it, and by then lb-bot's own
						// (in-memory, capped) ledger may have forgotten the fill entirely.
						lbBotManager.startAlbumFill(
							rgid = rgid,
							releaseMbid = result.value.releaseMbid,
							quality = quality,
							artist = artist,
							album = album,
							// Completes the edition snapshot the watch keeps, so Retry can
							// re-request THIS pressing instead of letting lb-bot re-resolve.
							totalTracks = edition?.totalTracks ?: 0,
							source = source
						)
					}
				}
			}
			updateRequest { it.copy(starting = false) }
		}
	}

	/**
	 * B-650: open the one confirmation of "Download it anyway…" — for the picker's flagged row
	 * ([source], its peer and folder) or, with null, for the failed fill's card.
	 */
	fun askAnyway(source: LbGapSource?) {
		if (_state.value.request.starting || _state.value.request.acting) return
		updateRequest { it.copy(anywayAsk = AnywayAsk(source)) }
	}

	fun dismissAnyway() {
		updateRequest { it.copy(anywayAsk = null) }
	}

	/**
	 * The confirmation's "Download anyway": the request of contract C-1 in the shape the ask was opened
	 * for, then the answer said as C-8 says it — the echo, never the tap ([anywayNote]); a 409
	 * `force_stale` is lb-bot's own sentence, shown as the error.
	 */
	fun confirmAnyway() {
		val send = anywaySendOnConfirm(_state.value.request.anywayAsk) ?: return
		updateRequest { it.copy(anywayAsk = null) }
		when (send) {
			is AnywaySend.Picked -> requestAnyway(send.source)
			AnywaySend.Card -> fillAnyway()
		}
	}

	/** The picker's row, forced (C-1's first shape). Taken as [request] takes a tap. */
	private fun requestAnyway(source: LbGapSource) {
		if (_state.value.request.starting) return
		if (lbBotManager.ledger.value.any { it.key == rgid && !it.settled }) return
		if (_state.value.request.elsewhere != null) return
		updateRequest {
			it.copy(starting = true, error = null, refused = false, allFilesNote = AllFilesNote.None, anywayNote = AnywayNote.None)
		}
		val quality = _state.value.request.quality
		val edition = chosenEdition()
		val artist = _state.value.detail?.artist.orEmpty()
		val album = releaseTitle()
		viewModelScope.launch {
			when (val result = lbBotManager.downloadAnyway(rgid, quality, source, edition)) {
				is LbBotManager.LbResult.Failed -> updateRequest { it.copy(error = result.error.takeUnless(::isDownloadsOffRefusal)) }
				is LbBotManager.LbResult.Ok -> {
					updateRequest {
						it.copy(
							alreadyRunning = result.value.existing,
							anywayNote = anywayNote(result.value.ok, result.value.existing, result.value.overruleNames)
						)
					}
					if (result.value.ok && result.value.releaseMbid.isNotBlank()) {
						lbBotManager.startAlbumFill(
							rgid = rgid,
							releaseMbid = result.value.releaseMbid,
							quality = quality,
							artist = artist,
							album = album,
							totalTracks = edition?.totalTracks ?: 0,
							source = source
						)
					}
				}
			}
			updateRequest { it.copy(starting = false) }
		}
	}

	/** The failed fill's card, forced (C-1's second shape: no source). Run to completion, as [fillAction]. */
	private fun fillAnyway() {
		if (lbBotManager.ledger.value.none { it.key == rgid }) return
		if (_state.value.request.acting) return
		updateRequest { it.copy(acting = true, error = null, refused = false, anywayNote = AnywayNote.None) }
		viewModelScope.launch {
			withContext(NonCancellable) {
				val result = lbBotManager.downloadAnywayAgain(rgid)
				updateRequest {
					when (result) {
						is LbBotManager.LbResult.Failed ->
							it.copy(acting = false, error = result.error.takeUnless(::isDownloadsOffRefusal))
						is LbBotManager.LbResult.Ok -> it.copy(
							acting = false,
							alreadyRunning = result.value.existing,
							anywayNote = anywayNote(result.value.ok, result.value.existing, result.value.overruleNames),
							refused = !result.value.ok
						)
					}
				}
			}
		}
	}

	/**
	 * One of the box's recovery rows, through the same [FillActions] the Downloads page uses. Run
	 * to completion whether or not the page is still there: the request is the user's decision,
	 * not the page's (the Downloads page learned it with a Cancel tapped just before backing out).
	 */
	fun fillAction(button: FillButton) {
		// B-650: the failure card's "Download it anyway…" asks first; nothing is sent from here.
		anywayAskFor(button)?.let { ask ->
			askAnyway(ask.source)
			return
		}
		val entry = lbBotManager.ledger.value.firstOrNull { it.key == rgid } ?: return
		if (_state.value.request.acting) return
		updateRequest { it.copy(acting = true, error = null, refused = false, anywayNote = AnywayNote.None) }
		viewModelScope.launch {
			withContext(NonCancellable) {
				var error: LbBotManager.LbError? = null
				var refused = false
				fun read(result: LbBotManager.LbResult<LbOk>?) {
					when (result) {
						null -> refused = true
						is LbBotManager.LbResult.Failed -> error = result.error
						is LbBotManager.LbResult.Ok -> when {
							result.value.error.isNotBlank() -> error = LbBotManager.LbError.Rejected(200, result.value.error)
							!result.value.ok -> refused = true
						}
					}
				}
				when (button) {
					FillButton.RETRY -> read(fillActions.retry(entry.key))
					FillButton.TRY_ANOTHER -> read(fillActions.retryAnotherSource(entry.key))
					FillButton.CANCEL -> read(fillActions.cancel(entry.key))
					FillButton.ALLOW_MP3 -> read(fillActions.allowMp3AndRetry(entry))
					FillButton.WISHLIST -> {
						// The fill row's Add to wishlist (an admin's no-source failure): the page's control follows the read.
						if (fillActions.addToWishlist(entry)) loadWishlisted()
						else refused = true
					}
					FillButton.DISMISS -> fillActions.dismiss(entry.key)
					FillButton.OPEN_ALBUM -> Unit
					// B-650: never from here; the box asks first and calls [downloadAnyway].
					FillButton.DOWNLOAD_ANYWAY -> Unit
				}
				updateRequest { it.copy(acting = false, error = error, refused = refused) }
			}
		}
	}

	/**
	 * Where this release-group stands on the wishlist (non-admin asks: its state, whose it is, the switch), read
	 * when the page opens, if the hub carries it. A read that fails keeps what the page holds.
	 */
	private fun loadWishlisted() {
		if (!lbBotManager.isConfigured || !lbBotManager.supportsWishlist) return
		wishlistAsked = true
		val asked = ++wishlistReadSeq
		viewModelScope.launch {
			val key = lbBotManager.wishlistReadKey()
			val read = lbBotManager.wishlistRead() ?: return@launch
			// Review finding 12: of two reads, the one asked last wins, whichever lands last.
			if (asked != wishlistReadSeq) return@launch
			// Read for someone else (the account or the role moved while it was out): the reader change re-reads.
			if (lbBotManager.wishlistReadKey() != key) return@launch
			// Review finding 4: an answered read clears the last refusal (it was about the list before it).
			updateRequest { it.copy(wishlist = AlbumWishlist(read)) }
		}
	}

	/** The newest wishlist read asked (review finding 12). Main thread only, like [loadWishlisted]. */
	private var wishlistReadSeq = 0

	/** The page has asked for the wishlist once (it does when the album resolves); from then on it follows it. */
	@Volatile
	private var wishlistAsked = false

	/** B-507: the Remove waiting for a yes (the row's identity and title; the count is read live, see [removeAsk]). */
	private val _removeAsk = MutableStateFlow<RemoveAsk?>(null)

	/** Who was reading when the question was asked. */
	private var pendingReader = lbBotManager.wishlistReader.value

	/**
	 * B-507 (review I-1): the question as the list holds it now: the live count, and null (closed) once the row is
	 * gone, nobody else asks, or the account or role changed.
	 */
	val removeAsk: StateFlow<RemoveAsk?> = combine(_removeAsk, _state, lbBotManager.wishlistReader) { pending, ui, reader ->
		pending?.let { liveRemoveAsk(it, ui.request.wishlist?.entry(rgid), reader, pendingReader) }
	}.onEach { if (it == null && _removeAsk.value != null) _removeAsk.value = null }
		.stateIn(viewModelScope, SharingStarted.Eagerly, null)

	init {
		// Non-admin asks (plan correction 7): the page used to read the wishlist once, so an ask decided or
		// withdrawn on another device never reached it. It follows lb-bot's `wishlistChanged` notice (and a
		// landing), and drops what it holds when the account or the role changes (the answer is who-shaped).
		viewModelScope.launch {
			lbBotManager.wishlistRevision.drop(1).collect { if (wishlistAsked) loadWishlisted() }
		}
		viewModelScope.launch {
			lbBotManager.wishlistReader.drop(1).distinctUntilChanged().collect {
				updateRequest { it.copy(wishlist = null) }
				_removeAsk.value = null
				if (wishlistAsked) loadWishlisted()
			}
		}
	}

	private var wishlistBusy = false

	/**
	 * The wishlist control's action (non-admin asks, `wishlistControl`): add, ask, remove (an admin, or an
	 * older lb-bot) or withdraw (a non-admin's own row). The page keeps what lb-bot answered
	 * ([albumWishlistAfter]): a refusal (`asks_limit`) changes nothing but the sentence it brings, so the
	 * control never shows "asked" for an ask that was refused.
	 */
	fun wishlistAct(action: WishlistAction) {
		// B-507: an admin's Remove of an album other people asked for waits for a yes ([removeAsk]).
		if (action == WishlistAction.REMOVE) {
			val held = _state.value.request.wishlist ?: return
			val ask = removeAskFor(held.entry(rgid), lbBotManager.wishlistReader.value, withdraw = false, title = releaseTitle())
			if (ask != null) {
				pendingReader = lbBotManager.wishlistReader.value
				_removeAsk.value = ask
				return
			}
		}
		runWishlistAct(action)
	}

	/** The yes: the Remove the question interrupted, unless the list moved under it (then it only closes). */
	fun confirmWishlistRemove() {
		val pending = _removeAsk.value ?: return
		val live = liveRemoveAsk(pending, _state.value.request.wishlist?.entry(rgid), lbBotManager.wishlistReader.value, pendingReader)
		_removeAsk.value = null
		if (live != null) runWishlistAct(WishlistAction.REMOVE)
	}

	/** Cancel, Back or a tap outside: nothing changes. */
	fun dismissWishlistRemove() {
		_removeAsk.value = null
	}

	private fun runWishlistAct(action: WishlistAction) {
		val held = _state.value.request.wishlist ?: return
		if (wishlistBusy) return
		wishlistBusy = true
		val artist = _state.value.detail?.artist.orEmpty().ifBlank { _state.value.mirrorArtist.ifBlank { artistName } }
		val album = releaseTitle()
		viewModelScope.launch {
			withContext(NonCancellable) {
				val key = lbBotManager.wishlistReadKey()
				val write = when (action) {
					WishlistAction.ADD, WishlistAction.ASK -> lbBotManager.wishlistAdd(rgid, artist, album)
					WishlistAction.REMOVE, WishlistAction.WITHDRAW -> lbBotManager.wishlistRemove(rgid)
				}
				// Review finding 3: an answer for another account or role is not this page's (the reader change re-reads).
				if (lbBotManager.wishlistReadKey() == key) updateRequest { it.copy(wishlist = albumWishlistAfter(it.wishlist ?: held, write)) }
				// Gaps and clips (Ruling 3): lb-bot refuses an album add for an album the library holds in part
				// (409 `owned_in_part`; `no_gaps` alike). Its sentence stays under the control, and the page reads its
				// gap again: the mirror's row names the library album the page then moves to, and its gaps box.
				if (wishlistRefusalRereadsGap(write)) rereadGap()
				wishlistBusy = false
			}
		}
	}

	/**
	 * The page's gap again: a mirror pull, then the page follows the mirror as after a landing ([followLanding]),
	 * which moves it to the library album once the row names it; lb-bot's gap record is read too.
	 */
	private suspend fun rereadGap() {
		lbIndexSync.requestSync("owned_in_part")
		_state.value.indexed?.groupId?.ifBlank { null }?.let { lbBotManager.refreshGap(it) }
		followLanding()
	}

	// ---- the About ------------------------------------------------------------- //

	/**
	 * lb-bot's About for the release-group, the one an unowned album can have (the owner asked for
	 * it, 2026-10-20). The cached article first, then, once online, `albumMeta`; [releaseMbid] (the
	 * first answer's first release) saves lb-bot two MusicBrainz seconds on a cold call. An answer
	 * replaces what is shown only if it has something, or nothing is shown: a failure never
	 * blanks a good article.
	 */
	private fun loadMeta(releaseMbid: String?) {
		metaJob?.cancel()
		metaJob = viewModelScope.launch {
			if (!lbBotManager.isConfigured) return@launch
			lbBotManager.albumMeta(rgid, releaseMbid, LbCachePolicy.CACHE_ONLY)
				.collect { cached -> if (cached != null) _state.value = _state.value.copy(meta = cached) }
			val online = connectivityManager.isOnline
			if (!online.value) online.first { it }
			if (!lbBotManager.ensureAvailability()) return@launch
			lbBotManager.albumMeta(rgid, releaseMbid).collect { meta ->
				if (meta != null || _state.value.meta == null) _state.value = _state.value.copy(meta = meta)
			}
		}
	}

	fun openAbout() {
		_state.value = _state.value.copy(aboutOpen = true)
	}

	fun dismissAbout() {
		_state.value = _state.value.copy(aboutOpen = false)
	}

	/**
	 * The index row, title and artist straight out of lb-bot's index mirror — a Room read, so
	 * it lands before `/lb/album/releases`, and offline too.
	 *
	 * The row is what this page otherwise had to ask the network for after the detail and the
	 * tracklist: whether the library holds this release-group (its Navidrome album ids — the
	 * screen then redirects to the owned album straight away), and the `incomplete` row's gap
	 * handle. The artist row behind it names lb-bot's artist, which [resolveArtistTarget] uses.
	 * A release-group filed under several artists prefers the one this page was opened for.
	 */
	private suspend fun applyMirror() {
		if (!lbBotManager.isConfigured) return
		val found = runCatching { lbIndexSync.releasesByRgid(rgid, preferArtistKey = artistMbid) }
			.onFailure { Logger.w("ExternalAlbumViewModel", "index mirror read failed", it) }
			.getOrNull()
			?.firstOrNull()
			?: return
		mirrored = found
		_state.value = _state.value.copy(
			indexed = found.release,
			ownedAlbumId = found.release.navidromeAlbumIds.firstOrNull { it.isNotBlank() },
			mirrorTitle = found.release.title,
			mirrorArtist = found.artist?.name.orEmpty()
		)
	}

	/**
	 * Decide where the artist credit leads, best answer first.
	 *
	 * The library comes before MusicBrainz, and Room comes before lb-bot, for the
	 * reason the album side of this page already learned: lb-bot's ownership marking
	 * is only as complete as its discography index, while Room holds the whole
	 * library and can answer exactly, offline, for free. An artist the user owns must
	 * open *their* page — the external one shows every album as "Added — syncing".
	 *
	 * [detailMbid] is what makes this reachable at all from a Deezer row. Deezer
	 * carries no MBIDs, so such a row arrives with neither an artist id nor an
	 * artist MBID, and until `/lb/album/releases` started returning one there was
	 * simply nothing to open — the control hid itself and the discography scan
	 * behind it was unreachable.
	 */
	private suspend fun resolveArtistTarget(detailMbid: String, detailName: String) {
		// 1. The caller already knew the library has them.
		if (artistId.isNotBlank()) {
			_state.value = _state.value.copy(artistTarget = ArtistTarget.Library(artistId))
			return
		}

		// 1b. lb-bot's index files this release-group under an artist it matched to a
		//     Navidrome id — the library's own id, no name matching involved. Only when Room
		//     has that artist: a featured artist can carry an id with no page (§5).
		val mirrorArtist = mirrored?.artist
		val mirrorNdId = mirrorArtist?.ndArtistId.orEmpty()
		if (mirrorNdId.isNotBlank() && !mirrorNdId.startsWith("mb:")) {
			val local = runCatching { artistDao.getArtistById(mirrorNdId) }.getOrNull()
			if (local != null) {
				_state.value = _state.value.copy(artistTarget = ArtistTarget.Library(local.artistId))
				return
			}
		}

		// 2. Ask Room. Both spellings: the page's own parameter is the browse row's
		//    artist ("Daft Punk") while lb-bot's is the full MusicBrainz credit
		//    ("Daft Punk feat. …"), and either may be the one the library filed.
		val names = listOf(artistName, detailName).map { it.trim() }.filter { it.isNotBlank() }
		if (names.isNotEmpty()) {
			val local = runCatching { artistDao.getArtistsByNames(names) }.getOrNull().orEmpty()
			// In the order asked, so the browse row's plainer name wins a tie.
			val match = names.firstNotNullOfOrNull { wanted ->
				local.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
			}
			if (match != null) {
				_state.value = _state.value.copy(artistTarget = ArtistTarget.Library(match.artistId))
				return
			}
		}

		// 3. MusicBrainz — the page's own parameter, else what lb-bot just answered, else
		//    the mirror's artist.
		val mbid = artistMbid.ifBlank { detailMbid }.ifBlank { mirrorArtist?.mbid.orEmpty() }
		if (mbid.isNotBlank()) {
			_state.value = _state.value.copy(
				artistTarget = ArtistTarget.External(mbid, names.firstOrNull().orEmpty())
			)
		}
		// 4. Nothing identifies them. The credit stays plain text rather than
		//    becoming a control that goes nowhere.
	}

	private suspend fun refreshIndexRow() {
		// The mirror already answered: that IS the index row, and it is kept current by the
		// feed, so the discography read (and the single-release add, which only runs for a
		// row the index lacks) has nothing to add.
		if (mirrored != null) return
		if (artistMbid.isBlank()) return
		val disco = lbBotManager.discography("mb:$artistMbid", artistMbid)
		val row = disco?.releases?.firstOrNull { it.rgid == rgid }
		_state.value = _state.value.copy(
			indexed = row,
			ownedAlbumId = row?.navidromeAlbumIds?.firstOrNull { it.isNotBlank() }
		)
		if (row != null || !disco?.indexed.let { it == true }) return
		// The route is a hub whitelist entry; an older hub answers a plain 404, which
		// no HTTP client raises as an error. Check before pressing rather than after.
		// Worbus P2 (review M-10): and it is an admin route, which a non-admin never posts.
		// Re-review N-b: the visit's one add is spent by a step that asks or answers, never by a look
		// made before the hub said the user is an admin. Decided and spent with no suspension between,
		// so a second look running beside this one sees it spent.
		val step = externalIndexAdd(lbBotManager.supportsSingleReleaseIndex, lbBotManager.roles.value.admin, indexAddTried)
		if (step.spendsTheVisit()) indexAddTried = true
		when (step) {
			ExternalIndexAdd.SKIP, ExternalIndexAdd.DONE -> return
			ExternalIndexAdd.UNSUPPORTED -> {
				_state.value = _state.value.copy(indexAddFailed = true)
				return
			}
			ExternalIndexAdd.POST -> Unit
		}
		// The detail this screen already loaded is lb-bot's escape hatch when
		// MusicBrainz is inside its five-minute failure cooldown for this
		// release-group: without it one 503 makes the add fail for everyone who
		// asks next, and this page already holds what the row needs.
		val detail = _state.value.detail
		val result = lbBotManager.indexRelease(
			rgid = rgid,
			mbid = artistMbid,
			ndId = "mb:$artistMbid",
			name = artistName,
			external = true,
			title = detail?.title.orEmpty(),
			artist = detail?.artist.orEmpty().ifBlank { artistName },
			type = detail?.primaryType.orEmpty(),
			year = detail?.year.orEmpty()
		)
		if (result !is LbBotManager.LbResult.Ok) {
			_state.value = _state.value.copy(indexAddFailed = true)
			return
		}
		val added = lbBotManager.discography("mb:$artistMbid", artistMbid)
			?.releases?.firstOrNull { it.rgid == rgid }
		_state.value = _state.value.copy(
			indexed = added,
			ownedAlbumId = added?.navidromeAlbumIds?.firstOrNull { it.isNotBlank() }
		)
	}
}

/** What the not-owned album page does about a release the index lacks (review M-10). */
internal enum class ExternalIndexAdd {
	/** A non-admin: the admin route is not posted, and nothing failed. */
	SKIP,

	/** An admin on a hub without the route: said as a failed add, as before. */
	UNSUPPORTED,

	/** An admin on a hub with the route: `POST /lb/artist/release`. */
	POST,

	/** This visit's one add was already made (or answered unsupported). */
	DONE
}

/**
 * Whether [this] step uses up the visit's one add (re-review N-b): only a step that asks (POST) or that
 * answers for the hub (UNSUPPORTED). A look made before the hub has said the user is an admin (a
 * welcome still to come) posts nothing and leaves the add for when it does.
 */
internal fun ExternalIndexAdd.spendsTheVisit(): Boolean =
	this == ExternalIndexAdd.POST || this == ExternalIndexAdd.UNSUPPORTED

internal fun externalIndexAdd(supported: Boolean, admin: Boolean, tried: Boolean): ExternalIndexAdd = when {
	!admin -> ExternalIndexAdd.SKIP
	tried -> ExternalIndexAdd.DONE
	!supported -> ExternalIndexAdd.UNSUPPORTED
	else -> ExternalIndexAdd.POST
}

/** How long a landed request keeps looking for its album in the library. */
private const val LANDING_FOLLOW_MS = 180_000L

/** How often it looks between library bumps. */
private const val LANDING_POLL_MS = 5_000L

/** B-396: how often a fill another device started is read again while it runs (frames come between). */
private const val ELSEWHERE_POLL_MS = 10_000L
