package app.worbus.ui.screens.follows

import app.worbus.domain.manager.FollowReleaseState
import app.worbus.domain.manager.LbFollow
import app.worbus.domain.manager.LbFollowLast
import app.worbus.domain.manager.LbFollowRelease
import app.worbus.domain.manager.LbFollows
import app.worbus.domain.manager.WishlistState
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/*
 * Follow an artist (I-007), Task A2: everything the Following page decides, pure (`FollowsModelTest`). The words
 * are the desktop's (lane D's `follows.ts`); this file names which, the screen resolves them.
 */

enum class FollowTypeWord { ALBUMS, EPS, SINGLES }

/** A follow's types in the sheet's order (Albums, EPs, Singles); anything else lb-bot may send is left out. */
fun followTypeWords(types: List<String>): List<FollowTypeWord> = buildList {
	if ("Album" in types) add(FollowTypeWord.ALBUMS)
	if ("EP" in types) add(FollowTypeWord.EPS)
	if ("Single" in types) add(FollowTypeWord.SINGLES)
}

/** A follow's newest recorded release: "Coming <date>: <title>", "Out <date>: <title>", "Nothing seen yet". */
sealed interface FollowLastLine {
	data object None : FollowLastLine
	data class Coming(val date: String, val title: String) : FollowLastLine
	data class Out(val date: String, val title: String) : FollowLastLine
}

fun followLastLine(last: LbFollowLast?): FollowLastLine = when {
	last == null -> FollowLastLine.None
	last.releaseState == FollowReleaseState.UPCOMING -> FollowLastLine.Coming(last.releaseDate, last.title)
	else -> FollowLastLine.Out(last.releaseDate, last.title)
}

enum class FollowReleaseWord { COMING, OUT, ON_WISHLIST, ASKED_FOR, DECLINED, REMOVED, IN_LIBRARY, WAITING }

/** A recorded release in words: [waiting] is lb-bot's sentence for a `waiting` one, [note] its own line (`owned`). */
data class FollowReleaseText(val word: FollowReleaseWord, val waiting: String = "", val note: String = "")

/**
 * A recorded release's words. lb-bot's note is shown for `waiting` (in the words) and `owned` (its own line) only:
 * an `added` release's note is a code (`already_on_list`, contract change). An `added` release whose wishlist row
 * is `asked` was a non-admin's automatic ask (Ruling 1): "Asked for"; one whose row an admin declined says so
 * ("An admin declined it.", controller Ruling 24, B-565).
 */
fun followReleaseWords(release: LbFollowRelease, wishlistState: WishlistState?): FollowReleaseText =
	when (release.releaseState) {
		FollowReleaseState.ADDED -> FollowReleaseText(
			when (wishlistState) {
				WishlistState.ASKED -> FollowReleaseWord.ASKED_FOR
				WishlistState.DECLINED -> FollowReleaseWord.DECLINED
				else -> FollowReleaseWord.ON_WISHLIST
			}
		)
		FollowReleaseState.OWNED -> FollowReleaseText(FollowReleaseWord.IN_LIBRARY, note = release.note)
		FollowReleaseState.REMOVED -> FollowReleaseText(FollowReleaseWord.REMOVED)
		FollowReleaseState.UPCOMING -> FollowReleaseText(FollowReleaseWord.COMING)
		FollowReleaseState.WAITING -> FollowReleaseText(FollowReleaseWord.WAITING, waiting = release.note)
		FollowReleaseState.OUT -> FollowReleaseText(FollowReleaseWord.OUT)
	}

/**
 * A follows row's text below its title (B-563, Ruling 28): [line] is the facts in the desktop's order, one line that
 * may end in an ellipsis; [state] is what the row is for, each a line of its own drawn whole, never under it.
 */
data class FollowsRowText(val line: String, val state: List<String>)

private fun dotted(vararg parts: String?): String = parts.mapNotNull { it?.trim()?.ifBlank { null } }.joinToString(" · ")

/** A recorded release: artist · date · type (review M6, the desktop's row), then its state words and lb-bot's note. */
fun followsReleaseRowText(artist: String, date: String, type: String, words: String, note: String): FollowsRowText =
	FollowsRowText(dotted(artist, date, type), listOfNotNull(words.trim().ifBlank { null }, note.trim().ifBlank { null }))

/** A follow: types · last release, then "Adds by itself" or the server stop ([auto], null for neither). */
fun followsFollowRowText(types: String, last: String, auto: String?): FollowsRowText =
	FollowsRowText(dotted(types, last), listOfNotNull(auto?.trim()?.ifBlank { null }))

/** The status line under the title (contract copy). */
sealed interface FollowsStatus {
	data object None : FollowsStatus
	/** "Checked <relative time>." */
	data class Checked(val at: Double) : FollowsStatus
	/** "ListenBrainz did not answer at <time>. Nothing was added." */
	data class Failed(val at: Double) : FollowsStatus
}

fun followsStatus(answer: LbFollows): FollowsStatus {
	val failedAt = answer.lastErrorAt
	if (answer.lastError.isNotBlank() && failedAt != null) return FollowsStatus.Failed(failedAt)
	return answer.checkedAt?.let { FollowsStatus.Checked(it) } ?: FollowsStatus.None
}

/** A clock time for the failure line: "14:05" today, "2026-11-24 09:30" before ([zone] is the device's). */
fun followClockText(seconds: Double, now: Double, zone: TimeZone): String {
	fun at(s: Double) = Instant.fromEpochMilliseconds((s * 1000).toLong()).toLocalDateTime(zone)
	val t = at(seconds)
	val clock = "${t.hour.toString().padStart(2, '0')}:${t.minute.toString().padStart(2, '0')}"
	return if (t.date == at(now).date) clock else "${t.date} $clock"
}

/** A follow this visit unfollowed (kept to draw its row and to follow it again with what it had). */
data class GoneFollow(val follow: LbFollow, val index: Int = 0)

data class FollowShown(val follow: LbFollow, val gone: Boolean)

/**
 * The visit's order (keep your place, Ruling 14): the rows as first seen, newest first as lb-bot answers, and one
 * that arrives later goes to the end. A row unfollowed and followed again keeps its place, although lb-bot then
 * answers it first (a new `followedAt`). A pull keeps the visit.
 */
fun placeFollows(placed: List<String>, current: List<LbFollow>): List<String> {
	val known = placed.toSet()
	return placed + current.map { it.mbid }.filter { it !in known }.distinct()
}

/**
 * The page's rows in the visit's order ([placed]): the answer's, plus each row unfollowed on this visit kept where
 * it was, marked [FollowShown.gone] (it offers "Follow again"). A row neither in the answer nor unfollowed here
 * (unfollowed on another device) is not drawn.
 */
fun followsShown(current: List<LbFollow>, gone: Map<String, GoneFollow>, placed: List<String>): List<FollowShown> {
	// The first of a repeated MBID: a lazy list throws on a repeated key (review M7).
	val byMbid = LinkedHashMap<String, LbFollow>().apply { current.forEach { putIfAbsent(it.mbid, it) } }
	return placeFollows(placed, current).mapNotNull { mbid ->
		byMbid[mbid]?.let { FollowShown(it, gone = false) }
			?: gone[mbid]?.let { FollowShown(it.follow, gone = true) }
	}
}

/** What a follow's line says about adding by itself (Ruling 13: the server stop wins over the follow's switch). */
enum class FollowAutoWords { NONE, ADDS, STOPPED }

fun followAutoWords(auto: Boolean, autoAddOn: Boolean): FollowAutoWords = when {
	!auto -> FollowAutoWords.NONE
	autoAddOn -> FollowAutoWords.ADDS
	else -> FollowAutoWords.STOPPED
}

/** What the page is. */
sealed interface FollowsPage {
	/** A server without the routes (a saved back stack, or one that answered 404). */
	data object Older : FollowsPage
	data object Loading : FollowsPage
	/** No answer, and none read before. */
	data object Unavailable : FollowsPage
	data object Empty : FollowsPage
	data object Content : FollowsPage
}

fun followsPage(announced: Boolean, answer: LbFollows?, readFailed: Boolean, hasGone: Boolean): FollowsPage = when {
	!announced -> FollowsPage.Older
	answer == null -> if (readFailed) FollowsPage.Unavailable else FollowsPage.Loading
	answer.follows.isEmpty() && !hasGone -> FollowsPage.Empty
	else -> FollowsPage.Content
}

/** One release row as the page draws it. */
data class FollowsReleaseRow(val release: LbFollowRelease, val text: FollowReleaseText)

/** The Recent releases rows: lb-bot's order, one per release group (review M7), each in its words. */
fun followsReleaseRows(answer: LbFollows?, wishlist: Map<String, WishlistState>): List<FollowsReleaseRow> =
	answer?.releases.orEmpty().distinctBy { it.rgid }.map { FollowsReleaseRow(it, followReleaseWords(it, wishlist[it.rgid])) }

/**
 * One visit of the page (review M3): the rows' order ([placeFollows]) and the rows unfollowed here. When the answer
 * goes (an account switch drops it) the visit starts again, so the next account never sees the last one's rows.
 */
data class FollowsVisit(val placed: List<String> = emptyList(), val gone: Map<String, GoneFollow> = emptyMap()) {
	fun after(answer: LbFollows?): FollowsVisit =
		if (answer == null) FollowsVisit() else copy(placed = placeFollows(placed, answer.follows))
}
