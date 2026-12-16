package app.worbus.ui.screens.downloads.viewmodels

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import app.worbus.domain.manager.LbAccess
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbWishlist
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.LbWishlistWriteAnswer
import app.worbus.domain.manager.RemoveAsk
import app.worbus.domain.manager.WishlistDecision
import app.worbus.domain.manager.WishlistGone
import app.worbus.domain.manager.WishlistPlacement
import app.worbus.domain.manager.WishlistReader
import app.worbus.domain.manager.WishlistWrite
import app.worbus.domain.manager.placeWishlistRows
import app.worbus.domain.manager.liveRemoveAsk
import app.worbus.domain.manager.removeAskFor
import app.worbus.domain.manager.wishlistAfterWrite
import app.worbus.domain.manager.wishlistSections

/** Something the page says once, above the list, until the next action. */
sealed interface WishlistNotice {
	/** lb-bot refused a write, in its words ("" for none: the page says "try again"). */
	data class Refused(val message: String) : WishlistNotice

	/** A decision that changed nothing: another admin got there first. */
	data class AlreadyDecided(val title: String) : WishlistNotice
}

data class WishlistUi(
	val loading: Boolean = true,
	/** False when lb-bot is absent or the hub does not carry the route. */
	val supported: Boolean = true,
	/** NB2: not supported because the hub calls lb-bot too old for this user (R26). */
	val tooOld: Boolean = false,
	/** lb-bot's last answer (rows, the approval switch, the numbers), or null before the first. */
	val read: LbWishlist? = null,
	/** Who it was read for: the sections and every line are this reader's. */
	val reader: WishlistReader? = null,
	/** Ruling 18: where each row stands for this visit. */
	val placement: WishlistPlacement? = null,
	/** Rows this page took off, until the next visit. */
	val gone: Map<String, WishlistGone> = emptyMap(),
	val notice: WishlistNotice? = null,
	/** Rows with a write in flight: their actions wait. */
	val busy: Set<String> = emptySet(),
	/** The admin's folded "Declined" section is open. */
	val declinedOpen: Boolean = false,
	/** The rows, newest first: sorted once, when [read] is adopted ([adoptWishlistRead]). */
	val items: List<LbWishlistItem> = emptyList(),
	/** The last read got no answer: with nothing placed yet the page says so, with a Retry (review finding 5). */
	val readFailed: Boolean = false,
	/** B-507: an admin's Remove waiting for a yes, because other people asked for the album. */
	val confirmRemove: RemoveAsk? = null
) {
	val asksNeedApproval: Boolean get() = read?.asksNeedApproval == true
}

/**
 * The page after one read of lb-bot's list for [reader] (fix round 1). [read] null is a read that got no answer:
 * whatever is shown stays, placed as it was, and [WishlistUi.readFailed] says so. An answer is placed for the visit
 * (Ruling 18; [newVisit], a pull, places it afresh and forgets what this page took off), its rows sorted once, and
 * the last refusal goes: it was about the list before this answer.
 */
internal fun adoptWishlistRead(held: WishlistUi, read: LbWishlist?, reader: WishlistReader, newVisit: Boolean): WishlistUi {
	if (read == null) return held.copy(loading = false, readFailed = true, reader = held.reader ?: reader)
	val items = read.wishlist.sortedByDescending { it.addedAt }
	val sections = wishlistSections(items, reader.admin, read.asksNeedApproval)
	return held.copy(
		loading = false,
		supported = true,
		readFailed = false,
		read = read,
		items = items,
		reader = reader,
		placement = placeWishlistRows(if (newVisit) null else held.placement, sections),
		gone = if (newVisit) emptyMap() else held.gone,
		notice = null
	)
}

/**
 * The wishlist: releases nobody was sharing, which lb-bot keeps looking for, and (non-admin asks) the albums
 * non-admins asked for, which an admin approves or declines.
 *
 * Entirely lb-bot-owned: there is no local copy and no optimistic write. A write adopts the list lb-bot hands
 * back ([wishlistAfterWrite]); a refusal leaves it exactly as it was and says lb-bot's sentence. The answer depends
 * on who asks, so it is dropped when the account or the role changes, and a read that left for another reader is
 * not shown ([LbBotManager.wishlistReadKey]). Re-read on lb-bot's `wishlistChanged` notice and on a landing.
 */
class WishlistViewModel(
	private val lbBotManager: LbBotManager
) : ViewModel() {
	private val _state = MutableStateFlow(WishlistUi())
	val state = _state.asStateFlow()

	private var loadJob: Job? = null

	@Volatile
	private var again = false

	init {
		load()
		// A landed fill is what empties this list (the `library` frame); an ask, a decision or a withdrawal on
		// any device is lb-bot's `wishlistChanged` notice. Either re-reads, keeping this visit's places.
		viewModelScope.launch {
			merge(lbBotManager.libraryRevision.drop(1), lbBotManager.wishlistRevision.drop(1)).collect { load() }
		}
		// Another account or role: nothing of the last one's answer is kept (it can hold others' names and notes).
		viewModelScope.launch {
			lbBotManager.wishlistReader.drop(1).distinctUntilChanged().collect {
				_state.value = WishlistUi()
				load(newVisit = true)
			}
		}
	}

	/**
	 * Read the list again; the returned job ends with the read, which is when a pull-to-refresh does. A read asked
	 * while one is out runs once after it. [newVisit] (a pull) places the rows afresh and forgets what this page took off.
	 */
	fun load(newVisit: Boolean = false): Job {
		// Review finding 1: a pull keeps the rows on screen until lb-bot answers, then places them afresh.
		if (newVisit) placeAfresh = true
		loadJob?.takeIf { it.isActive }?.let {
			again = true
			return it
		}
		return viewModelScope.launch {
			do {
				again = false
				_state.update { it.copy(loading = true) }
				val up = lbBotManager.ensureAvailability() && lbBotManager.supportsWishlist
				if (!up) {
					_state.value = WishlistUi(
						loading = false,
						supported = false,
						tooOld = lbBotManager.lbAccess.value == LbAccess.TOO_OLD
					)
					continue
				}
				val key = lbBotManager.wishlistReadKey()
				val read = lbBotManager.wishlistRead()
				// Read for someone else (the account or the role moved while it was out): not shown, read again.
				if (lbBotManager.wishlistReadKey() != key) {
					again = true
					continue
				}
				val fresh = placeAfresh
				_state.update { held -> adoptWishlistRead(held, read, key.first, fresh) }
				if (read != null) placeAfresh = false
			} while (again)
		}.also { loadJob = it }
	}

	/** A pull (or a reader change) asked for the rows to be placed afresh by the next answered read. */
	@Volatile
	private var placeAfresh = false

	/** Remove (an admin, or an older lb-bot) or withdraw (a non-admin's own row). */
	fun remove(rgid: String, withdraw: Boolean = false) {
		write(rgid, { lbBotManager.wishlistRemove(rgid) }) { held, answer ->
			if (answer.wishlist?.none { it.rgid == rgid } == true) {
				held.copy(gone = held.gone + (rgid to if (withdraw) WishlistGone.WITHDRAWN else WishlistGone.REMOVED))
			} else held
		}
	}

	/**
	 * A row's Remove or Withdraw as the page offers it (the swipe, the sheet, the album's own button): an admin's
	 * Remove of an album other people asked for waits for a yes ([confirmRemove] shows the question, B-507); any other
	 * goes at once.
	 */
	fun requestRemove(item: LbWishlistItem, withdraw: Boolean = false) {
		val state = _state.value
		val reader = state.reader ?: return remove(item.rgid, withdraw)
		val ask = removeAskFor(item, reader, withdraw, item.title.ifBlank { item.rgid })
		if (ask == null) remove(item.rgid, withdraw)
		else {
			pendingReader = reader
			_state.update { it.copy(confirmRemove = ask) }
		}
	}

	/** Who was reading when the question was asked (the question dies with that account or role). */
	private var pendingReader: WishlistReader? = null

	/**
	 * The question as the list holds it now (B-507, review I-1): the live count, or null when it no longer applies
	 * (the row is gone, nobody else asks, another account). The screen shows this, never the frozen ask.
	 */
	fun liveConfirm(ui: WishlistUi): RemoveAsk? {
		val pending = ui.confirmRemove ?: return null
		val reader = ui.reader ?: return null
		val was = pendingReader ?: return null
		return liveRemoveAsk(pending, ui.items.firstOrNull { it.rgid == pending.rgid }, reader, was)
	}

	/** The yes: the Remove the question interrupted, unless the list moved under it (then it only closes). */
	fun confirmRemove() {
		val ui = _state.value
		val pending = ui.confirmRemove ?: return
		val live = liveConfirm(ui)
		_state.update { it.copy(confirmRemove = null) }
		if (live != null) remove(pending.rgid)
	}

	/** Cancel (or Back, or a tap outside): nothing changes. */
	fun dismissRemove() {
		_state.update { it.copy(confirmRemove = null) }
	}

	/** An admin approves or declines an ask ([note]: a decline's, optional). */
	fun decide(item: LbWishlistItem, decision: WishlistDecision, note: String = "") {
		write(item.rgid, { lbBotManager.wishlistDecide(item.rgid, decision, note) }) { held, answer ->
			if (answer.changed) held
			else held.copy(notice = WishlistNotice.AlreadyDecided(item.title.ifBlank { item.rgid }))
		}
	}

	fun toggleDeclined() {
		_state.update { it.copy(declinedOpen = !it.declinedOpen) }
	}

	/**
	 * One write on [rgid], at most one at a time per row, through to its answer even if the page goes
	 * (`NonCancellable`). Done: lb-bot's list is adopted, then [onDone]; refused: lb-bot's sentence, the list
	 * unchanged; a write answered for another reader is dropped (a re-read for the new one is coming).
	 */
	private fun write(
		rgid: String,
		send: suspend () -> WishlistWrite,
		onDone: (WishlistUi, LbWishlistWriteAnswer) -> WishlistUi = { held, _ -> held }
	) {
		if (rgid in _state.value.busy) return
		_state.update { it.copy(busy = it.busy + rgid, notice = null) }
		viewModelScope.launch {
			withContext(NonCancellable) {
				val key = lbBotManager.wishlistReadKey()
				val write = send()
				_state.update { held ->
					val settled = held.copy(busy = held.busy - rgid)
					when {
						lbBotManager.wishlistReadKey() != key -> settled
						write is WishlistWrite.Refused -> settled.copy(notice = WishlistNotice.Refused(write.message))
						write is WishlistWrite.Done ->
							onDone(adoptWishlistRead(settled, wishlistAfterWrite(held.read, write), key.first, false), write.answer)
						else -> settled
					}
				}
			}
		}
	}
}
