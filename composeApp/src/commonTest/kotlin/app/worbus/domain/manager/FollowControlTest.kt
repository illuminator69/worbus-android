package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Follow an artist (I-007), Task A3: the artist page's Follow control (shown, holding its place, or absent), the
 * sheet's switch line, the types it may send, and the wishlist's "Added by itself" line. The copy is the desktop's.
 */
class FollowControlTest {
	private val answer = LbFollows(
		follows = listOf(LbFollow(mbid = "aaaaaaaa-0000-0000-0000-000000000001", name = "A", types = listOf("Album")))
	)

	private val mbid = "AAAAAAAA-0000-0000-0000-000000000001"

	private fun chip(
		announced: Boolean = true,
		mbid: String = this.mbid,
		answer: LbFollows? = this.answer,
		readFailed: Boolean = false,
		available: Boolean = true,
		reading: Boolean = false
	) = followChipState(announced, mbid, answer, readFailed, available, reading)

	@Test
	fun theControlIsShownHeldOrAbsent() {
		assertEquals(FollowChipState.Hidden, chip(announced = false))
		assertEquals(FollowChipState.Hidden, chip(mbid = ""))
		// The read is out: the place is held, so the hero does not move when it lands.
		assertEquals(FollowChipState.Reserved, chip(answer = null, reading = true))
		// No answer and none on its way: no control and no blank gap.
		assertEquals(FollowChipState.Hidden, chip(answer = null))
		// The first read failed: no control and no blank gap (the desktop's review, point a).
		assertEquals(FollowChipState.Hidden, chip(answer = null, readFailed = true))
		val following = chip()
		assertEquals(FollowChipState.Shown(following = true, follow = answer.follows.single()), following)
		// A re-read with an answer held keeps the control as it is (the sheet re-reads when opened, B-564).
		assertEquals(following, chip(reading = true))
		assertEquals(
			FollowChipState.Shown(following = false, follow = null),
			chip(mbid = "bbbbbbbb-0000-0000-0000-000000000002")
		)
	}

	@Test
	fun lbBotDownOrAFailedReadHidesTheControlAsTheDesktopDoes() {
		// B-564: the desktop's rule. lb-bot unavailable: no control, though an answer is held, and no held place.
		assertEquals(FollowChipState.Hidden, chip(available = false))
		assertEquals(FollowChipState.Hidden, chip(available = false, answer = null, reading = true))
		// The last read failed and nothing fresher came: the old answer is not shown as if it were current.
		assertEquals(FollowChipState.Hidden, chip(readFailed = true))
		// A new read is out after the failure: the place is held for it.
		assertEquals(FollowChipState.Reserved, chip(readFailed = true, reading = true))
	}

	@Test
	fun theSwitchLineFollowsWhatAddingWouldDo() {
		assertEquals(FollowSwitchLine.ADD, followSwitchLine(LbFollows(autoMeans = "add")))
		assertEquals(FollowSwitchLine.ASK, followSwitchLine(LbFollows(autoMeans = "ask")))
		assertEquals(FollowSwitchLine.LIST, followSwitchLine(LbFollows(autoMeans = "list")))
		// The server stop: the switch is disabled and says so.
		assertEquals(FollowSwitchLine.STOPPED, followSwitchLine(LbFollows(autoMeans = "ask", autoAddOn = false)))
	}

	@Test
	fun theTypesNeverGoEmpty() {
		assertEquals(listOf("Album", "EP", "Single"), toggledTypes(listOf("Album", "EP"), "Single"))
		assertEquals(listOf("EP"), toggledTypes(listOf("Album", "EP"), "Album"))
		// The last one cannot be unticked (lb-bot answers 400 bad_types to an empty list).
		assertNull(toggledTypes(listOf("EP"), "EP"))
		assertEquals(listOf("Album", "Single"), toggledTypes(listOf("Single"), "Album"), "kept in the sheet's order")
	}

	@Test
	fun theWishlistSaysWhyAFollowAddedARow() {
		// Ruling 16: lb-bot sends viaFollow per caller (the adder through a follow, or an admin); the line is "you follow"
		// with no addedBy or addedBy being me, "for <addedBy>" when another user's follow added it.
		val own = LbWishlistItem(rgid = "r", viaFollow = true, mine = true)
		assertEquals(WishlistFollowLine.Mine, wishlistFollowLine(own, me = "bob"))
		assertEquals(WishlistFollowLine.Mine, wishlistFollowLine(own.copy(addedBy = "bob"), me = "bob"))
		assertEquals(WishlistFollowLine.Mine, wishlistFollowLine(own.copy(addedBy = "Bob"), me = "bob"), "names are the same user whatever the case")
		assertEquals(
			WishlistFollowLine.For("bob"),
			wishlistFollowLine(LbWishlistItem(rgid = "r", viaFollow = true, mine = false, addedBy = "bob"), me = "ann")
		)
		// carol asked for the album bob's follow added: `mine` is hers too, but the follow is bob's.
		assertEquals(
			WishlistFollowLine.For("bob"),
			wishlistFollowLine(LbWishlistItem(rgid = "r", viaFollow = true, mine = true, addedBy = "bob"), me = "carol")
		)
		assertNull(wishlistFollowLine(LbWishlistItem(rgid = "r", viaFollow = false, mine = true), me = "bob"))
	}

	@Test
	fun theAlbumPagesControlCarriesTheLine() {
		val row = LbWishlistItem(rgid = "r", state = "wanted", mine = true, viaFollow = true)
		val control = app.worbus.ui.screens.external.wishlistControl(row, admin = false, asksNeedApproval = true, downloadsOn = true, me = "bob")
		assertEquals(WishlistFollowLine.Mine, control.followLine)
		assertNull(app.worbus.ui.screens.external.wishlistControl(null, admin = false, asksNeedApproval = true, downloadsOn = true).followLine)
	}
}
