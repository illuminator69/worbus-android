package app.worbus.ui.screens.artist

import app.worbus.domain.manager.LbWishlist
import app.worbus.ui.screens.artist.viewmodels.DiscographySection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * Discovery stage 2, Task A4: "Get this artist" puts several of an artist's missing albums on the
 * wishlist at once, as the desktop's modal does (D4). Every rule is here, pure (`GetArtistTest`): which
 * releases are offered (the ones the library lacks entirely, with a release group), in what order (Albums
 * first, then the rest; within each by ListenBrainz plays when known, else newest), which are checked at
 * first (the first twenty), the cap of twenty checked, and the adds one at a time with one count at the end.
 * Fix round (review findings 3, 4): an album already on the wishlist is not offered, and lb-bot's
 * `added: false` is counted as "already on the wishlist", never as added; the run and its result belong
 * to the page's ViewModel ([GetArtistRunner]), so a rotation or an album opened mid-run does not end it,
 * and the result is kept until it has been seen ([GetArtistUi]).
 */

/** At most this many are checked, and so added, in one go. */
const val GET_ARTIST_MAX = 20

/** One release the picker offers. [type] is lb-bot's section type (`album`, `ep`, …). */
data class GetArtistItem(
	val rgid: String,
	val title: String,
	val type: String,
	val year: String
)

/** The picker's list, in its order, and the ones checked when it opens. */
data class GetArtistSelection(
	val items: List<GetArtistItem>,
	val checked: Set<String>
)

/** How the adds went: said once, at the end. [already]: lb-bot had it on the wishlist (its `added: false`). */
data class GetArtistResult(val added: Int, val failed: Int, val already: Int = 0)

/** What one add came to. */
enum class AddOutcome { ADDED, ALREADY, FAILED }

/** lb-bot's answer to one add: no answer or not `ok` is a failure; `added: false` was already listed. */
fun wishlistAddOutcome(answer: LbWishlist?): AddOutcome = when {
	answer == null || !answer.ok -> AddOutcome.FAILED
	answer.added == false -> AddOutcome.ALREADY
	else -> AddOutcome.ADDED
}

/** The releases the library lacks entirely (not partly owned, not syncing), each once, with a release group. */
fun getArtistItems(sections: List<DiscographySection>): List<GetArtistItem> =
	sections.flatMap { section ->
		section.entries
			.filter { ownershipOf(it) == Ownership.MISSING }
			.mapNotNull { entry ->
				val rgid = entry.release?.rgid.orEmpty()
				if (rgid.isBlank()) null
				else GetArtistItem(rgid = rgid, title = entry.title.ifBlank { entry.release?.title.orEmpty() }, type = section.type, year = entry.year)
			}
	}.distinctBy { it.rgid.lowercase() }

private fun yearOf(item: GetArtistItem): Int? = item.year.take(4).toIntOrNull()

/**
 * The picker's order and its first checks. Albums first, then every other type; within each, by
 * ListenBrainz's plays ([lbPlays], lower-case release groups) with the uncounted after them newest
 * first, or newest first without an answer. The first [max] are checked. An album already on the
 * wishlist ([listed], release groups in any case) is not offered.
 */
fun getArtistSelection(
	items: List<GetArtistItem>,
	lbPlays: Map<String, Long>? = null,
	max: Int = GET_ARTIST_MAX,
	listed: Set<String> = emptySet()
): GetArtistSelection {
	val plays: (GetArtistItem) -> Long? = { lbPlays?.get(it.rgid.lowercase()) }
	val onList = listed.mapTo(HashSet()) { it.lowercase() }
	val ordered = items.filter { it.rgid.lowercase() !in onList }.sortedWith(
		compareBy<GetArtistItem> { it.type != "album" }
			.thenBy { plays(it) == null }
			.thenByDescending { plays(it) ?: 0L }
			.thenBy { yearOf(it) == null }
			.thenByDescending { yearOf(it) ?: 0 }
	)
	return GetArtistSelection(ordered, ordered.take(max.coerceAtLeast(0)).mapTo(LinkedHashSet()) { it.rgid })
}

/** A tap on [rgid]: unchecks a checked one; checks another only while fewer than [max] are checked. */
fun toggleGetArtist(checked: Set<String>, rgid: String, max: Int = GET_ARTIST_MAX): Set<String> = when {
	rgid in checked -> checked - rgid
	checked.size >= max -> checked
	else -> checked + rgid
}

/**
 * The adds, one at a time and in order (the hub's proxy has four slots for every lb-bot route), each
 * reported to [onProgress] as it finishes; a failure is counted, never thrown, and the next one runs.
 */
suspend fun addOneByOne(
	items: List<GetArtistItem>,
	add: suspend (GetArtistItem) -> AddOutcome,
	onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
): GetArtistResult {
	var added = 0
	var failed = 0
	var already = 0
	items.forEachIndexed { index, item ->
		val outcome = try {
			add(item)
		} catch (e: kotlin.coroutines.cancellation.CancellationException) {
			throw e
		} catch (e: Exception) {
			AddOutcome.FAILED
		}
		when (outcome) {
			AddOutcome.ADDED -> added++
			AddOutcome.ALREADY -> already++
			AddOutcome.FAILED -> failed++
		}
		onProgress(index + 1, items.size)
	}
	return GetArtistResult(added, failed, already)
}

/**
 * The picker and its run as the page keeps them. [loading]: the wishlist is being read, so what it
 * already holds can be left out. [result] stays until the sheet has shown it and been closed.
 */
data class GetArtistUi(
	val open: Boolean = false,
	val loading: Boolean = false,
	val items: List<GetArtistItem> = emptyList(),
	val checked: Set<String> = emptySet(),
	val running: Boolean = false,
	val done: Int = 0,
	val total: Int = 0,
	val result: GetArtistResult? = null
) {
	/** A run that ended while the sheet was closed: the page says how it went beside the button. */
	val resultBesideButton: Boolean get() = result != null && !open
}

/** The button: back to a run or a result not yet seen, else a fresh pick (the wishlist read first). */
fun openGetArtist(ui: GetArtistUi): GetArtistUi =
	if (ui.running || ui.result != null) ui.copy(open = true) else GetArtistUi(open = true, loading = true)

/** The pick, once the wishlist has been read; dropped if the sheet was closed meanwhile. */
fun pickedGetArtist(ui: GetArtistUi, selection: GetArtistSelection): GetArtistUi =
	if (ui.open && ui.loading) ui.copy(loading = false, items = selection.items, checked = selection.checked) else ui

/** Closed: a result the sheet was showing has been seen and goes; a run goes on. */
fun dismissGetArtist(ui: GetArtistUi): GetArtistUi =
	if (ui.open && ui.result != null && !ui.running) GetArtistUi() else ui.copy(open = false)

/** Add pressed. */
fun startedGetArtist(ui: GetArtistUi): GetArtistUi =
	ui.copy(running = true, done = 0, total = ui.items.count { it.rgid in ui.checked }, result = null)

/** The run's end, whether or not the sheet is open. */
fun finishedGetArtist(ui: GetArtistUi, result: GetArtistResult): GetArtistUi =
	ui.copy(running = false, result = result)

/**
 * "Get this artist" as a page's ViewModel holds it (review finding 3): the run is in [scope]
 * (`viewModelScope`), so rotating the phone or opening an album mid-run does not end it, and the sheet
 * comes back on it. [listed] reads the wishlist's release groups; [add] puts one album on it.
 */
class GetArtistRunner(
	private val scope: CoroutineScope,
	private val listed: suspend () -> Set<String>,
	private val add: suspend (item: GetArtistItem, artist: String) -> AddOutcome
) {
	private val _ui = MutableStateFlow(GetArtistUi())
	val ui: StateFlow<GetArtistUi> = _ui.asStateFlow()

	private var pickJob: Job? = null

	fun open(items: List<GetArtistItem>, lbPlays: Map<String, Long>?) {
		val next = openGetArtist(_ui.value)
		_ui.value = next
		if (!next.loading) return
		pickJob?.cancel()
		pickJob = scope.launch {
			val onList = try {
				listed()
			} catch (e: kotlin.coroutines.cancellation.CancellationException) {
				throw e
			} catch (e: Exception) {
				emptySet()
			}
			_ui.update { pickedGetArtist(it, getArtistSelection(items, lbPlays, listed = onList)) }
		}
	}

	fun toggle(rgid: String) {
		_ui.update { if (it.running || it.result != null) it else it.copy(checked = toggleGetArtist(it.checked, rgid)) }
	}

	fun dismiss() {
		_ui.update { dismissGetArtist(it) }
	}

	fun start(artist: String) {
		val ui = _ui.value
		if (ui.running || ui.loading || ui.checked.isEmpty()) return
		val chosen = ui.items.filter { it.rgid in ui.checked }
		_ui.value = startedGetArtist(ui)
		scope.launch {
			val result = addOneByOne(
				chosen,
				add = { add(it, artist) },
				onProgress = { done, _ -> _ui.update { u -> u.copy(done = done) } }
			)
			_ui.update { finishedGetArtist(it, result) }
		}
	}
}
