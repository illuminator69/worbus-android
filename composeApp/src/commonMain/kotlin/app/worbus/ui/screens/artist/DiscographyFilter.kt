package app.worbus.ui.screens.artist

import app.worbus.ui.screens.artist.viewmodels.DiscographyEntry
import app.worbus.ui.screens.artist.viewmodels.DiscographySection

/*
 * navi-connect P4, round 2: the discography's filters, as the owner's mockups draw them. A row of
 * type chips with counts ("All 13", "Albums 5", "EPs 3"), an ownership menu (All, Owned, Partly
 * owned, Missing) and a sort, in place of every section stacked down the artist page. Pure, so the
 * counts and the order are tests (`DiscographyFilterTest`).
 */

/** Where the library stands on one release, as the ownership menu asks it. */
enum class Ownership { ALL, OWNED, PARTLY, MISSING }

/**
 * [LISTENBRAINZ_POPULAR] (discovery stage 2): by how much ListenBrainz's users play each release, offered
 * only when an answer with rows exists ([sortsOffered]).
 */
enum class DiscographySort { MOST_PLAYED, LISTENBRAINZ_POPULAR, NEWEST, OLDEST, TITLE }

/**
 * The sorts a page offers: "Most played" only with the library's plays ([playsKnown]), "Popular on
 * ListenBrainz" only with a popularity answer that has rows ([lbPopularKnown]).
 */
fun sortsOffered(
	playsKnown: Boolean,
	lbPopularKnown: Boolean,
	/** The popularity is still being read ([current] restored as ListenBrainz's sort keeps its place). */
	lbPending: Boolean = false,
	current: DiscographySort? = null
): List<DiscographySort> =
	DiscographySort.entries.filter {
		when (it) {
			DiscographySort.MOST_PLAYED -> playsKnown
			DiscographySort.LISTENBRAINZ_POPULAR ->
				lbPopularKnown || (lbPending && current == DiscographySort.LISTENBRAINZ_POPULAR)
			else -> true
		}
	}

/**
 * A saved sort the page does not offer (the answer went, or never came) reads as the page's default.
 * Review note 7: a restored "Popular on ListenBrainz" holds while the answer is still being read
 * ([lbPending]), so the menu and the list do not fall back and flip again when it lands.
 */
fun DiscographyFilter.offered(playsKnown: Boolean, lbPopularKnown: Boolean, lbPending: Boolean = false): DiscographyFilter =
	if (sort in sortsOffered(playsKnown, lbPopularKnown, lbPending, sort)) this
	else copy(sort = if (playsKnown) DiscographySort.MOST_PLAYED else DiscographySort.NEWEST)

/** The key a release has in a popularity answer (its release group, lower-case); blank without one. */
private fun lbKeyOf(entry: DiscographyEntry): String = entry.release?.rgid.orEmpty().lowercase()

/** Whether lb-bot marked [entry] "Popular" (one of the artist's three most played plain Albums). */
fun isLbPopular(entry: DiscographyEntry, popular: Set<String>): Boolean {
	val key = lbKeyOf(entry)
	return key.isNotBlank() && key in popular
}

data class DiscographyFilter(
	/** One release type (`album`, `ep`, …), or null for all of them. */
	val type: String? = null,
	val ownership: Ownership = Ownership.ALL,
	val sort: DiscographySort = DiscographySort.MOST_PLAYED
)

/** One type chip: null [type] is "All". */
data class TypeChip(val type: String?, val count: Int)

/**
 * What the list shows. [flat] when an ownership filter is on: one list with each row naming its
 * type, under a heading that counts the matches ("4 missing of 13"), as the mockup's filtered page
 * reads. Otherwise one section per type, in lb-bot's type order.
 */
data class DiscographyView(
	val sections: List<DiscographySection>,
	val flat: Boolean,
	val matched: Int,
	val total: Int
)

/** Each entry's release type (its section's), for a list that is not split by type. */
fun entryTypes(sections: List<DiscographySection>): Map<String, String> =
	sections.flatMap { section -> section.entries.map { it.key to section.type } }.toMap()

/** Owned covers a release lb-bot has placed and Navidrome has not indexed yet ("Added, syncing"). */
fun ownershipOf(entry: DiscographyEntry): Ownership = when {
	entry.gapGroupId != null -> Ownership.PARTLY
	entry.owned || entry.pendingSync -> Ownership.OWNED
	else -> Ownership.MISSING
}

/** "All N" first, then one chip per type that has releases, in the sections' order. */
fun typeChips(sections: List<DiscographySection>): List<TypeChip> {
	val withReleases = sections.filter { it.entries.isNotEmpty() }
	return listOf(TypeChip(null, withReleases.sumOf { it.entries.size })) +
		withReleases.map { TypeChip(it.type, it.entries.size) }
}

/** [lbPlays]: ListenBrainz's plays by release group, for [DiscographySort.LISTENBRAINZ_POPULAR]; null without an answer. */
fun discographyView(
	sections: List<DiscographySection>,
	filter: DiscographyFilter,
	lbPlays: Map<String, Long>? = null
): DiscographyView {
	val total = sections.sumOf { it.entries.size }
	// A type that has gone (a rescan changed the sections) shows everything rather than nothing.
	val typed = sections.filter { it.entries.isNotEmpty() }
		.filter { filter.type == null || it.type == filter.type }
		.ifEmpty { sections.filter { it.entries.isNotEmpty() } }
	val comparator = comparatorFor(filter.sort, lbPlays)
	if (filter.ownership == Ownership.ALL) {
		// Review m1: one row per key in a section (the lazy list throws on a repeated key; the old Column drew it twice).
		val sorted = typed.map { section -> section.copy(entries = section.entries.distinctBy { it.key }.sortedWith(comparator)) }
		return DiscographyView(sorted, flat = false, matched = sorted.sumOf { it.entries.size }, total = total)
	}
	val matches = typed.flatMap { it.entries }
		.distinctBy { it.key }
		.filter { ownershipOf(it) == filter.ownership }
		.sortedWith(comparator)
	return DiscographyView(
		sections = if (matches.isEmpty()) emptyList() else listOf(DiscographySection("", matches)),
		flat = true,
		matched = matches.size,
		total = total
	)
}

/**
 * The few releases the artist page shows above "See discography": the ones the library plays most,
 * then what has just landed, then the newest albums it lacks. Plays are Navidrome's, so a release
 * the library does not hold has none and cannot outrank one it plays.
 *
 * Discovery stage 2: with ListenBrainz's plays ([lbPlays], by release group) the albums it lacks are in
 * the order ListenBrainz's users play them, the ones it has no count for after them, newest first. Null
 * (no answer, an artist ListenBrainz does not know) is today's order.
 */
fun popularReleases(
	sections: List<DiscographySection>,
	limit: Int = 4,
	lbPlays: Map<String, Long>? = null
): List<DiscographyEntry> {
	val all = sections.flatMap { it.entries }
	val owned = all.filter { it.album != null }
		.sortedWith(compareByDescending<DiscographyEntry> { it.album?.playCount ?: 0 }.then(newestFirst))
	val syncing = all.filter { it.pendingSync }.sortedWith(newestFirst)
	val missingAlbums = sections.filter { it.type == "album" }
		.flatMap { it.entries }
		.filter { ownershipOf(it) == Ownership.MISSING }
		.sortedWith(if (lbPlays == null) newestFirst else byListenBrainz(lbPlays))
	return (owned + syncing + missingAlbums).distinctBy { it.key }.take(limit)
}

/**
 * The strip's order as first drawn on this visit (Ruling 11): its keys, and [basis], where the library
 * stood on every release when it was drawn.
 */
data class StripFreeze(val basis: Set<String>, val keys: List<String>)

private fun stripBasis(sections: List<DiscographySection>): Set<String> =
	sections.flatMap { it.entries }.mapTo(HashSet()) { "${it.key}\u0000${ownershipOf(it)}" }

/**
 * [popularReleases], with its order fixed at the first draw of a visit (Ruling 11): a ListenBrainz
 * answer that lands later does not move the rows under the reader; a new visit ([frozen] null) draws
 * in its order. The strip is drawn again only when a release changes (one is added, goes, or lands:
 * the [StripFreeze.basis] moves). The rows are always the current entries, in the kept order. Returns
 * the strip and what to keep; nothing drawn keeps nothing.
 */
fun frozenPopularReleases(
	frozen: StripFreeze?,
	sections: List<DiscographySection>,
	lbPlays: Map<String, Long>?,
	limit: Int = 4
): Pair<List<DiscographyEntry>, StripFreeze?> {
	val basis = stripBasis(sections)
	if (frozen != null && frozen.basis == basis) {
		val byKey = sections.flatMap { it.entries }.associateBy { it.key }
		val kept = frozen.keys.mapNotNull { byKey[it] }
		if (kept.size == frozen.keys.size) return kept to frozen
	}
	val strip = popularReleases(sections, limit, lbPlays)
	return strip to (if (strip.isEmpty()) null else StripFreeze(basis, strip.map { it.key }))
}

/** Years are strings ("2019", sometimes blank); a blank one sorts after every real year. */
private fun yearOf(entry: DiscographyEntry): Int? = entry.year.take(4).toIntOrNull()

private val newestFirst: Comparator<DiscographyEntry> =
	compareBy<DiscographyEntry> { yearOf(it) == null }.thenByDescending { yearOf(it) ?: 0 }

private val oldestFirst: Comparator<DiscographyEntry> =
	compareBy<DiscographyEntry> { yearOf(it) == null }.thenBy { yearOf(it) ?: 0 }

/** ListenBrainz's plays, most first; a release it has no count for after them, newest first. */
private fun byListenBrainz(lbPlays: Map<String, Long>): Comparator<DiscographyEntry> =
	compareBy<DiscographyEntry> { lbPlays[lbKeyOf(it)] == null }
		.thenByDescending { lbPlays[lbKeyOf(it)] ?: 0L }
		.then(newestFirst)

private fun comparatorFor(sort: DiscographySort, lbPlays: Map<String, Long>?): Comparator<DiscographyEntry> = when (sort) {
	// Plays first; a release with none (or none to have: not in the library) falls back to newest.
	DiscographySort.MOST_PLAYED ->
		compareByDescending<DiscographyEntry> { it.album?.playCount ?: 0 }.then(newestFirst)
	// Without an answer the page does not offer it ([offered]); a stray one reads as newest.
	DiscographySort.LISTENBRAINZ_POPULAR -> byListenBrainz(lbPlays.orEmpty())
	DiscographySort.NEWEST -> newestFirst
	DiscographySort.OLDEST -> oldestFirst
	DiscographySort.TITLE -> compareBy { it.title.lowercase() }
}
