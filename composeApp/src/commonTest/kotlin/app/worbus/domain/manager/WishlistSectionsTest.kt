package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Non-admin asks (2026-11-15), Task A3: the wishlist page's sections, a row's actions and its line, the same rules
 * as lane S's `web/src/lib/wishlist.js` (its `wishlist.test.mjs` cases, mirrored) and Worbus for desktop's
 * `wishlist-copy.ts`; the desktop review's rulings (16: approval off, an ask reads wanted; 17: no state is an lb-bot
 * from before asks, today's Remove for everyone; 18: during a visit a row that arrives goes to the END of its
 * section and one removed elsewhere stays in place, dimmed, with no actions); and the `wishlistChanged` notice.
 */
class WishlistSectionsTest {
	private val now = 1_800_000_000.0
	private val day = 86_400.0

	private fun row(
		rgid: String,
		state: String = "wanted",
		mine: Boolean = false,
		askers: List<LbWishlistAsker> = emptyList(),
		decidedBy: String = "",
		decidedAt: Double = 0.0,
		note: String = ""
	) = LbWishlistItem(rgid = rgid, title = rgid, state = state, mine = mine, askers = askers,
		decidedBy = decidedBy, decidedAt = decidedAt, note = note)

	private val admin = listOf(
		row("w1", mine = true),
		row("a1", "asked", askers = listOf(LbWishlistAsker("bob", now - 3 * day), LbWishlistAsker("carol", now - day),
			LbWishlistAsker("dan", now - 60))),
		row("d1", "declined", askers = listOf(LbWishlistAsker("bob", now - 5 * day)), decidedBy = "ann",
			decidedAt = now - 2 * day, note = "Already on vinyl"),
		row("a2", "asked", askers = listOf(LbWishlistAsker("eve", now - 7200))),
		LbWishlistItem(rgid = "o1", title = "Old lb-bot")
	)
	private val bob = listOf(
		row("w1"),
		row("a1", "asked", mine = true),
		row("w2", mine = true),
		row("d1", "declined", mine = true, note = "Already on vinyl")
	)

	private fun ids(rows: List<LbWishlistItem>) = rows.map { it.rgid }

	@Test
	fun anAdminSeesTheAsksFirstThenTheListThenTheDeclined() {
		val s = wishlistSections(admin, admin = true, asksNeedApproval = true)
		assertEquals(listOf("a1", "a2"), ids(s.asked))
		assertEquals(listOf("w1", "o1"), ids(s.list), "a row with no state is a wanted one")
		assertEquals(listOf("d1"), ids(s.declined))
	}

	@Test
	fun aNonAdminSeesOneListTheirOwnFirst() {
		val s = wishlistSections(bob, admin = false, asksNeedApproval = true)
		assertEquals(listOf("a1", "w2", "d1", "w1"), ids(s.list))
		assertEquals(emptyList(), s.asked)
		assertEquals(emptyList(), s.declined)
	}

	@Test
	fun approvalOffAnAskIsOnTheList() {
		// Ruling 16: lb-bot sweeps a waiting ask as wanted while approval is off.
		val s = wishlistSections(admin, admin = true, asksNeedApproval = false)
		assertEquals(emptyList(), s.asked)
		assertEquals(listOf("w1", "a1", "a2", "o1"), ids(s.list))
		assertEquals(listOf("d1"), ids(s.declined), "a decline stays a decline")
	}

	@Test
	fun anAdminsActions() {
		val (w1, a1, d1, _, o1) = admin
		fun acts(r: LbWishlistItem, canDownload: Boolean, canDecide: Boolean = true, approval: Boolean = true) =
			wishlistRowActions(r, admin = true, canDownload = canDownload, canDecide = canDecide, asksNeedApproval = approval)
		val all = WishlistRowAction.entries
		val (approve, decline, find, remove, _) = all
		assertEquals(listOf(approve, decline, find, remove), acts(a1, true))
		assertEquals(listOf(approve, decline, remove), acts(a1, false))
		assertEquals(listOf(approve, remove), acts(d1, true))
		assertEquals(listOf(find, remove), acts(w1, true))
		assertEquals(listOf(remove), acts(w1, false))
		// A hub without the decide route: no Approve, no Decline.
		assertEquals(listOf(find, remove), acts(a1, true, canDecide = false))
		assertEquals(listOf(remove), acts(d1, true, canDecide = false))
		// Ruling 16: approval off, an ask is a wanted row.
		assertEquals(listOf(find, remove), acts(a1, true, approval = false))
		// An lb-bot from before asks: only what there always was.
		assertEquals(listOf(remove), acts(o1, false))
		assertEquals(listOf(find, remove), acts(o1, true))
	}

	@Test
	fun aNonAdminWithdrawsTheirOwnAndNothingElse() {
		val (w1, a1, w2, d1) = bob
		for (mine in listOf(a1, w2, d1)) {
			assertEquals(listOf(WishlistRowAction.WITHDRAW), wishlistRowActions(mine, false, false, true, true))
		}
		assertEquals(emptyList(), wishlistRowActions(w1, false, false, true, true))
		// Downloading is never a non-admin's: no Find sources whatever it says.
		assertEquals(listOf(WishlistRowAction.WITHDRAW), wishlistRowActions(a1, false, true, true, true))
		// Ruling 17: an lb-bot from before asks keeps today's Remove, for everyone.
		assertEquals(listOf(WishlistRowAction.REMOVE), wishlistRowActions(LbWishlistItem(rgid = "o1"), false, false, true, false))
	}

	@Test
	fun anAdminsLineNamesWhoAskedAndSinceWhen() {
		val (w1, a1, d1, a2, o1) = admin
		fun line(r: LbWishlistItem) = wishlistAskLine(r, admin = true, asksNeedApproval = true, downloadsOn = true)
		assertEquals(WishlistAskLine.AskedBy("bob", 2, now - 3 * day), line(a1))
		assertEquals(WishlistAskLine.AskedBy("eve", 0, now - 7200), line(a2))
		assertEquals(WishlistAskLine.DeclinedBy("ann", now - 2 * day), line(d1))
		assertNull(line(w1))
		assertNull(line(o1))
		assertEquals(WishlistAskLine.Asked, line(row("x", "asked")), "an ask with no asker on record still says it is one")
		assertEquals(WishlistAskLine.Declined, line(row("x", "declined")))
		// Ruling 16: approval off, no ask line.
		assertNull(wishlistAskLine(a1, admin = true, asksNeedApproval = false, downloadsOn = true))
	}

	@Test
	fun aNonAdminsLineIsTheContractsSentenceAndNeverAName() {
		val (w1, a1, w2, d1) = bob
		fun line(r: LbWishlistItem, on: Boolean = true) = wishlistAskLine(r, admin = false, asksNeedApproval = true, downloadsOn = on)
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.ASKED), line(a1))
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.WANTED), line(w2))
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.DECLINED), line(d1))
		assertNull(line(w1), "not theirs: nothing to say")
		assertNull(line(w2, on = false), "downloading off: the row's own line says it is saved for later")
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.ASKED), line(a1, on = false))
		// A non-admin's row that somehow carries names (it never should) still names nobody (lane D review note 8).
		val leaked = row("a9", "asked", mine = true, askers = listOf(LbWishlistAsker("carol", now)), decidedBy = "ann")
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.ASKED), line(leaked))
		assertEquals(WishlistAskLine.Own(WishlistOwnLine.DECLINED), line(row("d9", "declined", mine = true, decidedBy = "ann")))
	}

	@Test
	fun agoIsMinutesHoursOrDays() {
		assertEquals(WishlistAgo(WishlistAgoUnit.JUST_NOW, 0), wishlistAgo(now - 30, now))
		assertEquals(WishlistAgo(WishlistAgoUnit.MINUTES, 5), wishlistAgo(now - 300, now))
		assertEquals(WishlistAgo(WishlistAgoUnit.HOURS, 2), wishlistAgo(now - 7200, now))
		assertEquals(WishlistAgo(WishlistAgoUnit.DAYS, 3), wishlistAgo(now - 3 * day, now))
		assertEquals(WishlistAgo(WishlistAgoUnit.JUST_NOW, 0), wishlistAgo(now + 60, now), "a clock ahead is now")
	}

	// --- placement for one visit (Ruling 18) ---------------------------------------------------------

	@Test
	fun theFirstReadPlacesEveryRowInItsSection() {
		val p = placeWishlistRows(null, wishlistSections(admin, true, true))
		assertEquals(listOf("a1", "a2"), p.ids(WishlistSectionKey.ASKED))
		assertEquals(listOf("w1", "o1"), p.ids(WishlistSectionKey.LIST))
		assertEquals(listOf("d1"), p.ids(WishlistSectionKey.DECLINED))
	}

	@Test
	fun aRowThatArrivesGoesToTheEndAndNothingShownMoves() {
		val first = placeWishlistRows(null, wishlistSections(admin, true, true))
		// Another person asks on another device: lb-bot lists it first (newest), the page puts it last.
		val later = listOf(row("a3", "asked", askers = listOf(LbWishlistAsker("fay", now)))) + admin
		val next = placeWishlistRows(first, wishlistSections(later, true, true))
		assertEquals(listOf("a1", "a2", "a3"), next.ids(WishlistSectionKey.ASKED))
		// An approval elsewhere: the row stays where it was placed, in its state now.
		val approved = admin.map { if (it.rgid == "a1") it.copy(state = "wanted") else it }
		val again = placeWishlistRows(first, wishlistSections(approved, true, true))
		assertEquals(listOf("a1", "a2"), again.ids(WishlistSectionKey.ASKED))
		assertEquals(listOf("w1", "o1"), again.ids(WishlistSectionKey.LIST))
	}

	@Test
	fun aRowGoneElsewhereStaysDimmedAndOneThisPageTookOffSaysSo() {
		val first = placeWishlistRows(null, wishlistSections(admin, true, true))
		val withoutTwo = admin.filterNot { it.rgid == "a1" || it.rgid == "a2" }
		val next = placeWishlistRows(first, wishlistSections(withoutTwo, true, true))
		val byId = withoutTwo.associateBy { it.rgid }
		val shown = wishlistSectionRows(next, WishlistSectionKey.ASKED, byId, gone = mapOf("a2" to WishlistGone.REMOVED))
		assertEquals(2, shown.size, "nothing shown leaves its place")
		val stale = shown[0] as WishlistShownRow.Stale
		assertEquals("a1", stale.item.rgid, "removed on another device: the last row seen, dimmed")
		assertEquals(emptyList(), wishlistShownActions(shown[0], admin = true, canDownload = true, canDecide = true, asksNeedApproval = true))
		assertEquals(WishlistShownRow.Gone("a2", "a2", WishlistGone.REMOVED), shown[1])
		// A withdrawal that leaves the row (a wanted row someone else still wants) draws the row as it is now.
		val stays = wishlistSectionRows(next, WishlistSectionKey.LIST, byId, gone = mapOf("w1" to WishlistGone.WITHDRAWN))
		assertTrue(stays[0] is WishlistShownRow.Row)
	}

	@Test
	fun aRowTheVisitNeverSawIsNotDrawn() {
		val first = placeWishlistRows(null, wishlistSections(emptyList(), true, true))
		assertEquals(emptyList(), wishlistSectionRows(first, WishlistSectionKey.ASKED, emptyMap(), gone = mapOf("zz" to WishlistGone.REMOVED)))
	}

	// --- the notice ------------------------------------------------------------------------------------

	@Test
	fun aWishlistNoticeReReadsTheWishlistOnly() {
		assertTrue(libraryEventIsWishlistOnly(LbLibraryEvent(EVENT_WISHLIST_CHANGED)))
		assertFalse(libraryEventIsWishlistOnly(LbLibraryEvent(EVENT_PLACED, rgid = "r")))
		assertFalse(libraryEventIsWishlistOnly(LbLibraryEvent(EVENT_ARTIST_SCANNED, ndArtistId = "a")))
		// And it does not re-read the override lists either, which ride `library` frames otherwise.
		assertFalse(frameRereadsOverrideLists("library", EVENT_WISHLIST_CHANGED))
		assertTrue(frameRereadsOverrideLists("library", EVENT_PLACED))
		assertTrue(frameRereadsOverrideLists("index", null))
		assertTrue(frameRereadsOverrideLists("library"))
	}

	// ---- Gaps and clips (2026-11-17, Task A2) --------------------------------------------------------- //

	@Test
	fun aGapsAskSaysMissingTracksInEverySection() {
		val gaps = LbWishlistItem(rgid = "rg-g", title = "Drukqs", artist = "Aphex Twin", state = "asked", kind = WISHLIST_KIND_GAPS)
		val album = LbWishlistItem(rgid = "rg-a", title = "Syro", artist = "Aphex Twin", state = "asked")
		val sections = wishlistSections(listOf(gaps, album), admin = true, asksNeedApproval = true)
		assertEquals(listOf("rg-g", "rg-a"), sections.asked.map { it.rgid }, "a gaps ask is an ask like any other")
		assertTrue(wishlistRowSaysMissingTracks(sections.asked[0]), "the admin's Asked for says it")
		assertFalse(wishlistRowSaysMissingTracks(sections.asked[1]))
		val wanted = gaps.copy(state = "wanted", mine = true)
		assertTrue(wishlistRowSaysMissingTracks(wishlistSections(listOf(wanted), admin = false, asksNeedApproval = true).list.single()))
	}

	@Test
	fun aGapsRowOffersNoFindSources() {
		// Ruling 8: a gaps ask is filled through the gap fill; Find sources would search for the whole album.
		val gaps = LbWishlistItem(rgid = "rg-g", state = "asked", kind = WISHLIST_KIND_GAPS)
		assertEquals(
			listOf(WishlistRowAction.APPROVE, WishlistRowAction.DECLINE, WishlistRowAction.REMOVE),
			wishlistRowActions(gaps, admin = true, canDownload = true, canDecide = true, asksNeedApproval = true)
		)
		assertEquals(
			listOf(WishlistRowAction.REMOVE),
			wishlistRowActions(gaps.copy(state = "wanted"), admin = true, canDownload = true, canDecide = true, asksNeedApproval = true)
		)
		// An album row keeps it.
		assertTrue(WishlistRowAction.FIND in wishlistRowActions(gaps.copy(kind = WISHLIST_KIND_ALBUM), true, true, true, true))
	}
}
