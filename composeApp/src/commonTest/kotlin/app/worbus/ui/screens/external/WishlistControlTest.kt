package app.worbus.ui.screens.external

import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbWishlist
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.WishlistWrite
import app.worbus.domain.manager.lbWireJson
import app.worbus.domain.manager.LbWishlistWriteAnswer
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

/*
 * Non-admin asks (2026-11-15), Task A2: the album page's wishlist control, the same cases as Worbus for desktop's
 * `wishlistControl` (`album-page-state.harness.ts`), plus the review's rulings: with approval off an `asked` row
 * reads `wanted` (Ruling 16), a row with no state is an lb-bot from before asks and gets today's Remove (Ruling
 * 17), and an admin's ask or decline is labelled as one (lane D review finding 7).
 */
class WishlistControlTest {
	private fun row(state: String = "wanted", mine: Boolean = false, note: String = "") =
		LbWishlistItem(rgid = "rg-1", artist = "A", title = "T", state = state, mine = mine, note = note)

	private val asker = Who(admin = false, asksNeedApproval = true, downloadsOn = true)
	private val admin = Who(admin = true, asksNeedApproval = true, downloadsOn = true)

	private data class Who(val admin: Boolean, val asksNeedApproval: Boolean, val downloadsOn: Boolean)

	private fun control(item: LbWishlistItem?, who: Who) =
		wishlistControl(item, who.admin, who.asksNeedApproval, who.downloadsOn)

	@Test
	fun aNonAdminAsksAndSeesWhereTheAskStands() {
		assertEquals(WishlistControl(WishlistLabel.ASK, WishlistAction.ASK), control(null, asker))
		assertEquals(
			WishlistControl(WishlistLabel.ASKED, WishlistAction.WITHDRAW, WishlistSentence.ASKED),
			control(row("asked", mine = true), asker)
		)
		// Approved, or somebody else's wanted row: the server looks for it. Only their own can go.
		assertEquals(
			WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.WITHDRAW, WishlistSentence.WANTED),
			control(row(mine = true), asker)
		)
		// Review finding 8: somebody else's row is "On the wishlist", not "On your wishlist" (the desktop's words).
		assertEquals(
			WishlistControl(WishlistLabel.LISTED, null, WishlistSentence.WANTED),
			control(row(), asker)
		)
		assertEquals(
			WishlistControl(WishlistLabel.DECLINED, WishlistAction.WITHDRAW, null, "Already on vinyl"),
			control(row("declined", mine = true, note = "Already on vinyl"), asker)
		)
	}

	@Test
	fun downloadingOffAWantedRowIsSavedForLaterNeverLooking() {
		val off = asker.copy(downloadsOn = false)
		assertEquals(WishlistSentence.SAVED_OFF, control(row(), off).sentence)
		assertEquals(WishlistSentence.SAVED_OFF, control(row(mine = true), off).sentence)
		assertEquals(WishlistLabel.ASK, control(null, off).label)
		assertEquals(WishlistSentence.ASKED, control(row("asked", mine = true), off).sentence)
	}

	@Test
	fun anAdminAddsAndRemovesAndSeesAnAskAsOne() {
		for (who in listOf(admin, admin.copy(downloadsOn = false))) {
			assertEquals(WishlistControl(WishlistLabel.ADD, WishlistAction.ADD), control(null, who))
			assertEquals(WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.REMOVE), control(row(), who))
			assertEquals(
				WishlistControl(WishlistLabel.ASKED, WishlistAction.REMOVE, WishlistSentence.ADMIN_WAITING),
				control(row("asked"), who)
			)
			assertEquals(
				WishlistControl(WishlistLabel.DECLINED, WishlistAction.REMOVE, null, "no"),
				control(row("declined", note = "no"), who)
			)
		}
	}

	@Test
	fun approvalOffAnAskReadsAsWanted() {
		// Ruling 16: lb-bot sweeps such rows as wanted, so nothing says an admin decides.
		val plain = asker.copy(asksNeedApproval = false)
		assertEquals(WishlistControl(WishlistLabel.ADD, WishlistAction.ADD), control(null, plain))
		assertEquals(
			WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.WITHDRAW, WishlistSentence.WANTED),
			control(row("asked", mine = true), plain)
		)
		assertEquals(
			WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.REMOVE),
			control(row("asked"), admin.copy(asksNeedApproval = false))
		)
		// A declined row stays declined: the switch does not undo a decision.
		assertEquals(WishlistLabel.DECLINED, control(row("declined", mine = true), plain).label)
	}

	@Test
	fun anOldLbBotsRowKeepsTodaysRemoveForEveryone() {
		// Ruling 17: no state at all; the envelope said no switch either.
		val old = LbWishlistItem(rgid = "rg-1")
		for (who in listOf(asker.copy(asksNeedApproval = false), admin.copy(asksNeedApproval = false))) {
			assertEquals(WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.REMOVE), control(old, who))
			assertEquals(WishlistControl(WishlistLabel.ADD, WishlistAction.ADD), control(null, who))
		}
	}

	// --- a write's answer, as the page holds it -------------------------------------------------------

	private val before = AlbumWishlist(LbWishlist(wishlist = emptyList(), asksNeedApproval = true, asksWaiting = 20))

	@Test
	fun aRefusedAskLeavesTheControlAskingAndSaysLbBotsSentence() {
		val sentence = "You have 20 albums waiting for an admin. Withdraw one or wait for an answer."
		val after = albumWishlistAfter(before, WishlistWrite.Refused(409, "asks_limit", sentence))
		assertSame(before.read, after.read, "nothing was added")
		assertNull(after.entry("rg-1"))
		assertEquals(WishlistLabel.ASK, control(after.entry("rg-1"), asker).label)
		assertEquals(sentence, after.refusal?.message)
	}

	@Test
	fun aDoneAskTakesTheAnswerAndClearsTheRefusal() {
		val refused = albumWishlistAfter(before, WishlistWrite.Refused(409, "asks_limit", "x"))
		val answer = lbWireJson.decodeFromString(
			LbWishlistWriteAnswer.serializer(),
			"""{"ok":true,"added":true,"rgid":"rg-1","state":"asked","wishlist":[{"rgid":"rg-1","state":"asked","mine":true}]}"""
		)
		val after = albumWishlistAfter(refused, WishlistWrite.Done(answer))
		assertNull(after.refusal)
		assertEquals(WishlistLabel.ASKED, control(after.entry("rg-1"), asker).label)
		// A write that never got an answer changes nothing at all.
		assertSame(refused, albumWishlistAfter(refused, WishlistWrite.Failed(LbBotManager.LbError.Unreachable(""))))
	}

	/** Review finding 2: an add that got no answer keeps the control asking and says "try again" (a blank message). */
	@Test
	fun anAddWithNoAnswerSaysTryAgain() {
		val write = app.worbus.domain.manager.wishlistWriteOf(
			LbBotManager.LbResult.Failed(LbBotManager.LbError.Unreachable("timeout"))
		)
		val after = albumWishlistAfter(before, write)
		assertSame(before.read, after.read)
		assertEquals("", after.refusal?.message, "no words: the page says \"Couldn't change the wishlist just now. Try again.\"")
		assertEquals(WishlistLabel.ASK, control(after.entry("rg-1"), asker).label)
	}

	@Test
	fun theRequestBoxLineYieldsToTheControlsSentence() {
		val asked = control(row("asked", mine = true), asker)
		assertEquals(Support.ABSENT, Support.ADMIN_ONLY.besideWishlist(asked))
		assertEquals(Support.ABSENT, Support.DOWNLOADS_OFF.besideWishlist(asked))
		// No sentence (an admin's wanted row, nothing on the list): the box says what it says today.
		assertEquals(Support.ADMIN_ONLY, Support.ADMIN_ONLY.besideWishlist(control(null, asker)))
		assertEquals(Support.ADMIN_ONLY, Support.ADMIN_ONLY.besideWishlist(null))
		// An admin's box is never hidden by a line.
		assertEquals(Support.YES, Support.YES.besideWishlist(control(row("asked"), admin)))
	}
}
