package app.worbus.ui.components.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import app.worbus.domain.manager.FOLLOW_TYPES
import app.worbus.domain.manager.FollowChipState
import app.worbus.domain.manager.FollowSwitchLine
import app.worbus.domain.manager.FollowWrite
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbFollow
import app.worbus.domain.manager.LbWishlistItem
import app.worbus.domain.manager.WishlistFollowLine
import app.worbus.domain.manager.wishlistFollowLine
import app.worbus.domain.manager.followChipState
import app.worbus.domain.manager.followSwitchLine
import app.worbus.domain.manager.toggledTypes
import app.worbus.di.LocalSnackBarState
import app.worbus.ui.components.sheets.ModalBottomSheet
import app.worbus.ui.components.sheets.SheetHeader
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_follow_artist
import worbus.composeapp.generated.resources.action_following_artist
import worbus.composeapp.generated.resources.action_unfollow_artist
import worbus.composeapp.generated.resources.follow_action_change
import worbus.composeapp.generated.resources.follow_state_following
import worbus.composeapp.generated.resources.follow_state_not_following
import worbus.composeapp.generated.resources.follow_switch
import worbus.composeapp.generated.resources.follow_switch_add
import worbus.composeapp.generated.resources.follow_switch_ask
import worbus.composeapp.generated.resources.follow_switch_list
import worbus.composeapp.generated.resources.follow_type_albums
import worbus.composeapp.generated.resources.follow_type_eps
import worbus.composeapp.generated.resources.follow_type_singles
import worbus.composeapp.generated.resources.follows_server_stop
import worbus.composeapp.generated.resources.follows_write_failed
import worbus.composeapp.generated.resources.wishlist_via_follow_for
import worbus.composeapp.generated.resources.wishlist_via_follow_mine

/**
 * Follow an artist (I-007), Task A3: the one Follow control at the end of the artist's name's row (beside the name,
 * Ruling 20), in both heroes (the owned page's `ArtistDetailScreenHeading`, the unowned page's `ArtistHero`).
 * [active] is false while the hero has faded on scroll (re-review R-a): the control is then disabled and out of
 * semantics. [mbid] is the effective MusicBrainz id
 * (the owned page's `artistMbid.effective`, the unowned page's route key).
 *
 * - Shown while the hub names the routes and the id exists; its place is held while the follows read is out
 *   ([FollowChipState.Reserved]) and absent when a first read failed (no blank gap). One width for both labels
 *   (both are laid out, one is drawn), so it never changes size, and it is ONE node whose label changes, so focus
 *   and TalkBack stay on it across Follow and Following. 48 dp target, a switch's role and state. Absent while
 *   lb-bot is unavailable, or when the first read failed and no retry is coming (B-564, the desktop's rule).
 * - "Follow" follows with lb-bot's defaults at once; "Following" opens a sheet (one resting place, fully shown)
 *   with the types, the switch and its line, and Unfollow; its body scrolls (B-560), and it re-reads the follows
 *   when it opens (B-564).
 * - The follows are read when the control first composes for an artist (each artist page opened).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowChip(mbid: String, name: String, modifier: Modifier = Modifier, active: Boolean = true) {
	val lbBot = koinInject<LbBotManager>()
	val announced by lbBot.followsAnnounced.collectAsState()
	val answer by lbBot.follows.collectAsState()
	// B-564, the desktop's rule (Ruling 27): no control while lb-bot is unavailable; a held answer is kept after a
	// failed read; with none, the place is held only while a read (or a first read's retry) is out.
	val available by lbBot.available.collectAsState()
	val reading by lbBot.followsReading.collectAsState()
	val scope = rememberCoroutineScope()
	var busy by remember { mutableStateOf(false) }
	// The Following sheet: open, and the line it says (re-review R-b; Q4: closed, it forgets the line).
	var sheet by remember { mutableStateOf(FollowSheetState()) }
	// Review I1: a refusal is said in the app's snackbar (the desktop's toast), never as a line in the hero that would
	// move the name.
	val snackBar = LocalSnackBarState.current
	val failedWords = stringResource(Res.string.follows_write_failed)
	// Re-review R-b: the sheet is a window of its own, over the app's snackbar; a write from it is answered in it.

	LaunchedEffect(mbid) { if (mbid.isNotBlank()) lbBot.refreshFollows() }
	// B-564: the sheet re-reads the follows when it opens, so a server setting changed since the page opened (the
	// stop, what adding by itself means) shows in it.
	LaunchedEffect(sheet.open) { if (sheet.open) lbBot.refreshFollows() }

	val state = followChipState(announced, mbid, answer, available, reading)
	if (state == FollowChipState.Hidden) {
		// Re-review 3: hidden with its sheet open (lb-bot gone, the routes missing), the sheet is reset, so it never
		// opens by itself when the chip comes back.
		if (sheet != FollowSheetState()) LaunchedEffect(Unit) { sheet = sheet.afterChip(state) }
		return
	}

	fun run(call: suspend () -> FollowWrite) {
		if (busy) return
		busy = true
		sheet = sheet.copy(message = "")
		scope.launch {
			val result = try {
				call()
			} finally {
				busy = false
			}
			val said = followWriteMessage(result, sheet.open, failedWords) ?: return@launch
			if (said.inSheet) sheet = sheet.copy(message = said.text) else snackBar.showSnackbar(said.text)
		}
	}

	val shown = state as? FollowChipState.Shown
	val following = shown?.following == true
	val followLabel = stringResource(Res.string.action_follow_artist)
	val followingLabel = stringResource(Res.string.action_following_artist)
	val stateWords = stringResource(if (following) Res.string.follow_state_following else Res.string.follow_state_not_following)
	// Review M9: the action is said apart from the state ("Following, Switch, double tap to change following").
	val actionWords = stringResource(if (following) Res.string.follow_action_change else Res.string.action_follow_artist)
	val live = followControlActive(shown != null, heroScrolled = !active)
	val tap: () -> Unit = {
		if (live && !busy) {
			if (following) sheet = sheet.opened() else run { lbBot.follow(mbid, name) }
		}
	}
	// Ruling 21: the gap beside the name belongs to the control, so it goes when no control is drawn.
	// Re-review 2 Q3: inert while faded, without M3's disabled colours (no colour pop inside the fade).
	val enabledColors = FilterChipDefaults.filterChipColors()
	val colors = enabledColors.copy(
		disabledContainerColor = enabledColors.containerColor,
		// Re-review 3: Material3 1.5.0-alpha27's SelectableChipColors read disabledLabelColor (and the disabled icon
		// colours) for any disabled chip, selected or not, so these follow the selection.
		disabledLabelColor = if (following) enabledColors.selectedLabelColor else enabledColors.labelColor,
		disabledLeadingIconColor = if (following) enabledColors.selectedLeadingIconColor else enabledColors.leadingIconColor,
		disabledTrailingIconColor = if (following) enabledColors.selectedTrailingIconColor else enabledColors.trailingIconColor,
		disabledSelectedContainerColor = enabledColors.selectedContainerColor
	)
	Box(modifier.padding(start = 8.dp)) {
		FilterChip(
			selected = following,
			enabled = live,
			onClick = tap,
			colors = colors,
			border = FilterChipDefaults.filterChipBorder(enabled = true, selected = following),
			label = {
				// Both labels are laid out, one is drawn: one width whatever the state.
				Box(contentAlignment = Alignment.Center) {
					Text(followingLabel, modifier = Modifier.alpha(if (following) 1f else 0f).hiddenUnless(following), maxLines = 1)
					Text(followLabel, modifier = Modifier.alpha(if (following) 0f else 1f).hiddenUnless(!following), maxLines = 1)
				}
			},
			modifier = Modifier
				.heightIn(min = 48.dp)
				// The held place is the control, invisible and silent.
				.alpha(if (shown == null) 0f else 1f)
				.then(
					if (!live) Modifier.clearAndSetSemantics {}
					else Modifier.semantics {
						role = Role.Switch
						stateDescription = stateWords
						onClick(label = actionWords) { tap(); true }
					}
				)
		)
	}

	val follow = shown?.follow
	if (sheet.open && follow != null) {
		FollowSheet(
			name = name,
			follow = follow,
			switchLine = answer?.let(::followSwitchLine) ?: FollowSwitchLine.ADD,
			busy = busy,
			message = sheet.message,
			onTypes = { types -> run { lbBot.updateFollow(mbid, types = types) } },
			onAuto = { auto -> run { lbBot.updateFollow(mbid, auto = auto) } },
			onUnfollow = {
				sheet = sheet.closed()
				run { lbBot.unfollow(mbid) }
			},
			onDismiss = { sheet = sheet.closed() }
		)
	} else if (sheet.open) {
		// Unfollowed elsewhere while the sheet was open: it closes and forgets its line (re-review 2 Q4).
		LaunchedEffect(Unit) { sheet = sheet.afterFollow(follow) }
	}
}

/** The label not drawn is not read either. */
private fun Modifier.hiddenUnless(shown: Boolean): Modifier = if (shown) this else this.clearAndSetSemantics {}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FollowSheet(
	name: String,
	follow: LbFollow,
	switchLine: FollowSwitchLine,
	busy: Boolean,
	/** A write's refusal or failure, said here (re-review R-b); "" for none. */
	message: String,
	onTypes: (List<String>) -> Unit,
	onAuto: (Boolean) -> Unit,
	onUnfollow: () -> Unit,
	onDismiss: () -> Unit
) {
	ModalBottomSheet(onDismissRequest = onDismiss) {
		SheetHeader(name)
		// B-560: ONE scrolling column under the header (the wrapper's rule), so in landscape at a large font "Unfollow"
		// is reached by scrolling; the sheet rests fully shown (the wrapper's default state).
		Column(
			Modifier
				.fillMaxWidth()
				.verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp)
				.padding(bottom = 24.dp),
			verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.SegmentedGap)
		) {
			FOLLOW_TYPES.forEachIndexed { index, type ->
				val checked = type in follow.types
				val next = toggledTypes(follow.types, type)
				val label = stringResource(
					when (type) {
						"Album" -> Res.string.follow_type_albums
						"EP" -> Res.string.follow_type_eps
						else -> Res.string.follow_type_singles
					}
				)
				Row(
					Modifier
						.fillMaxWidth()
						.heightIn(min = 48.dp)
						.toggleable(
							value = checked,
							enabled = !busy && next != null,
							role = Role.Checkbox,
							onValueChange = { next?.let(onTypes) }
						),
					verticalAlignment = Alignment.CenterVertically
				) {
					Checkbox(checked = checked, onCheckedChange = null, enabled = !busy && next != null)
					Text(label, modifier = Modifier.padding(start = 12.dp))
				}
			}
			val stopped = switchLine == FollowSwitchLine.STOPPED
			Row(
				Modifier
					.fillMaxWidth()
					.heightIn(min = 48.dp)
					.padding(top = 8.dp)
					.toggleable(
						value = follow.auto && !stopped,
						enabled = !busy && !stopped,
						role = Role.Switch,
						onValueChange = onAuto
					),
				verticalAlignment = Alignment.CenterVertically
			) {
				Column(Modifier.weight(1f)) {
					Text(stringResource(Res.string.follow_switch), style = MaterialTheme.typography.bodyLarge)
					Text(
						stringResource(
							when (switchLine) {
								FollowSwitchLine.ADD -> Res.string.follow_switch_add
								FollowSwitchLine.ASK -> Res.string.follow_switch_ask
								FollowSwitchLine.LIST -> Res.string.follow_switch_list
								FollowSwitchLine.STOPPED -> Res.string.follows_server_stop
							}
						),
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant
					)
				}
				Switch(checked = follow.auto && !stopped, onCheckedChange = null, enabled = !busy && !stopped)
			}
			// Always composed, so a refusal appearing is a change inside a live region TalkBack speaks.
			Text(
				message,
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.error,
				modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
			)
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
				onClick = onUnfollow,
				enabled = !busy,
				colors = SegmentedListButtonDefaults.colors(),
				shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 1)
			) {
				Text(stringResource(Res.string.action_unfollow_artist))
			}
		}
	}
}

/**
 * Why a follow put a wishlist row there (Task A3, contract copy): "Added by itself: you follow this artist." on the
 * caller's own row, "Added by itself for <addedBy>." on another user's (an admin's answer only names them). Draws
 * nothing for any other row, or an lb-bot from before (`viaFollow` absent).
 */
@Composable
fun WishlistFollowLine(item: LbWishlistItem, modifier: Modifier = Modifier) {
	val reader by koinInject<LbBotManager>().wishlistReader.collectAsState()
	val line = wishlistFollowLine(item, reader.account) ?: return
	Text(
		when (line) {
			WishlistFollowLine.Mine -> stringResource(Res.string.wishlist_via_follow_mine)
			// Names are bidi-isolated where they are put into a sentence (as the ask lines).
			is WishlistFollowLine.For -> stringResource(Res.string.wishlist_via_follow_for, "⁨${line.addedBy}⁩")
		},
		style = MaterialTheme.typography.bodySmall,
		maxLines = 2,
		modifier = modifier
	)
}

/** Re-review R-a: the control takes taps and focus only when it is drawn and the hero has not faded on scroll. */
fun followControlActive(shown: Boolean, heroScrolled: Boolean): Boolean = shown && !heroScrolled

/** What a follow write says, and where: in the Following sheet while it is open (re-review R-b), else the snackbar. */
data class FollowMessage(val text: String, val inSheet: Boolean)

/** [generic] for a failure or a refusal without words; null for a write that went through. */
fun followWriteMessage(write: FollowWrite, sheetOpen: Boolean, generic: String): FollowMessage? = when (write) {
	is FollowWrite.Done -> null
	is FollowWrite.Refused -> FollowMessage(write.message.ifBlank { generic }, sheetOpen)
	is FollowWrite.Failed -> FollowMessage(generic, sheetOpen)
}

/** The Following sheet: whether it is open, and the line it says ("" for none). */
data class FollowSheetState(val open: Boolean = false, val message: String = "") {
	fun opened(): FollowSheetState = FollowSheetState(open = true)
	fun closed(): FollowSheetState = FollowSheetState()

	/** The chip hidden (lb-bot gone, the routes missing): the sheet is reset, so it never reopens by itself. */
	fun afterChip(chip: FollowChipState): FollowSheetState = if (chip == FollowChipState.Hidden) closed() else this

	/** The caller's follow of the artist, as now read: gone elsewhere, the sheet closes and forgets its line. */
	fun afterFollow(follow: LbFollow?): FollowSheetState = if (open && follow == null) closed() else this
}

