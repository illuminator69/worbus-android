package app.worbus.ui.components.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_add_to_wishlist
import worbus.composeapp.generated.resources.action_allow_mp3_retry
import worbus.composeapp.generated.resources.action_cancel
import worbus.composeapp.generated.resources.action_dismiss
import worbus.composeapp.generated.resources.action_download_anyway
import worbus.composeapp.generated.resources.action_open_album
import worbus.composeapp.generated.resources.action_retry
import worbus.composeapp.generated.resources.action_try_another_source
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import app.worbus.domain.manager.LbFillEntry
import app.worbus.domain.manager.PreferenceManager
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Close
import kotlin.time.Clock
import app.worbus.ui.components.sheets.rememberLbTooOld

/*
 * navi-connect P6: a fill's row, as the Downloads page drew it (I-039), now drawn by Source history
 * and Needs attention. Moved out of `DownloadsScreen.kt` without a change of behaviour; the one thing
 * added is [FillRow]'s `lbBotOnly` (a row only lb-bot knows offers Open album and nothing else) and
 * its optional state [Pill] (Source history's Verified, Placed, Gave up, Cancelled, Failed).
 */

/** The washed list colours the queue's rows use, so a row reads as a card over the cover. */
@Composable
fun fillRowColors() = ListItemDefaults.colors(
	containerColor = SongRowDefaults.containerColor(false),
	supportingContentColor = SongRowDefaults.supportingContentColor(false)
)

/**
 * A one-second clock for the countdowns and "last checked Ns ago". Read only inside the rows, so a
 * tick recomposes the rows and nothing above them.
 */
@Composable
fun rememberFillClock(): State<Long> {
	val now = remember { mutableLongStateOf(Clock.System.now().toEpochMilliseconds()) }
	LaunchedEffect(Unit) {
		while (true) {
			delay(1_000)
			now.longValue = Clock.System.now().toEpochMilliseconds()
		}
	}
	return now
}

/**
 * One album lb-bot is fetching, or has finished trying to fetch.
 *
 * Not [DownloadRow]: that one is built around a `DownloadCenterItem` (a song row with a cached
 * file behind it) and these have no song, no file and no local id. What they have instead is a
 * release-group, cover art from the Cover Art Archive, and lb-bot's own sentence for why it
 * failed. Its buttons sit under the text rather than beside it, so a row with three of them
 * keeps its title.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FillRow(
	fill: LbFillEntry,
	now: State<Long>,
	shapes: ListItemShapes,
	wishlistAvailable: Boolean,
	onAction: (FillButton) -> Unit,
	/**
	 * A row only lb-bot knows (P6): its words are the vocabulary's, its one button is Open album (when
	 * it has a release group), and no line says what a retry would do. Nothing here can retry, cancel
	 * or dismiss what this device's ledger does not hold.
	 */
	lbBotOnly: Boolean = false,
	/** A state pill at the row's end (Source history, the Activity board's), beside a Dismiss. */
	pill: Pill? = null,
	/** Whether Open album leads anywhere (stage 2 M4: a library album, or a release group). */
	canOpen: Boolean = fill.rgid.isNotBlank(),
	/** Worbus P1 (stage 2 M3): whether lb-bot can download; off, the row offers nothing that fetches. */
	downloadsOn: Boolean = true,
	/** A line under the fill's words (stage 2 M4: a gap's "N tracks missing"). */
	note: String? = null,
	/** The row's picture; lb-bot's release-group cover when none is given (stage 2 M4: a library album's own). */
	cover: (@Composable () -> Unit)? = null,
	modifier: Modifier = Modifier
) {
	val preferenceManager = koinInject<PreferenceManager>()
	// Every word and every button comes from the shared vocabulary (PROTOCOL §15.2), the table
	// Worbus for desktop renders from too.
	val described = describeFill(fill, now.value, wishlistAvailable, tooOld = rememberLbTooOld())
	val buttons = fillRowButtons(described.buttons, lbBotOnly, canOpen, downloadsOn, wishlistAvailable, fill.rgid)
	// A row that offers no retry says nothing of what one would do: one only lb-bot knows, or any while
	// downloading is off.
	val view = described.copy(buttons = buttons, explain = described.explain.takeIf { !lbBotOnly && downloadsOn })
	val failed = fill.settled && !fill.succeeded
	SegmentedListItem(
		onClick = {},
		modifier = modifier,
		shapes = shapes,
		colors = fillRowColors(),
		contentPadding = SongRowDefaults.ContentPadding,
		leadingContent = cover ?: {
			RemoteCoverArt(
				url = fill.coverUrl,
				modifier = Modifier.size(50.dp),
				shape = preferenceManager.coverArtShape.decreasedShape
			)
		},
		content = {
			Text(
				text = fill.album.ifBlank { fill.artist }.ifBlank { fill.key },
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		},
		supportingContent = {
			Column {
				Text(
					text = view.headline.resolve(),
					color = if (failed) MaterialTheme.colorScheme.error
					else MaterialTheme.colorScheme.onSurfaceVariant,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
				note?.let { line ->
					Text(text = line, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
				// lb-bot's reason, verbatim, is among these: it is the only thing that
				// distinguishes "no peer had it" from "every source was rejected for format".
				view.sublines.forEach { line ->
					Text(
						text = line.resolve(),
						style = MaterialTheme.typography.bodySmall,
						maxLines = 3,
						overflow = TextOverflow.Ellipsis
					)
				}
				view.explain?.let { line ->
					Text(text = line.resolve(), style = MaterialTheme.typography.bodySmall)
				}
				when (view.progress) {
					FillProgressKind.DETERMINATE -> LinearProgressIndicator(
						progress = { view.percent / 100f },
						modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
					)
					// Searching, or waiting for the peer: a bar sitting at zero reads as a stall.
					FillProgressKind.INDETERMINATE -> LinearProgressIndicator(
						modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
					)
					FillProgressKind.NONE -> Unit
				}
				val labelled = view.buttons.filter { it != FillButton.DISMISS }
				if (labelled.isNotEmpty()) {
					FlowRow(
						modifier = Modifier.padding(top = 4.dp),
						horizontalArrangement = Arrangement.spacedBy(4.dp)
					) {
						labelled.forEach { button ->
							TextButton(onClick = { onAction(button) }) {
								Text(stringResource(button.label))
							}
						}
					}
				}
			}
		},
		trailingContent = if (FillButton.DISMISS in view.buttons || pill != null) {
			{
				Row(verticalAlignment = Alignment.CenterVertically) {
					pill?.let { StatePill(it) }
					if (FillButton.DISMISS in view.buttons) {
						IconButton(onClick = { onAction(FillButton.DISMISS) }) {
							Icon(
								Icons.Outlined.Close,
								contentDescription = stringResource(Res.string.action_dismiss)
							)
						}
					}
				}
			}
		} else null
	)
}

/**
 * A fill row's buttons, from the vocabulary's ([described]).
 * - A row only lb-bot knows: Open album alone, where it leads somewhere ([canOpen]: a library album, stage 2 M4, or a
 *   release group).
 * - While lb-bot can download: the vocabulary's.
 * - While it cannot (Worbus P1; stage 2 M3, the rule To fix's album rows had): nothing that fetches. Open album,
 *   Wishlist (offered here, with a release group to wishlist) and Dismiss where the vocabulary offers it (a row this
 *   device holds); Retry, Try another source and Allow MP3 would be refused by lb-bot, silently (a downloads-off
 *   refusal raises no snackbar).
 */
internal fun fillRowButtons(
	described: List<FillButton>,
	lbBotOnly: Boolean,
	canOpen: Boolean,
	downloadsOn: Boolean,
	wishlistAvailable: Boolean,
	rgid: String
): List<FillButton> = when {
	lbBotOnly -> listOfNotNull(FillButton.OPEN_ALBUM.takeIf { canOpen })
	// B-650: "Download it anyway…" waits for its one confirmation, which is the album page's box's.
	downloadsOn -> described - FillButton.DOWNLOAD_ANYWAY
	else -> buildList {
		if (canOpen) add(FillButton.OPEN_ALBUM)
		if (wishlistAvailable && rgid.isNotBlank()) add(FillButton.WISHLIST)
		if (FillButton.DISMISS in described) add(FillButton.DISMISS)
	}
}

val FillButton.label: StringResource
	get() = when (this) {
		FillButton.CANCEL -> Res.string.action_cancel
		FillButton.RETRY -> Res.string.action_retry
		FillButton.TRY_ANOTHER -> Res.string.action_try_another_source
		FillButton.ALLOW_MP3 -> Res.string.action_allow_mp3_retry
		FillButton.WISHLIST -> Res.string.action_add_to_wishlist
		FillButton.OPEN_ALBUM -> Res.string.action_open_album
		FillButton.DISMISS -> Res.string.action_dismiss
		FillButton.DOWNLOAD_ANYWAY -> Res.string.action_download_anyway
	}

