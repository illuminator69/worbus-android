package app.worbus.ui.screens.artist

import app.worbus.ui.screens.artist.viewmodels.DiscographySection

/*
 * Discovery stage 2, Task A4: "Get this artist" puts several of an artist's missing albums on the
 * wishlist at once, as the desktop's modal does (D4). Every rule is here, pure (`GetArtistTest`): which
 * releases are offered (the ones the library lacks entirely, with a release group), in what order (Albums
 * first, then the rest; within each by ListenBrainz plays when known, else newest), which are checked at
 * first (the first twenty), the cap of twenty checked, and the adds one at a time with one count at the end.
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

/** How the adds went: said once, at the end. */
data class GetArtistResult(val added: Int, val failed: Int)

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
 * first, or newest first without an answer. The first [max] are checked.
 */
fun getArtistSelection(
	items: List<GetArtistItem>,
	lbPlays: Map<String, Long>? = null,
	max: Int = GET_ARTIST_MAX
): GetArtistSelection {
	val plays: (GetArtistItem) -> Long? = { lbPlays?.get(it.rgid.lowercase()) }
	val ordered = items.sortedWith(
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
	add: suspend (GetArtistItem) -> Boolean,
	onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
): GetArtistResult {
	var added = 0
	var failed = 0
	items.forEachIndexed { index, item ->
		val ok = try {
			add(item)
		} catch (e: kotlin.coroutines.cancellation.CancellationException) {
			throw e
		} catch (e: Exception) {
			false
		}
		if (ok) added++ else failed++
		onProgress(index + 1, items.size)
	}
	return GetArtistResult(added, failed)
}
