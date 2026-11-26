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
		available: Boolean = true,
		reading: Boolean = false
	) = followChipState(announced, mbid, answer, available, reading)

	@Test
	fun theControlIsShownHeldOrAbsent() {
		assertEquals(FollowChipState.Hidden, chip(announced = false))
		assertEquals(FollowChipState.Hidden, chip(mbid = ""))
		// The read is out (or a failed first read waits for its retry): the place is held.
		assertEquals(FollowChipState.Reserved, chip(answer = null, reading = true))
		// The first read failed with no earlier answer and nothing is on its way: no control and no blank gap.
		assertEquals(FollowChipState.Hidden, chip(answer = null))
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
	fun lbBotKnownUnavailableHidesTheControlAsTheDesktopDoes() {
		// B-564, Ruling 27: lb-bot unavailable (the hub's verdict): no control, though an answer is held.
		assertEquals(FollowChipState.Hidden, chip(available = false))
		assertEquals(FollowChipState.Hidden, chip(available = false, answer = null, reading = true))
	}

	@Test
	fun aLaterFailedReadKeepsTheEarlierAnswer() {
		// Ruling 27: as the desktop's query, a failed read keeps the last good answer, and the control shows it.
		val store = FollowsStore()
		store.readEnded(store.ticket(), FollowsRead.Answer(answer))
		store.readEnded(store.ticket(), FollowsRead.Unavailable)
		assertEquals(answer, store.answer.value)
		assertEquals(FollowChipState.Shown(following = true, follow = answer.follows.single()), chip(answer = store.answer.value))
	}

	@Test
	fun aFailedFirstReadIsRetriedFiveTimesThenStops() {
		// Ruling 29: TanStack Query's backoff (min(1000 * 2^n, 30000) ms) for five attempts, 1, 2, 4, 8 and 16 s; after
		// the last the control hides until the next read trigger.
		assertEquals(5, FOLLOWS_RETRIES)
		assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L), (0 until FOLLOWS_RETRIES).map { followsRetryDelayMs(it) })
		assertEquals(30_000L, followsRetryDelayMs(40), "no overflow")
		assertEquals(true, followsRetryAfter(FollowsRead.Unavailable, answerHeld = false, available = true, retried = 0))
		assertEquals(true, followsRetryAfter(FollowsRead.Unavailable, answerHeld = false, available = true, retried = 4))
		assertEquals(false, followsRetryAfter(FollowsRead.Unavailable, answerHeld = false, available = true, retried = 5), "the cap")
		// Only a failed read with no answer held, while lb-bot is there.
		assertEquals(false, followsRetryAfter(FollowsRead.Unavailable, answerHeld = true, available = true, retried = 0))
		assertEquals(false, followsRetryAfter(FollowsRead.Unavailable, answerHeld = false, available = false, retried = 0))
		assertEquals(false, followsRetryAfter(FollowsRead.Older, answerHeld = false, available = true, retried = 0))
		assertEquals(false, followsRetryAfter(FollowsRead.Answer(answer), answerHeld = true, available = true, retried = 0))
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
