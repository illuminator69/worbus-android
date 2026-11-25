package app.worbus.ui.screens.follows

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.worbus.data.database.dao.ArtistDao
import app.worbus.domain.manager.FollowWrite
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbFollowRelease
import app.worbus.domain.manager.LbFollows
import app.worbus.domain.manager.WishlistState
import app.worbus.domain.manager.FOLLOW_DEFAULT_TYPES
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One release row as the page draws it. */
@Immutable
data class FollowsReleaseRow(val release: LbFollowRelease, val text: FollowReleaseText)

@Immutable
data class FollowsUi(
	val page: FollowsPage = FollowsPage.Loading,
	val answer: LbFollows? = null,
	val rows: List<FollowShown> = emptyList(),
	val releases: List<FollowsReleaseRow> = emptyList(),
	val status: FollowsStatus = FollowsStatus.None,
	/** The server-wide stop is off: "Adding by itself is turned off on this server." */
	val serverStop: Boolean = false,
	/** A follow's Navidrome artist id → its picture's cover id, from Room (one query a page). */
	val artistArt: Map<String, String?> = emptyMap(),
	/** A row whose write is on its way (its Follow again or Unfollow), by MBID. */
	val busy: Set<String> = emptySet(),
	/** lb-bot's refusal in its words, or "" for the generic sentence; null with nothing to say. */
	val error: String? = null
)

/**
 * The Following page (Task A2): the caller's follows and the releases the watcher recorded, read from
 * [LbBotManager.follows] (never cached). Unfollowing keeps the row in place with "Follow again" until the page is
 * left ([followsShown]); the wishlist is read once so a non-admin's automatic ask says "Asked for".
 */
class FollowsViewModel(
	private val lbBotManager: LbBotManager,
	private val artistDao: ArtistDao
) : ViewModel() {
	private val gone = MutableStateFlow<Map<String, GoneFollow>>(emptyMap())

	/** The visit's order of the rows ([placeFollows], Ruling 14). */
	private val placed = MutableStateFlow<List<String>>(emptyList())
	private val wishlistStates = MutableStateFlow<Map<String, WishlistState>>(emptyMap())
	private val artistArt = MutableStateFlow<Map<String, String?>>(emptyMap())
	private val busy = MutableStateFlow<Set<String>>(emptySet())
	private val error = MutableStateFlow<String?>(null)

	private val inputs = combine(
		lbBotManager.followsAnnounced, lbBotManager.follows, lbBotManager.followsReadFailed, gone, wishlistStates
	) { announced, answer, failed, gone, wishlist -> Inputs(announced, answer, failed, gone, wishlist) }

	private val extras = combine(artistArt, busy, error, placed) { art, busy, error, placed -> Extras(art, busy, error, placed) }

	val state: StateFlow<FollowsUi> = combine(inputs, extras) { input, extra ->
		val art = extra.art
		val busy = extra.busy
		val error = extra.error
		val answer = input.answer
		FollowsUi(
			page = followsPage(input.announced, answer, input.failed, input.gone.isNotEmpty()),
			answer = answer,
			rows = followsShown(answer?.follows.orEmpty(), input.gone, extra.placed),
			releases = answer?.releases.orEmpty().map { FollowsReleaseRow(it, followReleaseWords(it, input.wishlist[it.rgid])) },
			status = answer?.let(::followsStatus) ?: FollowsStatus.None,
			serverStop = answer?.autoAddOn == false,
			artistArt = art,
			busy = busy,
			error = error
		)
	}.stateIn(viewModelScope, SharingStarted.Eagerly, FollowsUi())

	private data class Extras(
		val art: Map<String, String?>,
		val busy: Set<String>,
		val error: String?,
		val placed: List<String>
	)

	private data class Inputs(
		val announced: Boolean,
		val answer: LbFollows?,
		val failed: Boolean,
		val gone: Map<String, GoneFollow>,
		val wishlist: Map<String, WishlistState>
	)

	init {
		// The first read is the screen's (each visit: FollowsScreen's LaunchedEffect).
		viewModelScope.launch {
			lbBotManager.follows.collect { answer ->
				if (answer != null) placed.update { placeFollows(it, answer.follows) }
				readArt(answer)
			}
		}
	}

	/** Every visit and a pull: the follows, and the wishlist's states for "Asked for". */
	fun refresh() = viewModelScope.launch {
		lbBotManager.refreshFollows()
		if (lbBotManager.supportsWishlist) {
			lbBotManager.wishlistRead()?.let { read ->
				wishlistStates.value = read.wishlist.associate { it.rgid to it.asksState }
			}
		}
	}

	private suspend fun readArt(answer: LbFollows?) {
		val ids = answer?.follows.orEmpty().map { it.artistId }.filter { it.isNotBlank() && it !in artistArt.value }
		if (ids.isEmpty()) return
		try {
			val held = artistDao.getArtistsByIds(ids).associate { it.artistId to it.coverArtId }
			artistArt.update { it + held }
		} catch (e: CancellationException) {
			throw e
		} catch (_: Exception) {
			// No picture: the placeholder, as for an artist the library does not hold.
		}
	}

	/** Unfollow, keeping the row where it is with "Follow again". */
	fun unfollow(shown: FollowShown) {
		val follow = shown.follow
		gone.update { it + (follow.mbid to GoneFollow(follow)) }
		write(follow.mbid, onFailure = { gone.update { it - follow.mbid } }) { lbBotManager.unfollow(follow.mbid) }
	}

	/** Follow again with what the follow had (its types and its own switch). */
	fun followAgain(shown: FollowShown) {
		val follow = shown.follow
		write(follow.mbid, onFailure = {}) {
			val first = lbBotManager.follow(follow.mbid, follow.name)
			if (first is FollowWrite.Done && (follow.types.toSet() != FOLLOW_DEFAULT_TYPES.toSet() || follow.auto)) {
				lbBotManager.updateFollow(follow.mbid, types = follow.types, auto = follow.auto.takeIf { it })
			} else first
		}
	}

	fun clearError() {
		error.value = null
	}

	private fun write(mbid: String, onFailure: () -> Unit, call: suspend () -> FollowWrite) {
		if (mbid in busy.value) return
		busy.update { it + mbid }
		error.value = null
		viewModelScope.launch {
			try {
				when (val result = call()) {
					is FollowWrite.Done -> Unit
					is FollowWrite.Refused -> {
						onFailure()
						error.value = result.message
					}
					is FollowWrite.Failed -> {
						onFailure()
						error.value = ""
					}
				}
			} finally {
				busy.update { it - mbid }
			}
		}
	}
}
