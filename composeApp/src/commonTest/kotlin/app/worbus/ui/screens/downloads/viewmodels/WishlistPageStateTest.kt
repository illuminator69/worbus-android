package app.worbus.ui.screens.downloads.viewmodels

import app.worbus.domain.manager.LbWishlist
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.WishlistGone
import app.worbus.domain.manager.WishlistReader
import app.worbus.domain.manager.WishlistSectionKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Non-admin asks, fix round 1 (lane A review findings 1, 5, 9, 12): how the Wishlist page takes one read of lb-bot's
 * list (`adoptWishlistRead`, pure). A pull keeps the rows on screen until lb-bot answers and then places them afresh;
 * a failed first read is an error, not an empty list; the rows are sorted once per state.
 */
class WishlistPageStateTest {
	private val admin = WishlistReader(admin = true, known = true, account = "ann")

	private fun row(rgid: String, addedAt: Double, state: String = "wanted") =
		LbWishlistItem(rgid = rgid, title = rgid, addedAt = addedAt, state = state)

	private fun read(vararg rows: LbWishlistItem) = LbWishlist(wishlist = rows.toList(), asksNeedApproval = true)

	private val first = adoptWishlistRead(WishlistUi(), read(row("w1", 2.0), row("w2", 1.0)), admin, newVisit = false)

	@Test
	fun theRowsAreSortedOnceNewestFirst() {
		val held = adoptWishlistRead(WishlistUi(), read(row("old", 1.0), row("new", 3.0), row("mid", 2.0)), admin, false)
		assertEquals(listOf("new", "mid", "old"), held.items.map { it.rgid })
		assertFalse(held.loading)
		assertFalse(held.readFailed)
	}

	@Test
	fun aReadDuringAVisitAppendsAndAPullPlacesAfresh() {
		val marked = first.copy(gone = mapOf("w9" to WishlistGone.REMOVED), notice = WishlistNotice.Refused("x"))
		val later = read(row("w3", 9.0), row("w1", 2.0), row("w2", 1.0))
		val visit = adoptWishlistRead(marked, later, admin, newVisit = false)
		assertEquals(listOf("w1", "w2", "w3"), visit.placement?.ids(WishlistSectionKey.LIST), "an arrival goes to the end")
		assertEquals(mapOf("w9" to WishlistGone.REMOVED), visit.gone)
		// A pull is a new visit: the rows take the answer's order and the page's marks go.
		val pulled = adoptWishlistRead(marked, later, admin, newVisit = true)
		assertEquals(listOf("w3", "w1", "w2"), pulled.placement?.ids(WishlistSectionKey.LIST))
		assertEquals(emptyMap(), pulled.gone)
	}

	@Test
	fun anAnsweredReadClearsTheLastRefusal() {
		val refused = first.copy(notice = WishlistNotice.Refused("You have 20 albums waiting for an admin."))
		assertNull(adoptWishlistRead(refused, read(row("w1", 2.0)), admin, false).notice)
	}

	@Test
	fun aReadThatFailsKeepsWhatIsShownAndSaysSo() {
		// A pull that fails: the rows stay, placed as they were.
		val pulling = first.copy(loading = true)
		val failed = adoptWishlistRead(pulling, null, admin, newVisit = true)
		assertEquals(first.placement, failed.placement)
		assertEquals(first.items, failed.items)
		assertFalse(failed.loading)
		assertTrue(failed.readFailed)
		// A first read that fails: nothing placed, and the page can tell it from an empty list.
		val never = adoptWishlistRead(WishlistUi(), null, admin, newVisit = false)
		assertNull(never.placement)
		assertTrue(never.readFailed)
		val empty = adoptWishlistRead(WishlistUi(), read(), admin, newVisit = false)
		assertNotNull(empty.placement)
		assertFalse(empty.readFailed)
	}
}
