package app.worbus.domain.manager

/*
 * Non-admin asks (2026-11-15, Task A3): the wishlist page's rules, pure. The same rules as lane S's lb-bot page
 * (`web/src/lib/wishlist.js`) and Worbus for desktop's `wishlist-copy.ts`, with the desktop review's rulings:
 * approval off, an ask reads wanted (16); no state is an lb-bot from before asks, today's Remove for everyone
 * (17); during a visit a row that arrives goes to the END of its section and one gone elsewhere stays in place,
 * dimmed, with no actions (18). Names (`askers`, `decidedBy`) are read only on an admin's line.
 */

/**
 * The state a row is shown in: lb-bot's, except that with approval off an `asked` row is swept as `wanted`
 * (lb-bot's S2 ruling) and reads so (Ruling 16). A decline stays a decline.
 */
fun wishlistShownState(item: LbWishlistItem, asksNeedApproval: Boolean): WishlistState =
	if (!asksNeedApproval && item.asksState == WishlistState.ASKED) WishlistState.WANTED else item.asksState

/** The page's three sections, each in the answer's order (newest first). */
data class WishlistSections(
	val asked: List<LbWishlistItem> = emptyList(),
	val list: List<LbWishlistItem> = emptyList(),
	val declined: List<LbWishlistItem> = emptyList()
) {
	fun of(key: WishlistSectionKey): List<LbWishlistItem> = when (key) {
		WishlistSectionKey.ASKED -> asked
		WishlistSectionKey.LIST -> list
		WishlistSectionKey.DECLINED -> declined
	}
}

/** In the order they stand on the page: an admin's "Asked for" first, the declined rows folded last. */
enum class WishlistSectionKey { ASKED, LIST, DECLINED }

/** An admin: the asks, the list, the declined rows. A non-admin: one list, their own rows first. */
fun wishlistSections(items: List<LbWishlistItem>, admin: Boolean, asksNeedApproval: Boolean): WishlistSections {
	if (!admin) return WishlistSections(list = items.filter { it.mine } + items.filterNot { it.mine })
	fun inState(state: WishlistState) = items.filter { wishlistShownState(it, asksNeedApproval) == state }
	return WishlistSections(
		asked = inState(WishlistState.ASKED),
		list = inState(WishlistState.WANTED),
		declined = inState(WishlistState.DECLINED)
	)
}

/** What can be done to a row, in this order (lane S's `rowActions`). */
enum class WishlistRowAction { APPROVE, DECLINE, FIND, REMOVE, WITHDRAW }

/**
 * A row's actions. An admin: Approve and Decline on an ask ([canDecide]: the hub carries the decide route),
 * Approve on a decline, Find sources where the server downloads ([canDownload]; on an ask it counts as approval),
 * Remove. A non-admin: Withdraw, on their own rows only. A row from an lb-bot before asks: today's (Remove, and an
 * admin's Find sources), for everyone (Ruling 17).
 */
fun wishlistRowActions(
	row: LbWishlistItem,
	admin: Boolean,
	canDownload: Boolean,
	canDecide: Boolean,
	asksNeedApproval: Boolean
): List<WishlistRowAction> {
	// Ruling 8 (gaps and clips): a gaps row is filled through the gap fill; Find sources would fetch the whole album.
	val find = if (admin && canDownload && !row.isGaps) listOf(WishlistRowAction.FIND) else emptyList()
	if (row.fromBeforeAsks) return find + WishlistRowAction.REMOVE
	if (!admin) return if (row.mine) listOf(WishlistRowAction.WITHDRAW) else emptyList()
	val decide = if (canDecide) listOf(WishlistRowAction.APPROVE, WishlistRowAction.DECLINE) else emptyList()
	return when (wishlistShownState(row, asksNeedApproval)) {
		WishlistState.ASKED -> decide + find + WishlistRowAction.REMOVE
		WishlistState.DECLINED -> decide.take(1) + WishlistRowAction.REMOVE
		WishlistState.WANTED -> find + WishlistRowAction.REMOVE
	}
}

/** A non-admin's own row's line: the contract's sentence. */
enum class WishlistOwnLine {
	/** "Asked. An admin of this server decides." */
	ASKED,

	/** "On the list. The server is looking for it." */
	WANTED,

	/** "Declined" (the admin's note goes on its own line). */
	DECLINED
}

/** The line under a row's artist that says where it stands. Only [AskedBy] and [DeclinedBy] carry a name. */
sealed interface WishlistAskLine {
	/** An admin's: "Asked by bob and 2 others, 3 days ago" (the oldest ask). */
	data class AskedBy(val first: String, val others: Int, val at: Double) : WishlistAskLine

	/** An ask with no asker on record. */
	data object Asked : WishlistAskLine

	/** An admin's: "Declined by ann, 2 days ago" ([at] 0: no time). */
	data class DeclinedBy(val who: String, val at: Double) : WishlistAskLine

	data object Declined : WishlistAskLine

	data class Own(val line: WishlistOwnLine) : WishlistAskLine
}

/**
 * The row's ask line, or null for none. A non-admin's says only the contract's sentence, for their own rows, and
 * never reads a name even if one arrived; with downloading off (the server's mode) their wanted row has none (its
 * own line says it is saved for later).
 */
fun wishlistAskLine(row: LbWishlistItem, admin: Boolean, asksNeedApproval: Boolean, downloadsOn: Boolean): WishlistAskLine? {
	if (row.fromBeforeAsks) return null
	val state = wishlistShownState(row, asksNeedApproval)
	if (admin) {
		return when (state) {
			WishlistState.ASKED -> row.askers.firstOrNull()
				?.let { WishlistAskLine.AskedBy(it.user, row.askers.size - 1, it.askedAt) }
				?: WishlistAskLine.Asked
			WishlistState.DECLINED -> row.decidedBy.takeIf { it.isNotBlank() }
				?.let { WishlistAskLine.DeclinedBy(it, row.decidedAt) }
				?: WishlistAskLine.Declined
			WishlistState.WANTED -> null
		}
	}
	if (!row.mine) return null
	return when (state) {
		WishlistState.ASKED -> WishlistAskLine.Own(WishlistOwnLine.ASKED)
		WishlistState.DECLINED -> WishlistAskLine.Own(WishlistOwnLine.DECLINED)
		WishlistState.WANTED -> if (downloadsOn) WishlistAskLine.Own(WishlistOwnLine.WANTED) else null
	}
}

enum class WishlistAgoUnit { JUST_NOW, MINUTES, HOURS, DAYS }

data class WishlistAgo(val unit: WishlistAgoUnit, val count: Int)

/** "just now", "5 minutes ago", "2 hours ago", "3 days ago"; both in seconds, lb-bot's [ts] against [now]. */
fun wishlistAgo(ts: Double, now: Double): WishlistAgo {
	val secs = maxOf(0.0, now - ts)
	return when {
		secs < 60 -> WishlistAgo(WishlistAgoUnit.JUST_NOW, 0)
		secs < 3_600 -> WishlistAgo(WishlistAgoUnit.MINUTES, kotlin.math.round(secs / 60).toInt())
		secs < 86_400 -> WishlistAgo(WishlistAgoUnit.HOURS, kotlin.math.round(secs / 3_600).toInt())
		else -> WishlistAgo(WishlistAgoUnit.DAYS, kotlin.math.round(secs / 86_400).toInt())
	}
}

// --- one visit's placement (Ruling 18) --------------------------------------------------------------------

/**
 * Where each row stands for this visit: its section and its place in it, fixed when the row is first seen, and
 * the last copy of every row seen (so a row gone elsewhere can still be drawn where it was).
 */
data class WishlistPlacement(
	val order: Map<WishlistSectionKey, List<String>> = emptyMap(),
	val lastSeen: Map<String, LbWishlistItem> = emptyMap()
) {
	fun ids(key: WishlistSectionKey): List<String> = order[key].orEmpty()
}

/** [placed] with [sections] read: every row already placed keeps its place; a new one goes to its section's end. */
fun placeWishlistRows(placed: WishlistPlacement?, sections: WishlistSections): WishlistPlacement {
	val known = placed?.order?.values?.flatten()?.toSet().orEmpty()
	val order = WishlistSectionKey.entries.associateWith { key ->
		placed?.ids(key).orEmpty() + sections.of(key).map { it.rgid }.filter { it !in known }.distinct()
	}
	val seen = WishlistSectionKey.entries.flatMap { sections.of(it) }.associateBy { it.rgid }
	return WishlistPlacement(order, placed?.lastSeen.orEmpty() + seen)
}

/** How this page took a row off the list, until the next visit. */
enum class WishlistGone { REMOVED, WITHDRAWN }

sealed interface WishlistShownRow {
	val rgid: String

	/** The row as lb-bot lists it now. */
	data class Row(val item: LbWishlistItem) : WishlistShownRow {
		override val rgid: String get() = item.rgid
	}

	/** Taken off by this page: a line saying so, in its place. */
	data class Gone(override val rgid: String, val title: String, val how: WishlistGone) : WishlistShownRow

	/** Gone some other way (another device, a landing): the last row seen, dimmed, with no actions. */
	data class Stale(val item: LbWishlistItem) : WishlistShownRow {
		override val rgid: String get() = item.rgid
	}
}

/** One section's rows as drawn, in their placed order. A row the visit never saw is not drawn. */
fun wishlistSectionRows(
	placement: WishlistPlacement,
	key: WishlistSectionKey,
	byId: Map<String, LbWishlistItem>,
	gone: Map<String, WishlistGone>
): List<WishlistShownRow> = placement.ids(key).mapNotNull { rgid ->
	val now = byId[rgid]
	val last = placement.lastSeen[rgid]
	when {
		now != null -> WishlistShownRow.Row(now)
		gone[rgid] != null -> WishlistShownRow.Gone(rgid, last?.title.orEmpty().ifBlank { rgid }, gone.getValue(rgid))
		last != null -> WishlistShownRow.Stale(last)
		else -> null
	}
}

/** What a drawn row offers: a live row its actions, a gone or stale one nothing. */
fun wishlistShownActions(
	shown: WishlistShownRow,
	admin: Boolean,
	canDownload: Boolean,
	canDecide: Boolean,
	asksNeedApproval: Boolean
): List<WishlistRowAction> = when (shown) {
	is WishlistShownRow.Row -> wishlistRowActions(shown.item, admin, canDownload, canDecide, asksNeedApproval)
	else -> emptyList()
}

// --- the notice ---------------------------------------------------------------------------------------------

/** lb-bot's notice that the wishlist changed (an add, a decision, a removal): it names nothing. */
const val EVENT_WISHLIST_CHANGED = "wishlistChanged"

/**
 * Whether a `library` frame is the wishlist notice, which re-reads the wishlist (and an admin's To fix counts)
 * and nothing else: it is not a library change (plan correction 2).
 */
fun libraryEventIsWishlistOnly(event: LbLibraryEvent): Boolean = event.event == EVENT_WISHLIST_CHANGED

/** Gaps and clips (2026-11-17): a gaps ask's row says "Missing tracks" where its state words go, in every section. */
fun wishlistRowSaysMissingTracks(row: LbWishlistItem): Boolean = row.isGaps
