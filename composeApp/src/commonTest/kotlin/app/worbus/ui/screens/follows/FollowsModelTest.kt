package app.worbus.ui.screens.follows

import app.worbus.domain.manager.LbFollow
import app.worbus.domain.manager.LbFollowLast
import app.worbus.domain.manager.LbFollowRelease
import app.worbus.domain.manager.LbFollows
import app.worbus.domain.manager.WishlistState
import app.worbus.domain.manager.followsPendingOf
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/*
 * Follow an artist (I-007), Task A2: what the Following page draws, from the follows answer alone. The words are
 * the desktop's (`follows.ts`, lane D): one copy for both apps.
 */
class FollowsModelTest {
	private fun follow(mbid: String, name: String = mbid, types: List<String> = listOf("Album", "EP")) =
		LbFollow(mbid = mbid, name = name, types = types)

	private fun release(state: String, note: String = "") =
		LbFollowRelease(rgid = "rg", title = "T", artist = "A", releaseDate = "2026-11-20", state = state, note = note)

	@Test
	fun typesReadInTheSheetsOrder() {
		assertEquals(listOf(FollowTypeWord.ALBUMS, FollowTypeWord.EPS), followTypeWords(listOf("EP", "Album")))
		assertEquals(
			listOf(FollowTypeWord.ALBUMS, FollowTypeWord.EPS, FollowTypeWord.SINGLES),
			followTypeWords(listOf("Single", "Album", "EP", "Other"))
		)
		assertEquals(emptyList(), followTypeWords(emptyList()))
	}

	@Test
	fun theLastReleaseLine() {
		assertEquals(FollowLastLine.None, followLastLine(null))
		assertEquals(
			FollowLastLine.Coming("2026-12-01", "New"),
			followLastLine(LbFollowLast(rgid = "r", title = "New", releaseDate = "2026-12-01", state = "upcoming"))
		)
		assertEquals(
			FollowLastLine.Out("2026-11-01", "Old"),
			followLastLine(LbFollowLast(rgid = "r", title = "Old", releaseDate = "2026-11-01", state = "added"))
		)
	}

	@Test
	fun aReleasesWordsAndOnlyTheNotesTheContractShows() {
		assertEquals(FollowReleaseText(FollowReleaseWord.COMING), followReleaseWords(release("upcoming"), null))
		assertEquals(FollowReleaseText(FollowReleaseWord.OUT), followReleaseWords(release("out"), null))
		assertEquals(FollowReleaseText(FollowReleaseWord.OUT), followReleaseWords(release("brand-new"), null))
		// An added release's note is a code (already_on_list): never shown.
		assertEquals(FollowReleaseText(FollowReleaseWord.ON_WISHLIST), followReleaseWords(release("added", "already_on_list"), null))
		// A non-admin's automatic add is an ask (Ruling 1): its wishlist row says so.
		assertEquals(
			FollowReleaseText(FollowReleaseWord.ASKED_FOR),
			followReleaseWords(release("added"), WishlistState.ASKED)
		)
		assertEquals(FollowReleaseText(FollowReleaseWord.REMOVED), followReleaseWords(release("removed", "x"), null))
		assertEquals(
			FollowReleaseText(FollowReleaseWord.IN_LIBRARY, note = "Held already."),
			followReleaseWords(release("owned", "Held already."), null)
		)
		assertEquals(
			FollowReleaseText(FollowReleaseWord.WAITING, waiting = "Waiting for the next check."),
			followReleaseWords(release("waiting", "Waiting for the next check."), null)
		)
	}

	@Test
	fun aDeclinedRowSaysAnAdminDeclinedIt() {
		// B-565, controller Ruling 24: the watcher added it, an admin declined the row; "asked" keeps "Asked for".
		assertEquals(FollowReleaseText(FollowReleaseWord.DECLINED), followReleaseWords(release("added"), WishlistState.DECLINED))
		assertEquals(FollowReleaseText(FollowReleaseWord.ASKED_FOR), followReleaseWords(release("added"), WishlistState.ASKED))
		assertEquals(FollowReleaseText(FollowReleaseWord.ON_WISHLIST), followReleaseWords(release("added"), WishlistState.WANTED))
	}

	@Test
	fun aRowReadsAsOnTheDesktopWithItsStateOnItsOwnLine() {
		// B-563, Ruling 28: the desktop's order (artist · date · type), then the state words on their own line, so the
		// ellipsis on the facts never eats them; lb-bot's note is a line of its own too.
		assertEquals(
			FollowsRowText("Radiohead · 2026-11-20 · Album", listOf("Removed from the wishlist")),
			followsReleaseRowText("Radiohead", "2026-11-20", "Album", "Removed from the wishlist", note = "")
		)
		assertEquals(
			FollowsRowText("Radiohead · Album", listOf("In your library", "Held already.")),
			followsReleaseRowText("Radiohead", " ", "Album", "In your library", note = "Held already.")
		)
		// A follow: types · last release, then "Adds by itself" (or the server stop) on its own line.
		assertEquals(
			FollowsRowText("Albums and EPs · Out 2026-11-20: T", listOf("Adds by itself")),
			followsFollowRowText("Albums and EPs", "Out 2026-11-20: T", auto = "Adds by itself")
		)
		assertEquals(
			FollowsRowText("Albums and EPs · Nothing seen yet", emptyList()),
			followsFollowRowText("Albums and EPs", "Nothing seen yet", auto = null)
		)
	}

	@Test
	fun theStatusLineSaysAFailureFirst() {
		assertEquals(FollowsStatus.None, followsStatus(LbFollows()))
		assertEquals(FollowsStatus.Checked(100.0), followsStatus(LbFollows(checkedAt = 100.0)))
		assertEquals(
			FollowsStatus.Failed(200.0),
			followsStatus(LbFollows(checkedAt = 100.0, lastError = "timed out", lastErrorAt = 200.0))
		)
		// An error with no time is not put into words with a made-up time.
		assertEquals(FollowsStatus.Checked(100.0), followsStatus(LbFollows(checkedAt = 100.0, lastError = "x")))
	}

	@Test
	fun theClockIsTheTimeTodayAndTheDateBefore() {
		val utc = TimeZone.UTC
		// 2026-11-25 14:05 UTC
		val now = 1795615500.0
		assertEquals("14:05", followClockText(now, now, utc))
		assertEquals("2026-11-24 09:30", followClockText(1795512600.0, now, utc))
	}

	@Test
	fun anUnfollowedRowKeepsItsPlace() {
		val a = follow("a")
		val b = follow("b")
		val c = follow("c")
		val placed = placeFollows(emptyList(), listOf(a, b, c))
		// b was unfollowed: the answer no longer has it, the page still does, where it was.
		val shown = followsShown(listOf(a, c), mapOf("b" to GoneFollow(b)), placed)
		assertEquals(listOf("a" to false, "b" to true, "c" to false), shown.map { it.follow.mbid to it.gone })
		// A row unfollowed on another device (not here) is not drawn.
		assertEquals(listOf("a"), followsShown(listOf(a), emptyMap(), placed).map { it.follow.mbid })
	}

	@Test
	fun followingAgainKeepsTheRowsPlace() {
		// Ruling 14: lb-bot answers a re-follow first (a new followedAt); the page keeps it where it was.
		val a = follow("a")
		val b = follow("b")
		val c = follow("c")
		var placed = placeFollows(emptyList(), listOf(a, b, c))
		val answerAfter = listOf(b, a, c)
		placed = placeFollows(placed, answerAfter)
		val again = followsShown(answerAfter, mapOf("b" to GoneFollow(b)), placed)
		assertEquals(listOf("a" to false, "b" to false, "c" to false), again.map { it.follow.mbid to it.gone })
		// One followed elsewhere during the visit goes to the end.
		val d = follow("d")
		placed = placeFollows(placed, listOf(d, b, a, c))
		assertEquals(listOf("a", "b", "c", "d"), followsShown(listOf(d, b, a, c), emptyMap(), placed).map { it.follow.mbid })
	}

	@Test
	fun theServerStopIsSaidInsteadOfAddsByItself() {
		// Ruling 13.
		assertEquals(FollowAutoWords.ADDS, followAutoWords(auto = true, autoAddOn = true))
		assertEquals(FollowAutoWords.STOPPED, followAutoWords(auto = true, autoAddOn = false))
		assertEquals(FollowAutoWords.NONE, followAutoWords(auto = false, autoAddOn = false))
		assertEquals(FollowAutoWords.NONE, followAutoWords(auto = false, autoAddOn = true))
	}

	@Test
	fun theFollowsArePendingOnlyWhileAReadIsOut() {
		assertEquals(true, followsPendingOf(announced = true, answer = null, readFailed = false, reading = false))
		assertEquals(
			false, followsPendingOf(announced = true, answer = null, readFailed = true, reading = false),
			"a failed first read with no retry coming: no place held"
		)
		// Ruling 29: a failed first read waiting for its retry is still pending (the stored scope waits, as the desktop).
		assertEquals(true, followsPendingOf(announced = true, answer = null, readFailed = true, reading = true))
		assertEquals(false, followsPendingOf(announced = true, answer = LbFollows(), readFailed = false, reading = true))
		assertEquals(false, followsPendingOf(announced = false, answer = null, readFailed = false, reading = true), "an older server")
	}

	@Test
	fun thePagesStates() {
		assertEquals(FollowsPage.Older, followsPage(announced = false, answer = LbFollows(), readFailed = false, hasGone = false))
		assertEquals(FollowsPage.Loading, followsPage(announced = true, answer = null, readFailed = false, hasGone = false))
		assertEquals(FollowsPage.Unavailable, followsPage(announced = true, answer = null, readFailed = true, hasGone = false))
		assertEquals(FollowsPage.Empty, followsPage(announced = true, answer = LbFollows(), readFailed = false, hasGone = false))
		// The last follow unfollowed on this visit: the row stays, with Follow again, not the empty text.
		assertIs<FollowsPage.Content>(followsPage(announced = true, answer = LbFollows(), readFailed = false, hasGone = true))
		// A read that failed over an answer keeps the answer.
		val content = followsPage(
			announced = true, answer = LbFollows(follows = listOf(follow("a"))), readFailed = true, hasGone = false
		)
		assertIs<FollowsPage.Content>(content)
	}

	@Test
	fun theVisitStartsAgainWhenTheAnswerGoes() {
		// Review M3: an account switch drops the answer (null): the last account's unfollowed rows and order go too.
		val visit = FollowsVisit(placed = listOf("a", "b"), gone = mapOf("b" to GoneFollow(follow("b"))))
		assertEquals(FollowsVisit(), visit.after(null))
		val next = visit.after(LbFollows(follows = listOf(follow("c"), follow("a"))))
		assertEquals(listOf("a", "b", "c"), next.placed)
		assertEquals(setOf("b"), next.gone.keys)
	}

	@Test
	fun aRepeatedKeyIsDrawnOnce() {
		// Review M7: a lazy list throws on a repeated key; lb-bot's keys make one impossible today.
		val a = follow("a")
		assertEquals(listOf("a"), followsShown(listOf(a, a), emptyMap(), emptyList()).map { it.follow.mbid })
		val rows = followsReleaseRows(
			LbFollows(releases = listOf(release("out").copy(rgid = "x"), release("added").copy(rgid = "x"), release("out").copy(rgid = "y"))),
			emptyMap()
		)
		assertEquals(listOf("x", "y"), rows.map { it.release.rgid })
	}
}
