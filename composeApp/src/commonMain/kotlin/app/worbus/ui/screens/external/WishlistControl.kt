package app.worbus.ui.screens.external

import app.worbus.domain.manager.WishlistFollowLine
import app.worbus.domain.manager.wishlistFollowLine
import app.worbus.domain.manager.LbWishlist
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.WishlistState
import app.worbus.domain.manager.WishlistWrite
import app.worbus.domain.manager.wishlistAfterWrite
import app.worbus.domain.manager.wishlistShownState

/*
 * Non-admin asks (2026-11-15, Task A2): the album page's wishlist control, pure, with the same cases as Worbus
 * for desktop's `wishlistControl` (`album-page-state.ts`). A non-admin's add is an ask while lb-bot's approval is
 * on, and they can withdraw only their own row (B-441). Rulings from the desktop review, both apps alike:
 * approval off, an `asked` row reads `wanted` (16); a row with no state is an lb-bot from before asks and keeps
 * today's Remove for everyone (17); an admin sees an ask or a decline labelled as one (finding 7).
 */

/** The capsule's words. */
enum class WishlistLabel {
	/** "Wishlist": an admin, approval off, or an older lb-bot, with no row. */
	ADD,

	/** "Ask for this album". */
	ASK,

	/** "On your wishlist". */
	ON_WISHLIST,

	/** "On the wishlist": a non-admin's view of a row that is not theirs (review finding 8, the desktop's words). */
	LISTED,

	/** "Asked". */
	ASKED,

	/** "Declined". */
	DECLINED
}

/** What the control does. ADD, ASK and REMOVE are the capsule's tap; WITHDRAW is a button of its own. */
enum class WishlistAction { ADD, ASK, REMOVE, WITHDRAW }

/** The one line under the control. */
enum class WishlistSentence {
	/** "Asked. An admin of this server decides." */
	ASKED,

	/** "On the list. The server is looking for it." */
	WANTED,

	/** "Saved for when your server can get albums" (downloading off: nothing looks for it). */
	SAVED_OFF,

	/** An admin's ask: "Waiting for an admin to approve or decline." */
	ADMIN_WAITING
}

data class WishlistControl(
	val label: WishlistLabel,
	val action: WishlistAction? = null,
	val sentence: WishlistSentence? = null,
	/** An admin's decline note, verbatim ("" when there is none). */
	val note: String = "",
	/** Follow an artist: lb-bot's watcher made the row ("Added by itself…"), or null. */
	val followLine: WishlistFollowLine? = null
) {
	/** The capsule acts (add, ask, or today's remove); otherwise it shows the state. */
	val capsuleActs: Boolean get() = action != null && action != WishlistAction.WITHDRAW
}

/**
 * The control for [item] (this album's wishlist row, or null), for this user. [downloadsOn] is the SERVER's
 * mode (not folded by role): with it off nothing looks for a wanted row, so it is "saved for later".
 */
fun wishlistControl(
	item: LbWishlistItem?,
	admin: Boolean,
	asksNeedApproval: Boolean,
	downloadsOn: Boolean,
	/** The signed-in account's name, for whose follow added the row (Ruling 16). */
	me: String = ""
): WishlistControl =
	controlFor(item, admin, asksNeedApproval, downloadsOn).copy(followLine = item?.let { wishlistFollowLine(it, me) })

private fun controlFor(
	item: LbWishlistItem?,
	admin: Boolean,
	asksNeedApproval: Boolean,
	downloadsOn: Boolean
): WishlistControl {
	val asks = !admin && asksNeedApproval
	if (item == null) {
		return if (asks) WishlistControl(WishlistLabel.ASK, WishlistAction.ASK)
		else WishlistControl(WishlistLabel.ADD, WishlistAction.ADD)
	}
	// Ruling 17: an lb-bot from before asks. Today's control: on the wishlist, a tap takes it off.
	if (item.fromBeforeAsks) return WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.REMOVE)
	val state = wishlistShownState(item, asksNeedApproval)
	if (admin) {
		return when (state) {
			WishlistState.ASKED -> WishlistControl(WishlistLabel.ASKED, WishlistAction.REMOVE, WishlistSentence.ADMIN_WAITING)
			WishlistState.DECLINED -> WishlistControl(WishlistLabel.DECLINED, WishlistAction.REMOVE, note = item.note)
			WishlistState.WANTED -> WishlistControl(WishlistLabel.ON_WISHLIST, WishlistAction.REMOVE)
		}
	}
	val own = if (item.mine) WishlistAction.WITHDRAW else null
	return when (state) {
		WishlistState.ASKED -> WishlistControl(WishlistLabel.ASKED, own, WishlistSentence.ASKED)
		WishlistState.DECLINED -> WishlistControl(WishlistLabel.DECLINED, own, note = if (item.mine) item.note else "")
		WishlistState.WANTED -> WishlistControl(
			if (item.mine) WishlistLabel.ON_WISHLIST else WishlistLabel.LISTED,
			own,
			if (downloadsOn) WishlistSentence.WANTED else WishlistSentence.SAVED_OFF
		)
	}
}

/**
 * The album page's wishlist: the last envelope read (or written back), and lb-bot's last refusal of a write
 * from this page, said under the control until the next write that goes through.
 */
data class AlbumWishlist(val read: LbWishlist? = null, val refusal: WishlistWrite.Refused? = null) {
	fun entry(rgid: String): LbWishlistItem? = read?.wishlist?.firstOrNull { it.rgid == rgid }
}

/**
 * The page's wishlist after [write]. A refusal changes nothing but the sentence it brings (an `asks_limit`
 * refusal leaves the control "Ask for this album"); a failure with no answer changes nothing at all.
 */
fun albumWishlistAfter(previous: AlbumWishlist, write: WishlistWrite): AlbumWishlist = when (write) {
	is WishlistWrite.Done -> AlbumWishlist(wishlistAfterWrite(previous.read, write), null)
	is WishlistWrite.Refused -> previous.copy(refusal = write)
	is WishlistWrite.Failed -> previous
}

/**
 * The request box's support beside the wishlist control. A server that cannot get albums says so in the box
 * ("This server isn't set up to get albums."); once the control has a sentence of its own ("Asked. An admin of
 * this server decides."), that one line says it, as the desktop's album page does, so the box is not drawn. (A
 * non-admin's box on a server that can is not drawn at all since 2026-11-17: the request box returns early.)
 */
fun Support.besideWishlist(control: WishlistControl?): Support =
	if (control?.sentence != null && (this == Support.ADMIN_ONLY || this == Support.DOWNLOADS_OFF)) Support.ABSENT
	else this
