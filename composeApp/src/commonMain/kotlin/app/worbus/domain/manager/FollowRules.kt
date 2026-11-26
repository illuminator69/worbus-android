package app.worbus.domain.manager

/*
 * Follow an artist (I-007): "followed" is this app's mark on a Fresh row, never a Fresh field (contract Ruling 2).
 * A row is followed when ANY of its credited artists is one the caller follows, so a collaboration shows under
 * "Artists you follow" (Ruling 6: lb-bot adds it by itself only when the followed artist is credited first).
 * Worbus for desktop's `renderer/features/lbbot/utils/follows.ts` is the twin.
 */

/** The followed MusicBrainz ids, lower-cased; empty for no answer. */
fun followedMbids(follows: LbFollows?): Set<String> =
	follows?.follows.orEmpty().mapNotNull { it.mbid.trim().lowercase().ifBlank { null } }.toSet()

/** Whether a Fresh row is by an artist the caller follows. */
fun isFollowed(row: LbFreshRelease, followed: Set<String>): Boolean =
	followed.isNotEmpty() && row.artistMbids.any { it.trim().lowercase() in followed }

/** Whether the caller follows [mbid]. */
fun isFollowing(mbid: String, followed: Set<String>): Boolean =
	mbid.isNotBlank() && mbid.trim().lowercase() in followed

/**
 * The follows are being read and none has answered: the hub names the routes, no answer is held and the last read
 * did not fail. A stored Following scope waits (no other scope's rows first), and the Follow control holds its
 * place. Not pending once a read failed with no earlier answer: then there is no control and the scope falls back.
 */
fun followsPendingOf(announced: Boolean, answer: LbFollows?, readFailed: Boolean): Boolean =
	announced && answer == null && !readFailed

const val ROUTE_FOLLOWS_GET = "GET /lb/follows"
const val ROUTE_FOLLOWS_SET = "POST /lb/follows"
const val ROUTE_FOLLOWS_REMOVE = "POST /lb/follows/remove"

/**
 * The hub NAMES all three follow routes and none answered as missing since the last advert. Strict, like
 * [clipRoutesAnnounced]: an empty advert is not "capable", since follows are newer than every hub that does
 * not advertise and the control would only 404. A hub with its lb-bot proxy off offers none.
 */
fun followRoutesAnnounced(routes: List<String>, proxyOff: Boolean, missing: Boolean): Boolean =
	!proxyOff && !missing &&
		ROUTE_FOLLOWS_GET in routes && ROUTE_FOLLOWS_SET in routes && ROUTE_FOLLOWS_REMOVE in routes

// --- the artist page's Follow control and the wishlist line (Task A3) ------------------------------------------

/** What the artist page's Follow control is. */
sealed interface FollowChipState {
	/** No control and no gap: an older server, no MusicBrainz id, lb-bot unavailable, or a failed read not renewed. */
	data object Hidden : FollowChipState

	/** A follows read is in flight with no fresh answer: the control's place is held so the hero does not move. */
	data object Reserved : FollowChipState

	/** "Follow" or "Following"; [follow] is the caller's follow of this artist when [following]. */
	data class Shown(val following: Boolean, val follow: LbFollow?) : FollowChipState
}

/**
 * The desktop's rule (`followControlSlot`, B-564): no control while lb-bot is unavailable ([available], the hub's
 * verdict), and none from an answer the last read failed to renew ([readFailed]: the follows may have changed, and
 * "Following" would be a claim lb-bot can no longer back). Its place is held only while a read is in flight
 * ([reading]) and there is no fresh answer; a re-read with a fresh answer held keeps the control as it is.
 */
fun followChipState(
	announced: Boolean,
	mbid: String,
	answer: LbFollows?,
	readFailed: Boolean,
	available: Boolean,
	reading: Boolean
): FollowChipState {
	if (!announced || mbid.isBlank() || !available) return FollowChipState.Hidden
	if (answer == null || readFailed) return if (reading) FollowChipState.Reserved else FollowChipState.Hidden
	val key = mbid.trim().lowercase()
	val follow = answer.follows.firstOrNull { it.mbid.trim().lowercase() == key }
	return FollowChipState.Shown(following = follow != null, follow = follow)
}

/** The sheet's line under "Add new albums by itself" (contract copy, by `autoMeans`), or the server stop. */
enum class FollowSwitchLine { ADD, ASK, LIST, STOPPED }

fun followSwitchLine(answer: LbFollows): FollowSwitchLine = when {
	!answer.autoAddOn -> FollowSwitchLine.STOPPED
	else -> when (answer.autoMeansOf) {
		FollowAutoMeans.ADD -> FollowSwitchLine.ADD
		FollowAutoMeans.ASK -> FollowSwitchLine.ASK
		FollowAutoMeans.LIST -> FollowSwitchLine.LIST
	}
}

/** [types] with [type] ticked or unticked, in the sheet's order; null when that would leave none (lb-bot's 400). */
fun toggledTypes(types: List<String>, type: String): List<String>? {
	val next = if (type in types) types - type else types + type
	return FOLLOW_TYPES.filter { it in next }.ifEmpty { null }
}

/** Why a follow put a wishlist row there: "Added by itself: you follow this artist." / "Added by itself for <addedBy>." */
sealed interface WishlistFollowLine {
	data object Mine : WishlistFollowLine
	data class For(val addedBy: String) : WishlistFollowLine
}

/**
 * Controller Ruling 16: lb-bot sends `viaFollow` per caller (true for the row's adder through a follow, or for an
 * admin). The line is "you follow" when no `addedBy` is named (a non-admin's answer names nobody) or it names [me],
 * "for <addedBy>" when it names another user. Not `mine`: that is true for an asker too, who may follow nobody.
 */
fun wishlistFollowLine(item: LbWishlistItem, me: String): WishlistFollowLine? {
	if (!item.viaFollow) return null
	val by = item.addedBy.trim()
	return if (by.isBlank() || by.equals(me.trim(), ignoreCase = true)) WishlistFollowLine.Mine
	else WishlistFollowLine.For(by)
}
