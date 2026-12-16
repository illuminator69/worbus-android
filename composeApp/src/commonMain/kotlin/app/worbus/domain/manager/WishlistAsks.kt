package app.worbus.domain.manager

import kotlinx.serialization.Serializable

/*
 * Non-admin asks (2026-11-15, PLAN-multi-user-asks Task A1; PROTOCOL §15): a non-admin's wishlist add is an
 * ask that nothing downloads until an admin approves it. lb-bot decides who may do what (its route table);
 * these types only read what it answers. Names (`addedBy`, `askers`, `decidedBy`) are in an admin's answer
 * only: lb-bot leaves them out of anyone else's, and nothing here adds them.
 */

/** A wishlist row's state. Missing or unknown reads [WANTED] ([wishlistStateOf]). */
enum class WishlistState { WANTED, ASKED, DECLINED }

fun wishlistStateOf(raw: String): WishlistState = when (raw) {
	"asked" -> WishlistState.ASKED
	"declined" -> WishlistState.DECLINED
	else -> WishlistState.WANTED
}

/** One person's ask on a row, in an admin's answer only. */
@Serializable
data class LbWishlistAsker(val user: String = "", val askedAt: Double = 0.0)

/**
 * How many people other than [me] asked for a row, from the askers an admin's answer names (B-507): distinct names,
 * compared without case, the signed-in account out. Zero for an answer that names nobody.
 */
fun othersAsking(askers: List<LbWishlistAsker>, me: String): Int {
	val mine = me.trim().lowercase()
	return askers.map { it.user.trim().lowercase() }
		.filter { it.isNotEmpty() && (mine.isEmpty() || it != mine) }
		.toSet().size
}

/** A pending confirm of an admin's Remove that takes other people's asks along (B-507). */
data class RemoveAsk(val rgid: String, val title: String, val others: Int)

/**
 * The confirm an admin's Remove of [item] needs, or null when it goes at once: a non-admin's withdraw of their own
 * row, the admin's own ask, a row nobody else asked for, or one lb-bot names nobody on. [title] is what the dialog
 * calls the album.
 */
fun removeAskFor(item: LbWishlistItem?, reader: WishlistReader, withdraw: Boolean, title: String): RemoveAsk? {
	if (item == null || withdraw || !reader.admin) return null
	val others = othersAsking(item.askers, reader.account)
	return if (others > 0) RemoveAsk(item.rgid, title, others) else null
}

/**
 * The confirm [pending] as it stands now (B-507, review I-1): the dialog states the live count and a Remove never
 * runs on a stale ask. [item] is the row as the list holds it now, [reader] who reads it now, [pendingFor] who was
 * reading when the confirm was asked. Null means dismiss the dialog and remove nothing: the row is gone, nobody else
 * asks for it any more, or the account or role changed. Otherwise the ask carries the current count.
 */
fun liveRemoveAsk(pending: RemoveAsk, item: LbWishlistItem?, reader: WishlistReader, pendingFor: WishlistReader): RemoveAsk? {
	if (reader != pendingFor) return null
	if (item == null || item.rgid != pending.rgid) return null
	return removeAskFor(item, reader, withdraw = false, title = pending.title)
}

/**
 * The answer of `POST /lb/wishlist`, `/lb/wishlist/remove` and `/lb/wishlist/decide`. An add echoes the
 * whole envelope; remove and decide echo `wishlist` only, so every envelope key is nullable: absent is
 * "keep what was read" ([wishlistAfterWrite]), never "false".
 */
@Serializable
data class LbWishlistWriteAnswer(
	val ok: Boolean = false,
	val error: String = "",
	val added: Boolean = false,
	val removed: Boolean = false,
	val withdrawn: Boolean = false,
	/** Decide: false when the row was already in the state asked for (another admin got there first). */
	val changed: Boolean = false,
	val rgid: String = "",
	/** Add: the row's state after it (`asked` for a non-admin's ask while approval is on). */
	val state: String = "",
	/** Decide: the row as it is now (an admin's row). */
	val row: LbWishlistItem? = null,
	val wishlist: List<LbWishlistItem>? = null,
	val total: Int? = null,
	val intervalSeconds: Double? = null,
	val cooldownSeconds: Double? = null,
	val asksNeedApproval: Boolean? = null,
	val asksWaitingMax: Int? = null,
	val asksWaiting: Int? = null
)

/** What a wishlist write came to. */
sealed interface WishlistWrite {
	data class Done(val answer: LbWishlistWriteAnswer) : WishlistWrite

	/**
	 * lb-bot or the hub said no, with its `code` and its sentence: `asks_limit` (409), `not_yours` (403),
	 * `wishlist_decide_failed` (503), `not_found` (404 on decide), `bad_decision`, `wishlist_add_failed`, or the
	 * hub's `{"busy": true}` 503 with no code. Shown in lb-bot's words; nothing is written to the list.
	 */
	data class Refused(val status: Int, val code: String, val message: String) : WishlistWrite

	/**
	 * A refusal about who asks (its gate goes, silently: [LbRefusal]) or no hub at all. Everything else that got no
	 * answer (no network, the hub's 502 / 504, a bare 404 from a hub without the route) is a [Refused] with no words,
	 * said as "Couldn't change the wishlist just now. Try again." (fix round 1, review finding 2).
	 */
	data class Failed(val error: LbBotManager.LbError) : WishlistWrite
}

/** [WishlistWrite] from one write's result. An `ok: false` 200 with no list is lb-bot refusing in its words. */
fun wishlistWriteOf(result: LbBotManager.LbResult<LbWishlistWriteAnswer>): WishlistWrite = when (result) {
	is LbBotManager.LbResult.Ok ->
		if (result.value.ok || result.value.wishlist != null) WishlistWrite.Done(result.value)
		else WishlistWrite.Refused(200, "", result.value.error)
	is LbBotManager.LbResult.Failed -> when (val e = result.error) {
		is LbBotManager.LbError.Rejected -> WishlistWrite.Refused(e.status, e.code, e.message)
		is LbBotManager.LbError.AccessRefused, LbBotManager.LbError.NotConfigured -> WishlistWrite.Failed(e)
		else -> WishlistWrite.Refused(0, "", "")
	}
}

/**
 * The wishlist this device holds after [write]: the answer's list, with the envelope keys it carries and
 * [previous]'s where it carries none. A refusal or a failure leaves [previous] exactly as it was, so a
 * refused ask never paints the album "asked" (review finding 1 of lane D).
 */
fun wishlistAfterWrite(previous: LbWishlist?, write: WishlistWrite): LbWishlist? {
	val answer = (write as? WishlistWrite.Done)?.answer ?: return previous
	val list = answer.wishlist ?: return previous
	val base = previous ?: LbWishlist()
	return base.copy(
		wishlist = list,
		total = answer.total ?: list.size,
		intervalSeconds = answer.intervalSeconds ?: base.intervalSeconds,
		cooldownSeconds = answer.cooldownSeconds ?: base.cooldownSeconds,
		asksNeedApproval = answer.asksNeedApproval ?: base.asksNeedApproval,
		asksWaitingMax = answer.asksWaitingMax ?: base.asksWaitingMax,
		asksWaiting = answer.asksWaiting ?: base.asksWaiting
	)
}

enum class WishlistDecision(val wire: String) { APPROVE("approve"), DECLINE("decline") }

/**
 * Decide's own reading of a 404: with lb-bot's `not_found` the row is gone (another admin removed it), lb-bot's
 * refusal in its words; null for every other answer, which goes the general way (a bare 404 is a hub without the
 * route). The general reading turns every 404 into `RouteUnknown`, which said nothing (review finding 9).
 */
fun wishlistDecideFailureOf(status: Int, raw: String): LbBotManager.LbError.Rejected? {
	if (status != 404) return null
	val rejected = lbFailureOf(400, raw) as? LbBotManager.LbError.Rejected ?: return null
	return if (rejected.code == "not_found") rejected.copy(status = 404) else null
}

/** At most this many characters of a decline note (lb-bot cuts there too). */
const val WISHLIST_NOTE_MAX = 500

@Serializable
data class LbWishlistDecideRequest(val rgid: String, val decision: String, val note: String = "")

/** The decide body: the note trimmed, cut to [WISHLIST_NOTE_MAX], and left out when empty. */
fun wishlistDecideRequest(rgid: String, decision: WishlistDecision, note: String): LbWishlistDecideRequest =
	LbWishlistDecideRequest(rgid, decision.wire, note.trim().take(WISHLIST_NOTE_MAX))

const val ROUTE_WISHLIST_DECIDE = "POST /lb/wishlist/decide"

/** Who a wishlist answer was read for ([LbBotManager.wishlistReader]): lb-bot's answer depends on all three. */
data class WishlistReader(val admin: Boolean, val known: Boolean, val account: String)

// --- gaps asks (gaps and clips, 2026-11-17) -------------------------------------------------------------------

/** A wishlist row for the whole album: the default, and every row of an lb-bot from before gaps asks. */
const val WISHLIST_KIND_ALBUM = "album"

/** A wishlist row for an owned album's missing tracks, filled by the sweep through the auto gap fill. */
const val WISHLIST_KIND_GAPS = "gaps"

/**
 * `welcome.features`: the hub passes a wishlist add's `kind` through to lb-bot (Ruling 3). Without it the hub
 * drops the key, and a gaps ask would reach lb-bot as an album add: a whole-album download.
 */
const val HUB_FEATURE_WISHLIST_KIND = "wishlistKind"

/** The link is up and the hub at its other end listed [HUB_FEATURE_WISHLIST_KIND] (as `HubManager.hubOffers`). */
fun hubPassesWishlistKind(connected: Boolean, features: Set<String>): Boolean =
	connected && HUB_FEATURE_WISHLIST_KIND in features

/** lb-bot's 409 for a gaps add whose album is no longer incomplete (filled meanwhile, rescanned whole). */
const val WISHLIST_NO_GAPS = "no_gaps"

/** lb-bot's 409 for an album add whose album the library already holds in part: its gaps are what to ask for. */
const val WISHLIST_OWNED_IN_PART = "owned_in_part"

/**
 * lb-bot refused an add because what the library holds of the album is not what the page thought
 * ([WISHLIST_NO_GAPS], [WISHLIST_OWNED_IN_PART]): the page reads the gap (and the wishlist) again.
 */
fun wishlistRefusalRereadsGap(write: WishlistWrite): Boolean =
	write is WishlistWrite.Refused && write.status == 409 && write.code in setOf(WISHLIST_NO_GAPS, WISHLIST_OWNED_IN_PART)

@Serializable
internal data class LbWishlistAddRequest(
	val rgid: String,
	val artist: String,
	val title: String,
	/** Left out for an album add ([lbWireJson] encodes no defaults), so its body is what it always was. */
	val kind: String = WISHLIST_KIND_ALBUM
)

internal fun wishlistAddRequest(rgid: String, artist: String, title: String, kind: String = WISHLIST_KIND_ALBUM): LbWishlistAddRequest =
	LbWishlistAddRequest(rgid, artist, title, kind)

/**
 * Whether a swipe-dismiss callback may send a remove (B-602). The callback can arrive again while the row is
 * still dismissed (the answer kept the row and the box is sliding back): one remove per gesture, and none while
 * the row's own request is out.
 */
fun swipeMayFireRemove(busy: Boolean, firedThisGesture: Boolean): Boolean = !busy && !firedThisGesture
