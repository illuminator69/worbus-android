package app.worbus.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.maxLength
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_approve
import worbus.composeapp.generated.resources.action_cancel
import worbus.composeapp.generated.resources.action_decline
import worbus.composeapp.generated.resources.action_find_sources
import worbus.composeapp.generated.resources.action_retry
import worbus.composeapp.generated.resources.wishlist_read_failed
import worbus.composeapp.generated.resources.wishlist_stale_state
import worbus.composeapp.generated.resources.wishlist_declined_show_label
import worbus.composeapp.generated.resources.wishlist_declined_hide_label
import worbus.composeapp.generated.resources.action_remove_from_wishlist
import worbus.composeapp.generated.resources.action_withdraw
import worbus.composeapp.generated.resources.count_days_ago
import worbus.composeapp.generated.resources.count_hours_ago
import worbus.composeapp.generated.resources.count_minutes_ago
import worbus.composeapp.generated.resources.info_wishlist_empty
import worbus.composeapp.generated.resources.info_wishlist_empty_hint
import worbus.composeapp.generated.resources.info_wishlist_empty_hint_off
import worbus.composeapp.generated.resources.info_wishlist_unsupported
import worbus.composeapp.generated.resources.title_wishlist
import worbus.composeapp.generated.resources.wishlist_ago_just_now
import worbus.composeapp.generated.resources.wishlist_asked_by
import worbus.composeapp.generated.resources.wishlist_asked_by_others
import worbus.composeapp.generated.resources.wishlist_attempts
import worbus.composeapp.generated.resources.wishlist_decided_already
import worbus.composeapp.generated.resources.wishlist_decline_body
import worbus.composeapp.generated.resources.wishlist_decline_note_label
import worbus.composeapp.generated.resources.wishlist_decline_title
import worbus.composeapp.generated.resources.wishlist_declined_by
import worbus.composeapp.generated.resources.wishlist_declined_by_no_time
import worbus.composeapp.generated.resources.wishlist_declined_hide
import worbus.composeapp.generated.resources.wishlist_declined_show
import worbus.composeapp.generated.resources.wishlist_gone_removed
import worbus.composeapp.generated.resources.wishlist_gone_withdrawn
import worbus.composeapp.generated.resources.wishlist_label_asked
import worbus.composeapp.generated.resources.wishlist_label_declined
import worbus.composeapp.generated.resources.wishlist_never_searched
import worbus.composeapp.generated.resources.wishlist_row_actions
import worbus.composeapp.generated.resources.wishlist_saved_off
import worbus.composeapp.generated.resources.wishlist_section_asked
import worbus.composeapp.generated.resources.wishlist_section_list
import worbus.composeapp.generated.resources.wishlist_sentence_asked
import worbus.composeapp.generated.resources.wishlist_sentence_wanted
import worbus.composeapp.generated.resources.wishlist_write_try_again
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.manager.WishlistAgo
import app.worbus.domain.manager.WishlistAgoUnit
import app.worbus.domain.manager.WishlistAskLine
import app.worbus.domain.manager.WishlistDecision
import app.worbus.domain.manager.WishlistGone
import app.worbus.domain.manager.WishlistOwnLine
import app.worbus.domain.manager.WishlistRowAction
import app.worbus.domain.manager.WishlistSectionKey
import app.worbus.domain.manager.WishlistShownRow
import app.worbus.domain.manager.WishlistState
import app.worbus.domain.manager.WISHLIST_NOTE_MAX
import app.worbus.domain.manager.wishlistAgo
import app.worbus.domain.manager.wishlistAskLine
import app.worbus.domain.manager.wishlistRowSaysMissingTracks
import worbus.composeapp.generated.resources.wishlist_label_missing_tracks
import app.worbus.domain.manager.wishlistSectionRows
import app.worbus.domain.manager.wishlistShownActions
import app.worbus.domain.manager.wishlistShownState
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Delete
import app.worbus.icons.outlined.LibraryAdd
import app.worbus.ui.components.common.ContentUnavailable
import app.worbus.ui.components.common.FillText
import app.worbus.ui.components.common.Pill
import app.worbus.ui.components.common.PillTone
import app.worbus.ui.components.common.StatePill
import app.worbus.ui.components.common.GroupHeader
import app.worbus.ui.components.common.resolve
import app.worbus.ui.components.common.rowPlaceholders
import app.worbus.ui.components.common.RemoteCoverArt
import app.worbus.ui.components.common.SegmentedListButton
import app.worbus.ui.components.common.SegmentedListButtonDefaults
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.WishlistFollowLine
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.common.SongRowDefaults
import app.worbus.domain.manager.swipeMayFireRemove
import app.worbus.ui.components.common.SwipeToDismissBox
import app.worbus.ui.components.dialogs.FormDialog
import app.worbus.ui.components.sheets.ModalBottomSheet
import app.worbus.ui.components.sheets.SheetHeader
import app.worbus.ui.screens.downloads.viewmodels.WishlistNotice
import app.worbus.ui.screens.downloads.viewmodels.WishlistUi
import app.worbus.ui.components.sheets.lbUnavailableRes
import app.worbus.ui.util.animatedItem
import kotlin.time.Clock

/**
 * The wishlist: what you asked for and nobody had.
 *
 * This is the one surface where lb-bot's `retryable: false` becomes an action
 * rather than a dead end. A `no_source` failure deliberately never auto-retries,
 * because re-running an identical ranked search against identical peers fails
 * identically and immediately — so the retry that does make sense is a slow one,
 * measured in hours, run by lb-bot rather than by a button here.
 *
 * Which is why this list has no "retry" control. It shows what is still being
 * looked for and how hard, and lets you stop wanting it: a swipe, as a song leaves
 * the queue. A landing arrives as the hub's ordinary `library` frame and removes
 * the row by itself.
 *
 * Non-admin asks (2026-11-15): an admin's page has the "Asked for" section first (who asked and when; Approve,
 * Decline with an optional note, Find sources, in the row's long-press sheet), then "On the list", then the declined
 * rows folded. A non-admin's is one list with their own rows first, and they can withdraw only their own. Every
 * rule is `WishlistSections.kt`'s; rows keep their places for the visit (Ruling 18).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
internal fun LazyListScope.wishlistSection(
	state: WishlistUi,
	onOpen: (LbWishlistItem) -> Unit,
	/** Remove (an admin, an older lb-bot) or, `withdraw`, a non-admin's own row. */
	onRemove: (LbWishlistItem, Boolean) -> Unit,
	/**
	 * Worbus P1: this user's downloads (folded by role). Off, the empty list's hint is the saved-for-later one, and
	 * lb-bot's last search reason and Find sources are not shown.
	 */
	downloadsOn: Boolean = true,
	/** The SERVER's mode, not the role: whether a wanted row is looked for at all ([wishlistRowLine]). */
	serverDownloadsOn: Boolean = downloadsOn,
	/** The hub carries `POST /lb/wishlist/decide`: an admin may approve and decline. */
	canDecide: Boolean = false,
	onDecide: (LbWishlistItem, WishlistDecision, String) -> Unit = { _, _, _ -> },
	onFindSources: (LbWishlistItem) -> Unit = {},
	onToggleDeclined: () -> Unit = {},
	/** Read the list again: the Retry of a first read that got no answer. */
	onRetry: () -> Unit = {}
) {
	val placement = state.placement
	when {
		// Waiting rows where the list will be (the UI rule: a slow read gets a skeleton).
		state.loading && placement == null && !state.readFailed -> rowPlaceholders("wishlist", height = 66.dp)

		// Review finding 5: a first read that got no answer is not an empty wishlist.
		placement == null && state.readFailed && state.supported -> item(key = "read-failed") {
			Column(
				modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
				horizontalAlignment = Alignment.CenterHorizontally
			) {
				ContentUnavailable(
					modifier = Modifier.fillMaxWidth(),
					icon = Icons.Outlined.LibraryAdd,
					label = stringResource(Res.string.wishlist_read_failed)
				)
				TextButton(onClick = onRetry, enabled = !state.loading) {
					Text(stringResource(Res.string.action_retry))
				}
			}
		}

		// lb-bot absent or too old for the route. Says which, rather than
		// showing an empty list that looks like "you want nothing".
		!state.supported -> item(key = "unsupported") {
			ContentUnavailable(
				modifier = Modifier
					.fillMaxWidth()
					.padding(vertical = 64.dp),
				icon = Icons.Outlined.LibraryAdd,
				label = stringResource(wishlistUnsupportedLine(state.tooOld))
			)
		}

		placement == null || (state.items.isEmpty() && state.gone.isEmpty()) -> item(key = "empty") {
			ContentUnavailable(
				modifier = Modifier
					.fillMaxWidth()
					.padding(vertical = 64.dp),
				icon = Icons.Outlined.LibraryAdd,
				label = stringResource(Res.string.info_wishlist_empty),
				description = stringResource(wishlistEmptyHint(downloadsOn))
			)
		}

		else -> {
			// Review finding 4 and its residual: one notice line, always composed (empty when there is nothing to say),
			// a polite live region, so a refusal appearing is a change TalkBack speaks. Residual N2: a pull that got no
			// answer over rows already shown says so here, with Retry; the rows stay.
			item(key = "wishlist:notice") {
				val notice = state.notice
				val pullFailed = state.readFailed
				Column(
					Modifier.fillMaxWidth()
						.then(if (notice == null && !pullFailed) Modifier else Modifier.padding(start = 4.dp, bottom = 8.dp))
						.then(animatedItem())
						.semantics { liveRegion = LiveRegionMode.Polite }
				) {
					if (notice != null) {
						Text(
							when (notice) {
								is WishlistNotice.Refused -> notice.message.ifBlank { stringResource(Res.string.wishlist_write_try_again) }
								is WishlistNotice.AlreadyDecided -> stringResource(Res.string.wishlist_decided_already, notice.title)
							},
							style = MaterialTheme.typography.bodyMedium,
							color = MaterialTheme.colorScheme.onSurfaceVariant
						)
					}
					if (pullFailed) {
						Row(verticalAlignment = Alignment.CenterVertically) {
							Text(
								stringResource(Res.string.wishlist_read_failed),
								style = MaterialTheme.typography.bodyMedium,
								color = MaterialTheme.colorScheme.onSurfaceVariant,
								modifier = Modifier.weight(1f)
							)
							TextButton(onClick = onRetry, enabled = !state.loading) {
								Text(stringResource(Res.string.action_retry))
							}
						}
					}
				}
			}
			val admin = state.reader?.admin == true
			val byId = state.items.associateBy { it.rgid }
			fun rows(key: WishlistSectionKey) = wishlistSectionRows(placement, key, byId, state.gone)
			val asked = if (admin) rows(WishlistSectionKey.ASKED) else emptyList()
			val list = rows(WishlistSectionKey.LIST)
			val declined = if (admin) rows(WishlistSectionKey.DECLINED) else emptyList()
			val headed = asked.isNotEmpty() || declined.isNotEmpty()
			val rowScope = WishlistRowContext(
				state, admin, downloadsOn, serverDownloadsOn, canDecide, onOpen, onRemove, onDecide, onFindSources
			)
			if (asked.isNotEmpty()) {
				item(key = "wishlist:head:asked") {
					GroupHeader(
						stringResource(Res.string.wishlist_section_asked),
						count = asked.count { it is WishlistShownRow.Row },
						modifier = animatedItem()
					)
				}
				wishlistRows(asked, rowScope)
			}
			if (list.isNotEmpty() && headed) {
				item(key = "wishlist:head:list") {
					GroupHeader(stringResource(Res.string.wishlist_section_list), count = list.count { it is WishlistShownRow.Row }, modifier = animatedItem())
				}
			}
			wishlistRows(list, rowScope)
			if (declined.isNotEmpty()) {
				item(key = "wishlist:head:declined") {
					GroupHeader(
						stringResource(Res.string.wishlist_label_declined),
						count = declined.count { it is WishlistShownRow.Row },
						modifier = animatedItem()
					) {
						// Review finding 11: the button says what it shows or hides, not "Show" alone.
						val foldLabel = stringResource(
							if (state.declinedOpen) Res.string.wishlist_declined_hide_label else Res.string.wishlist_declined_show_label
						)
						TextButton(onClick = onToggleDeclined, modifier = Modifier.semantics { contentDescription = foldLabel }) {
							Text(stringResource(if (state.declinedOpen) Res.string.wishlist_declined_hide else Res.string.wishlist_declined_show))
						}
					}
				}
				if (state.declinedOpen) wishlistRows(declined, rowScope)
			}
		}
	}
}

/** What every row of one page needs. */
private class WishlistRowContext(
	val state: WishlistUi,
	val admin: Boolean,
	val downloadsOn: Boolean,
	val serverDownloadsOn: Boolean,
	val canDecide: Boolean,
	val onOpen: (LbWishlistItem) -> Unit,
	val onRemove: (LbWishlistItem, Boolean) -> Unit,
	val onDecide: (LbWishlistItem, WishlistDecision, String) -> Unit,
	val onFindSources: (LbWishlistItem) -> Unit
)

private fun LazyListScope.wishlistRows(rows: List<WishlistShownRow>, scope: WishlistRowContext) {
	itemsIndexed(rows, key = { _, row -> "wishlist:${row.rgid}" }) { index, shown ->
		val actions = wishlistShownActions(
			shown,
			admin = scope.admin,
			canDownload = scope.downloadsOn,
			canDecide = scope.canDecide,
			asksNeedApproval = scope.state.asksNeedApproval
		)
		when (shown) {
			is WishlistShownRow.Gone -> GoneRow(shown, index, rows.size, animatedItem())
			is WishlistShownRow.Row -> WishlistRow(shown.item, actions, stale = false, index, rows.size, scope, animatedItem())
			is WishlistShownRow.Stale -> WishlistRow(shown.item, emptyList(), stale = true, index, rows.size, scope, animatedItem())
		}
	}
}

/**
 * The line under a wishlist row's artist. With downloading on, how hard lb-bot has looked ("Looked 3
 * times so far", "Not looked for yet"); off, that it is saved for when the server can get albums, since
 * nothing looks for it until then (Worbus P1).
 */
internal fun wishlistRowLine(attempts: Int, downloadsOn: Boolean): FillText = when {
	!downloadsOn -> FillText.Res(Res.string.wishlist_saved_off)
	attempts > 0 -> FillText.Res(Res.string.wishlist_attempts, listOf(attempts))
	else -> FillText.Res(Res.string.wishlist_never_searched)
}

/**
 * NB2: why the wishlist is not there. Too old for this user is said as the hub says it (R26); "needs
 * lb-bot, through your hub" is only for lb-bot absent or a hub without the route.
 */
internal fun wishlistUnsupportedLine(tooOld: Boolean): StringResource =
	lbUnavailableRes(tooOld, Res.string.info_wishlist_unsupported)

/** The empty wishlist's second line, by mode (Worbus P1). */
internal fun wishlistEmptyHint(downloadsOn: Boolean): StringResource =
	if (downloadsOn) Res.string.info_wishlist_empty_hint else Res.string.info_wishlist_empty_hint_off

/**
 * Everything the wishlist says while downloading is off, for `WishlistCopyTest`: none of it may talk
 * about downloading, sources, peers or how often it looked.
 */
internal val WISHLIST_OFF_STRINGS: List<StringResource> = listOf(
	Res.string.title_wishlist,
	Res.string.info_wishlist_empty,
	Res.string.info_wishlist_unsupported,
	Res.string.action_remove_from_wishlist,
	wishlistEmptyHint(downloadsOn = false),
	(wishlistRowLine(attempts = 3, downloadsOn = false) as FillText.Res).res,
	(wishlistRowLine(attempts = 0, downloadsOn = false) as FillText.Res).res,
	// Non-admin asks: the sections, the decisions and the lines, all said whatever the mode.
	Res.string.wishlist_section_asked,
	Res.string.wishlist_section_list,
	Res.string.action_approve,
	Res.string.action_decline,
	Res.string.action_withdraw,
	Res.string.wishlist_sentence_asked,
	Res.string.wishlist_label_asked,
	Res.string.wishlist_label_declined,
	Res.string.wishlist_decline_body,
	Res.string.wishlist_decline_note_label,
	Res.string.wishlist_gone_removed,
	Res.string.wishlist_gone_withdrawn
)

/** Names are bidi-isolated where they are put into a sentence (lane S's `iso`). */
private fun isolated(name: String): String = "⁨$name⁩"

@Composable
private fun agoText(ago: WishlistAgo): String = when (ago.unit) {
	WishlistAgoUnit.JUST_NOW -> stringResource(Res.string.wishlist_ago_just_now)
	WishlistAgoUnit.MINUTES -> pluralStringResource(Res.plurals.count_minutes_ago, ago.count, ago.count)
	WishlistAgoUnit.HOURS -> pluralStringResource(Res.plurals.count_hours_ago, ago.count, ago.count)
	WishlistAgoUnit.DAYS -> pluralStringResource(Res.plurals.count_days_ago, ago.count, ago.count)
}

/** The row's ask line in words ([wishlistAskLine]). */
@Composable
private fun askLineText(line: WishlistAskLine): String {
	val now = Clock.System.now().toEpochMilliseconds() / 1000.0
	return when (line) {
		is WishlistAskLine.AskedBy -> {
			val ago = agoText(wishlistAgo(line.at, now))
			if (line.others == 0) stringResource(Res.string.wishlist_asked_by, isolated(line.first), ago)
			else pluralStringResource(Res.plurals.wishlist_asked_by_others, line.others, isolated(line.first), line.others, ago)
		}
		WishlistAskLine.Asked -> stringResource(Res.string.wishlist_label_asked)
		is WishlistAskLine.DeclinedBy ->
			if (line.at > 0) stringResource(Res.string.wishlist_declined_by, isolated(line.who), agoText(wishlistAgo(line.at, now)))
			else stringResource(Res.string.wishlist_declined_by_no_time, isolated(line.who))
		WishlistAskLine.Declined -> stringResource(Res.string.wishlist_label_declined)
		is WishlistAskLine.Own -> stringResource(
			when (line.line) {
				WishlistOwnLine.ASKED -> Res.string.wishlist_sentence_asked
				WishlistOwnLine.WANTED -> Res.string.wishlist_sentence_wanted
				WishlistOwnLine.DECLINED -> Res.string.wishlist_label_declined
			}
		)
	}
}

/** A row this page took off, kept in its place until the next visit, saying how. */
@Composable
private fun GoneRow(row: WishlistShownRow.Gone, index: Int, count: Int, modifier: Modifier) {
	SegmentedListItem(
		onClick = {},
		enabled = false,
		modifier = modifier,
		shapes = segmentedShapes(index = index, count = count),
		colors = downloadsRowColors(),
		contentPadding = SongRowDefaults.ContentPadding,
		supportingContent = {
			Text(
				stringResource(if (row.how == WishlistGone.WITHDRAWN) Res.string.wishlist_gone_withdrawn else Res.string.wishlist_gone_removed),
				style = MaterialTheme.typography.bodySmall
			)
		},
		content = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
	)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WishlistRow(
	item: LbWishlistItem,
	actions: List<WishlistRowAction>,
	/** Gone some other way (Ruling 18): dimmed, with nothing to do. */
	stale: Boolean,
	index: Int,
	count: Int,
	scope: WishlistRowContext,
	modifier: Modifier = Modifier
) {
	val preferenceManager = koinInject<PreferenceManager>()
	val dismissState = rememberSwipeToDismissBoxState()
	val coroutines = rememberCoroutineScope()
	// B-602: one remove per gesture. The flag clears once the box has settled back.
	var firedThisGesture by remember { mutableStateOf(false) }
	LaunchedEffect(dismissState.currentValue) {
		if (dismissState.currentValue == SwipeToDismissBoxValue.Settled) firedThisGesture = false
	}
	// Review finding 6: a rotation recreates the activity; the sheet and the Decline dialog (its note too) stay.
	var sheetOpen by rememberSaveable { mutableStateOf(false) }
	var declining by rememberSaveable { mutableStateOf(false) }
	val staleWords = stringResource(Res.string.wishlist_stale_state)
	val busy = item.rgid in scope.state.busy
	val takeOff = actions.firstOrNull { it == WishlistRowAction.REMOVE || it == WishlistRowAction.WITHDRAW }
	val shapes: ListItemShapes = segmentedShapes(
		index = index,
		count = count,
		dismissDirection = dismissState.dismissDirection
	)
	val state = wishlistShownState(item, scope.state.asksNeedApproval)
	val askLine = wishlistAskLine(item, scope.admin, scope.state.asksNeedApproval, scope.serverDownloadsOn)
	val note = item.note.takeIf { state == WishlistState.DECLINED && (scope.admin || item.mine) }.orEmpty()

	SwipeToDismissBox(
		// Review finding 11: dimmed (its words are on the row TalkBack focuses, below: residual N3).
		modifier = modifier.then(if (stale) Modifier.alpha(0.5f) else Modifier),
		state = dismissState,
		// The swipe takes the row off only where it may be taken off (lb-bot answers anyone else `not_yours`).
		gesturesEnabled = takeOff != null && !busy,
		onDismiss = {
			if (swipeMayFireRemove(busy, firedThisGesture)) {
				firedThisGesture = true
				takeOff?.let { scope.onRemove(item, it == WishlistRowAction.WITHDRAW) }
			}
			// The row goes when lb-bot's answer drops it from the list. A remove that did not
			// take leaves the list as it was, and the row slides back rather than vanishing
			// until the next refresh brings it back.
			coroutines.launch { dismissState.reset() }
		},
		backgroundContent = {
			Box(
				modifier = Modifier
					.fillMaxSize()
					.clip(shapes.shape)
					.background(
						if (dismissState.dismissDirection == SwipeToDismissBoxValue.Settled)
							Color.Transparent
						else MaterialTheme.colorScheme.errorContainer
					)
					.padding(horizontal = 20.dp)
			) {
				Icon(
					imageVector = Icons.Outlined.Delete,
					contentDescription = stringResource(
						if (takeOff == WishlistRowAction.WITHDRAW) Res.string.action_withdraw else Res.string.action_remove_from_wishlist
					),
					tint = MaterialTheme.colorScheme.onErrorContainer,
					modifier = Modifier.align(
						when (dismissState.dismissDirection) {
							SwipeToDismissBoxValue.StartToEnd -> Alignment.CenterStart
							else -> Alignment.CenterEnd
						}
					)
				)
			}
		}
	) {
		SegmentedListItem(
			onClick = { scope.onOpen(item) },
			// Residual N3: "No longer on the list" on the node TalkBack focuses, not on the swipe container.
			modifier = if (stale) Modifier.semantics { stateDescription = staleWords } else Modifier,
			// Every action, swipe or not, is in the long-press sheet too.
			onLongClick = if (actions.isNotEmpty() && !busy) ({ sheetOpen = true }) else null,
			onLongClickLabel = if (actions.isNotEmpty()) stringResource(Res.string.wishlist_row_actions) else null,
			shapes = shapes,
			colors = downloadsRowColors(),
			contentPadding = SongRowDefaults.ContentPadding,
			leadingContent = {
				RemoteCoverArt(
					url = item.coverUrl,
					modifier = Modifier.size(50.dp),
					shape = preferenceManager.coverArtShape.decreasedShape
				)
			},
			content = {
				Text(
					item.title.ifBlank { item.artist }.ifBlank { item.rgid },
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			},
			supportingContent = {
				Column {
					Text(item.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
					// Follow an artist: a row lb-bot's watcher made says so.
					WishlistFollowLine(item)
					// Gaps and clips (2026-11-17, Ruling 4): a gaps ask wears a "Missing tracks" pill beside the row's
					// state words, in every section (the admin's Asked for too), never in their place.
					val gapsAsk = wishlistRowSaysMissingTracks(item)
					if (gapsAsk || askLine != null) {
						Row(verticalAlignment = Alignment.CenterVertically) {
							if (gapsAsk) {
								StatePill(
									Pill(FillText.Res(Res.string.wishlist_label_missing_tracks), PillTone.MUTE),
									modifier = Modifier.padding(end = 6.dp)
								)
							}
							askLine?.let { Text(askLineText(it), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis) }
						}
					}
					if (note.isNotBlank()) {
						Text(note, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
					}
					// How hard lb-bot has looked: said of a row it looks for (not an ask, not a decline). "Still
					// looking" and "looked forty times" are different answers to "why have I not got this yet".
					// Non-admin asks: the SERVER's mode, not the role (a non-admin on a downloading server's wanted
					// row is looked for).
					if (state == WishlistState.WANTED) {
						Text(
							wishlistRowLine(item.attempts, scope.serverDownloadsOn).resolve(),
							style = MaterialTheme.typography.bodySmall
						)
					}
					// lb-bot's own words for the last attempt. It is additive, outside the
					// frozen contract and blank before the first re-search, so it renders
					// only when there is something to say — but when there is, it is the
					// difference between "still nobody has it" and a reason worth acting on.
					if (scope.downloadsOn && state == WishlistState.WANTED && item.lastReason.isNotBlank()) {
						Text(
							item.lastReason,
							style = MaterialTheme.typography.bodySmall,
							maxLines = 2,
							overflow = TextOverflow.Ellipsis
						)
					}
				}
			}
		)
	}

	if (sheetOpen) {
		RowActionsSheet(
			item = item,
			actions = actions,
			onDismiss = { sheetOpen = false },
			onAction = { action ->
				sheetOpen = false
				when (action) {
					WishlistRowAction.APPROVE -> scope.onDecide(item, WishlistDecision.APPROVE, "")
					WishlistRowAction.DECLINE -> declining = true
					WishlistRowAction.FIND -> scope.onFindSources(item)
					WishlistRowAction.REMOVE -> scope.onRemove(item, false)
					WishlistRowAction.WITHDRAW -> scope.onRemove(item, true)
				}
			}
		)
	}
	if (declining) {
		DeclineDialog(
			title = item.title.ifBlank { item.rgid },
			onDismiss = { declining = false },
			onDecline = { text ->
				declining = false
				scope.onDecide(item, WishlistDecision.DECLINE, text)
			}
		)
	}
}

/** A row's actions, from a long press (the swipe's too, so nothing is reachable by gesture only). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RowActionsSheet(
	item: LbWishlistItem,
	actions: List<WishlistRowAction>,
	onDismiss: () -> Unit,
	onAction: (WishlistRowAction) -> Unit
) {
	ModalBottomSheet(onDismissRequest = onDismiss) {
		SheetHeader(item.title.ifBlank { item.rgid }, item.artist.ifBlank { null })
		Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
			actions.forEachIndexed { index, action ->
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = { onAction(action) },
					colors = if (index == 0) SegmentedListButtonDefaults.primaryColors() else SegmentedListButtonDefaults.colors(),
					shapes = SegmentedListButtonDefaults.shapes(index = index, count = actions.size)
				) {
					Text(stringResource(rowActionRes(action)))
				}
			}
		}
	}
}

private fun rowActionRes(action: WishlistRowAction): StringResource = when (action) {
	WishlistRowAction.APPROVE -> Res.string.action_approve
	WishlistRowAction.DECLINE -> Res.string.action_decline
	WishlistRowAction.FIND -> Res.string.action_find_sources
	WishlistRowAction.REMOVE -> Res.string.action_remove_from_wishlist
	WishlistRowAction.WITHDRAW -> Res.string.action_withdraw
}

/** Decline, with an optional note for whoever asked (at most [WISHLIST_NOTE_MAX] characters, as lb-bot keeps). */
@Composable
private fun DeclineDialog(title: String, onDismiss: () -> Unit, onDecline: (String) -> Unit) {
	val note = rememberTextFieldState()
	FormDialog(
		onDismissRequest = onDismiss,
		title = { Text(stringResource(Res.string.wishlist_decline_title, title)) },
		buttons = {
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = { onDecline(note.text.toString()) },
				colors = SegmentedListButtonDefaults.primaryColors(),
				shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2)
			) {
				Text(stringResource(Res.string.action_decline))
			}
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onDismiss,
				shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
			) {
				Text(stringResource(Res.string.action_cancel))
			}
		},
		content = {
			Column {
				Text(stringResource(Res.string.wishlist_decline_body), style = MaterialTheme.typography.bodyMedium)
				TextField(
					state = note,
					label = { Text(stringResource(Res.string.wishlist_decline_note_label)) },
					lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
					inputTransformation = InputTransformation.maxLength(WISHLIST_NOTE_MAX),
					modifier = Modifier.padding(top = 12.dp)
				)
			}
		}
	)
}
