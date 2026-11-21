package app.worbus.ui.screens.collection.components

import app.worbus.ui.screens.external.components.sourceFolderName
import app.worbus.ui.screens.collection.gapChosenSource
import app.worbus.ui.screens.collection.gapSelectedIndex
import app.worbus.ui.screens.collection.gapSelection
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_auto_pick
import worbus.composeapp.generated.resources.action_close
import worbus.composeapp.generated.resources.action_dismiss
import worbus.composeapp.generated.resources.action_find_sources
import worbus.composeapp.generated.resources.action_open_in_lbbot
import worbus.composeapp.generated.resources.action_recheck_album
import worbus.composeapp.generated.resources.action_search_again
import worbus.composeapp.generated.resources.action_wrong_edition
import worbus.composeapp.generated.resources.gap_added
import worbus.composeapp.generated.resources.gap_allow_mp3_request
import worbus.composeapp.generated.resources.gap_back
import worbus.composeapp.generated.resources.gap_banner_action
import worbus.composeapp.generated.resources.gap_for_missing_only
import worbus.composeapp.generated.resources.gap_from
import worbus.composeapp.generated.resources.gap_getting
import worbus.composeapp.generated.resources.gap_in_library
import worbus.composeapp.generated.resources.gap_measured_against
import worbus.composeapp.generated.resources.gap_request_tracks
import worbus.composeapp.generated.resources.gap_searching
import worbus.composeapp.generated.resources.gap_sources_best_first
import worbus.composeapp.generated.resources.gap_tap_to_fold
import worbus.composeapp.generated.resources.gap_tap_to_see
import worbus.composeapp.generated.resources.gap_tracks_missing_banner
import worbus.composeapp.generated.resources.info_gap_failed
import worbus.composeapp.generated.resources.info_no_sources
import worbus.composeapp.generated.resources.lbbot_fill_failed
import worbus.composeapp.generated.resources.lbbot_fill_needs_match
import worbus.composeapp.generated.resources.lbbot_fill_verified
import worbus.composeapp.generated.resources.request_cancel
import worbus.composeapp.generated.resources.request_leave_any_time
import worbus.composeapp.generated.resources.request_step_count
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.worbus.domain.manager.LbGap
import app.worbus.domain.manager.LbGapSource
import app.worbus.domain.manager.LbGapTrack
import app.worbus.icons.Icons
import app.worbus.icons.outlined.ArrowBack
import app.worbus.icons.outlined.Check
import app.worbus.icons.outlined.Close
import app.worbus.icons.outlined.Info
import app.worbus.icons.outlined.KeyboardArrowDown
import app.worbus.icons.outlined.Search
import app.worbus.ui.components.common.FillText
import app.worbus.ui.components.common.Pill
import app.worbus.ui.components.common.PillTone
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.SegmentedListItemDefaults
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.common.StatePill
import app.worbus.ui.components.common.gapPositionLabel
import app.worbus.ui.components.common.gapShowsDisc
import app.worbus.ui.components.common.gapTrackStateLabel
import app.worbus.ui.components.common.gapTrackTone
import app.worbus.ui.components.sheets.LbErrorLine
import app.worbus.ui.screens.collection.GapStage
import app.worbus.ui.screens.collection.viewmodels.GapBoxUi
import app.worbus.ui.screens.external.components.BusyLine
import app.worbus.ui.screens.external.components.RequestSteps
import app.worbus.ui.screens.external.components.SourceCards
import app.worbus.ui.util.Fold
import app.worbus.ui.util.rememberFoldMotion
import app.worbus.ui.screens.collection.gapAwaitingMatch
import app.worbus.ui.screens.collection.gapFetchCount
import app.worbus.domain.manager.WishlistWrite
import app.worbus.ui.screens.collection.GapAsk
import app.worbus.ui.screens.collection.GapAskSentence
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import worbus.composeapp.generated.resources.action_ask_fill_gaps
import worbus.composeapp.generated.resources.action_withdraw
import worbus.composeapp.generated.resources.gap_ask_sentence_wanted
import worbus.composeapp.generated.resources.wishlist_label_declined
import worbus.composeapp.generated.resources.wishlist_saved_off
import worbus.composeapp.generated.resources.wishlist_sentence_asked
import worbus.composeapp.generated.resources.wishlist_write_try_again
import app.worbus.ui.screens.clips.ClipOutcomeLines
import app.worbus.ui.screens.clips.PlayClipsButton
import app.worbus.ui.screens.collection.gapClipKey
import app.worbus.ui.screens.external.ClipPhase
import app.worbus.ui.screens.external.ClipState
import app.worbus.ui.screens.external.components.ClipControl
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import kotlinx.coroutines.flow.StateFlow
import worbus.composeapp.generated.resources.clips_source
import worbus.composeapp.generated.resources.gap_awaiting_match_notice

/*
 * navi-connect P4, round 2: the gaps box on the album page, which retired `GapFillSheet` (the owner's
 * storyboard D). What the sheet did and where each thing went:
 *
 * | The sheet                                         | The box                                          |
 * |---------------------------------------------------|--------------------------------------------------|
 * | the album, "9 of 12 in your library" and a bar    | the page itself; the box's line counts what is   |
 * |                                                   |   missing                                        |
 * | the tracklist with a pill on each absent track    | `Tracks`: only the missing ones, each with its   |
 * |                                                   |   pill (the page lists the rest)                 |
 * | "Measured against…", Wrong edition?               | `Tracks`' note, with Wrong edition? in it        |
 * | Find sources / Search again                       | Fill gaps (the line's button); Search again      |
 * |                                                   |   under the sources                              |
 * | the source rows, Show files, Download from here   | `Choosing`: the album box's radio cards, the     |
 * |                                                   |   listing on a tap, Request under the chosen one |
 * | Pick the best source for me                       | a quiet button under the sources                 |
 * | the status line and the per-track progress        | `Active`: the request box's steps and a bar      |
 * | Cancel                                            | `Active`'s Cancel request                        |
 * | Allow MP3                                         | "Allow MP3 for this request" where lb-bot says   |
 * |                                                   |   it would help                                  |
 * | Re-check, Open in lb-bot                          | `Tracks`' quiet buttons; `Attention`'s actions   |
 * | the hub-needs-restart line                        | no box (as the banner before it)                 |
 *
 * Which stage shows is `gapStage`'s; the box follows its content's height on the fold motion and
 * cross-fades between stage kinds, so nothing swaps at once.
 */

@Composable
fun GapBox(
	stage: GapStage,
	ui: GapBoxUi,
	gap: LbGap?,
	/** Wrong edition? where the hub can fix an album's match; null hides it. */
	onWrongEdition: (() -> Unit)?,
	/** lb-bot's own page for this album; null when the hub does not advertise lb-bot's address. */
	onOpenInLbBot: (() -> Unit)?,
	onToggle: () -> Unit,
	onFillGaps: () -> Unit,
	onBack: () -> Unit,
	onClose: () -> Unit,
	onSelect: (Int) -> Unit,
	onRequest: (LbGapSource) -> Unit,
	onAuto: () -> Unit,
	onSearchAgain: () -> Unit,
	onAllowMp3: () -> Unit,
	onCancel: () -> Unit,
	onRecheck: () -> Unit,
	onDismiss: () -> Unit,
	modifier: Modifier = Modifier,
	/** Worbus P1: the line's Fill gaps, gone while lb-bot cannot download ([gapFillOffered]). */
	fillOffered: Boolean = true,
	/** Gaps and clips: a clip on each missing track and Play clips over them; null where clips are not offered. */
	clips: GapBoxClips? = null,
	/** Gaps and clips: a non-admin's "Ask to fill the gaps" and where the ask stands; null where none is offered. */
	ask: GapBoxAsk? = null
) {
	val motion = rememberFoldMotion()
	// The missing songs stay drawn while the list folds away.
	var lastTracks by remember { mutableStateOf<GapStage.Tracks?>(null) }
	if (stage is GapStage.Tracks) lastTracks = stage
	val shape = RoundedCornerShape(20.dp)
	Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
		// B-231 (PROTOCOL §15.2): files waiting to be matched in lb-bot are lb-bot's, said above the
		// box, while the box itself still offers to fetch the tracks that are not downloaded.
		Fold(visible = onOpenInLbBot != null && gapAwaitingMatch(gap, stage, downloadsOn = fillOffered)) {
			Row(
				Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 6.dp),
				verticalAlignment = Alignment.CenterVertically
			) {
				Text(
					stringResource(Res.string.gap_awaiting_match_notice),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurface,
					modifier = Modifier.weight(1f)
				)
				onOpenInLbBot?.let { open ->
					TextButton(onClick = open) { Text(stringResource(Res.string.action_open_in_lbbot)) }
				}
			}
		}
		Column(
			Modifier
				.fillMaxWidth()
				.clip(shape)
				.background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.7f))
				.border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), shape)
				// The height follows the content, one stage to the next and within one (the list
				// unfolding, a card's files opening), on the fold's motion.
				.animateContentSize(motion.spatial<IntSize>())
		) {
			AnimatedContent(
				targetState = stage,
				// The line and its list are one kind (the header stays while the list unfolds); the
				// sources' three states share their header too. A progress tick never cross-fades.
				contentKey = { it.kind() },
				transitionSpec = {
					fadeIn(motion.effects()) togetherWith fadeOut(motion.effects()) using
						SizeTransform(clip = false) { _, _ -> snap() }
				},
				label = "gapStage"
			) { shown ->
				Column {
					when (shown) {
						GapStage.Absent -> Unit
						is GapStage.Folded, is GapStage.Tracks -> FoldContent(
							missing = (shown as? GapStage.Folded)?.missing ?: (shown as GapStage.Tracks).missing.size,
							open = shown is GapStage.Tracks,
							tracks = lastTracks,
							album = gap?.album.orEmpty(),
							onToggle = onToggle,
							onFillGaps = onFillGaps.takeIf { fillOffered },
							onWrongEdition = onWrongEdition,
							onRecheck = onRecheck,
							onOpenInLbBot = onOpenInLbBot,
							working = ui.working,
							clips = clips,
							ask = ask
						)
						GapStage.Loading -> Box(Modifier.padding(16.dp)) { BusyLine(stringResource(Res.string.gap_searching)) }
						GapStage.Searching, is GapStage.Choosing, is GapStage.NoSources -> SourcesContent(
							stage = shown,
							ui = ui,
							gap = gap,
							onBack = onBack,
							onClose = onClose,
							onSelect = onSelect,
							onRequest = onRequest,
							onAuto = onAuto,
							onSearchAgain = onSearchAgain,
							onAllowMp3 = onAllowMp3
						)
						is GapStage.Active -> ActiveContent(shown, ui, onCancel)
						is GapStage.Done -> DoneContent(shown)
						is GapStage.Failed -> RecoveryContent(
							pill = Pill(FillText.Res(Res.string.lbbot_fill_failed), PillTone.BAD),
							reason = shown.reason,
							actions = listOfNotNull(
								Res.string.action_search_again to onSearchAgain,
								(Res.string.gap_allow_mp3_request to onAllowMp3).takeIf { shown.mp3WouldHelp },
								Res.string.action_dismiss to onDismiss
							),
							working = ui.working
						)
						is GapStage.Attention -> RecoveryContent(
							pill = Pill(FillText.Res(Res.string.lbbot_fill_needs_match), PillTone.WARN),
							reason = shown.reason,
							actions = listOfNotNull(
								onOpenInLbBot?.let { Res.string.action_open_in_lbbot to it },
								Res.string.action_recheck_album to onRecheck,
								Res.string.action_dismiss to onDismiss
							),
							working = ui.working
						)
					}
					// Worbus P1: no error line while downloading is off: what failed was a way to fetch.
					if (ui.error != null && fillOffered) {
						Box(Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp)) { LbErrorLine(ui.error) }
					}
				}
			}
		}
		// Under the box, as the request box says it: the fill goes on without the page.
		Fold(visible = stage is GapStage.Active) {
			Text(
				stringResource(Res.string.request_leave_any_time),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				modifier = Modifier.padding(start = 4.dp, top = 8.dp)
			)
		}
	}
}

private fun GapStage.kind(): String = when (this) {
	is GapStage.Folded, is GapStage.Tracks -> "fold"
	GapStage.Searching, is GapStage.Choosing, is GapStage.NoSources -> "sources"
	else -> this::class.simpleName.orEmpty()
}

/** "3 tracks missing / Tap to see which", Fill gaps, the chevron; unfolded, the missing songs. */
@Composable
private fun FoldContent(
	missing: Int,
	open: Boolean,
	tracks: GapStage.Tracks?,
	album: String,
	onToggle: () -> Unit,
	/** Null: no Fill gaps (downloading is off); the line and its missing songs stay. */
	onFillGaps: (() -> Unit)?,
	onWrongEdition: (() -> Unit)?,
	onRecheck: () -> Unit,
	onOpenInLbBot: (() -> Unit)?,
	working: Boolean,
	clips: GapBoxClips?,
	ask: GapBoxAsk?
) {
	val motion = rememberFoldMotion()
	val turn by animateFloatAsState(if (open) 180f else 0f, motion.spatial(), label = "gapChevron")
	Row(
		Modifier.fillMaxWidth().clickable(onClick = onToggle).padding(start = 16.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
		verticalAlignment = Alignment.CenterVertically
	) {
		Icon(Icons.Outlined.Search, null, modifier = Modifier.size(20.dp))
		Column(Modifier.weight(1f).padding(start = 12.dp)) {
			Text(
				pluralStringResource(Res.plurals.gap_tracks_missing_banner, missing, missing),
				style = MaterialTheme.typography.titleSmall,
				fontWeight = FontWeight.SemiBold
			)
			Text(
				stringResource(if (open) Res.string.gap_tap_to_fold else Res.string.gap_tap_to_see),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
		}
		// Fill gaps stays beside the title, open or folded: always one tap (while lb-bot can download).
		if (onFillGaps != null) {
			Button(
				onClick = onFillGaps,
				shape = ContinuousCapsule,
				contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
				modifier = Modifier.heightIn(min = 36.dp)
			) {
				Text(stringResource(Res.string.gap_banner_action), style = MaterialTheme.typography.labelLarge)
			}
		}
		Icon(
			Icons.Outlined.KeyboardArrowDown,
			contentDescription = null,
			modifier = Modifier.padding(start = 6.dp).size(24.dp).rotate(turn)
		)
	}
	// A non-admin's ask and where it stands, on a line of its own under the title (fix round 1, finding 1: in the
	// header row the capsule left the title no width at a large font), folded or open: always composed (Ruling 24).
	if (ask != null) GapAskLine(ask)
	Fold(visible = open && tracks != null) {
		if (tracks != null) {
			Column {
				HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
				// Clips (stage B): Play clips heads the missing tracks it plays, for everyone, downloads or not.
				Fold(visible = clips != null && clips.ready && tracks.missing.isNotEmpty()) {
					PlayClipsButton(
						running = clips?.state?.let { it.walkCount != null && it.active } == true,
						onClick = { clips?.onPlayAll?.invoke() },
						modifier = Modifier.padding(top = 4.dp)
					)
				}
				MissingTracks(tracks.missing, clips)
				// Where the clips come from, folded in with Play clips (fix round 1, finding 5).
				Fold(visible = clips != null && clips.ready && tracks.missing.isNotEmpty()) {
					Text(
						stringResource(Res.string.clips_source),
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant,
						modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
					)
				}
				MeasuredNote(album, tracks.total, onWrongEdition)
				FlowRow(Modifier.padding(horizontal = 8.dp).padding(bottom = 6.dp)) {
					TextButton(onClick = onRecheck, enabled = !working) { Text(stringResource(Res.string.action_recheck_album)) }
					if (onOpenInLbBot != null) {
						TextButton(onClick = onOpenInLbBot) { Text(stringResource(Res.string.action_open_in_lbbot)) }
					}
				}
			}
		}
	}
}

/**
 * A missing track's row (gaps and clips, the owner's 2026-11-17 note: "the title rows should be expanded a bit
 * to not make it look clunky"): about the not-owned page's rows, a little less.
 */
object GapRowLayout {
	/** At least the clip control's 48 dp, with or without it. */
	val MinHeight: Dp = 48.dp
	/** Above and below the title (and the clip's outcome under it). */
	val VerticalPadding: Dp = 10.dp
	/** A long title takes a second line, then ends in an ellipsis. */
	const val TITLE_MAX_LINES: Int = 2

	/** The position column's least width: a bare position, and a disc-position ("2-15") at the default font size. */
	val NumberMinWidth: Dp = 28.dp
	val DiscNumberMinWidth: Dp = 40.dp
	/** Between the widest label and its title (the title column has no start padding of its own). */
	val NumberGap: Dp = 8.dp

	/**
	 * The position column's width (B-532): the old room, or the widest label plus [NumberGap] when the font is
	 * larger than that room (at font scale 2.0 "1-13" was wider than 40 dp and wrapped to "1-1 / 3", and the widest
	 * label sat against its title). Every row takes the same width, so the titles still line up. At the default
	 * font size the labels plus the gap (a disc-position about 27 + 8, a bare two-digit position about 14 + 8) are
	 * under the old room, so it is exactly 40 / 28 dp there; only a three-digit bare position outgrows 28.
	 */
	fun numberWidth(showDisc: Boolean, widestLabel: Dp): Dp =
		maxOf(if (showDisc) DiscNumberMinWidth else NumberMinWidth, widestLabel + NumberGap)

	/**
	 * [numberWidth] for the rows shown: the widest of their labels as [gapPositionLabel] prints them, measured by
	 * [measurePx] (the label's own text style, in pixels) and turned to dp by [pxToDp] (the current density, font
	 * scale included). Pure, so a fake measure tests which labels are measured and that the widest wins.
	 */
	fun numberColumnWidth(
		tracks: List<LbGapTrack>,
		showDisc: Boolean,
		measurePx: (String) -> Int,
		pxToDp: (Int) -> Dp
	): Dp = numberWidth(showDisc, pxToDp(tracks.maxOfOrNull { measurePx(gapPositionLabel(it, showDisc)) } ?: 0))
}

/** A non-admin's gaps ask (gaps and clips, 2026-11-17, Task A2); `gapAsk` decides [state]. */
class GapBoxAsk(
	val state: GapAsk,
	/** lb-bot's last refusal of an ask or a withdraw from this box (`asks_limit`, ...), said until the next write. */
	val refusal: WishlistWrite.Refused?,
	/** A write is on its way. */
	val working: Boolean,
	val onAsk: () -> Unit,
	val onWithdraw: () -> Unit
)

/**
 * The ask's line: lb-bot's refusal in its words, then where the ask stands ("Asked. An admin of this server
 * decides.", "On the list. The server is looking for the missing tracks.", "Declined" and the admin's note),
 * with Withdraw for the asker's own row. Always composed, empty when there is nothing to say, so a line
 * appearing is a change inside an existing polite live region, which TalkBack speaks (the asks lane's Ruling 24).
 */
@Composable
private fun GapAskLine(ask: GapBoxAsk) {
	val refused = ask.refusal?.let { it.message.ifBlank { stringResource(Res.string.wishlist_write_try_again) } }
	val sentence = when (ask.state.sentence) {
		GapAskSentence.ASKED -> Res.string.wishlist_sentence_asked
		GapAskSentence.WANTED -> Res.string.gap_ask_sentence_wanted
		GapAskSentence.SAVED_OFF -> Res.string.wishlist_saved_off
		null -> null
	}?.let { stringResource(it) }
	val declined = if (ask.state.declined) stringResource(Res.string.wishlist_label_declined) else null
	val lines = listOfNotNull(refused, sentence, declined, ask.state.note.ifBlank { null })
	// Kept while the words fold away, so they do not empty first.
	var said by remember { mutableStateOf(lines) }
	if (lines.isNotEmpty()) said = lines
	Column(Modifier.fillMaxWidth().padding(start = 48.dp, end = 10.dp)) {
		// "Ask to fill the gaps": the title above keeps its row; the capsule grows rather than clips at a large font.
		Fold(visible = ask.state.askOffered) {
			Button(
				onClick = ask.onAsk,
				enabled = !ask.working,
				shape = ContinuousCapsule,
				contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
				modifier = Modifier.padding(bottom = 10.dp).heightIn(min = 36.dp)
			) {
				Text(stringResource(Res.string.action_ask_fill_gaps), style = MaterialTheme.typography.labelLarge)
			}
		}
		Row(verticalAlignment = Alignment.CenterVertically) {
			// The live node is always there; what it says folds in and out inside it, so a line arriving late (the
			// wishlist read, a decision) fades in and is a change TalkBack speaks.
			Column(Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 1.dp)) {
				Fold(visible = lines.isNotEmpty()) {
					Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
						said.forEach { line ->
							Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
						}
					}
				}
			}
			Fold(visible = ask.state.withdraw) {
				TextButton(onClick = ask.onWithdraw, enabled = !ask.working) { Text(stringResource(Res.string.action_withdraw)) }
			}
		}
	}
}

/** Clips on the gaps box's missing tracks (gaps and clips, 2026-11-17); null where clips are not offered. */
class GapBoxClips(
	val state: ClipState,
	/**
	 * The lengths' read has settled (`ClipRows.ready`): until then each row keeps its control's place, empty, and
	 * Play clips waits, so no clip goes without its length; then they fade in (fix round 1, finding 5).
	 */
	val ready: Boolean,
	val progress: StateFlow<Float>,
	/** The rows the clips play ([gapClipKey]), in their order: a row is its index here. */
	val keys: List<String>,
	val onClip: (Int) -> Unit,
	val onPlayAll: () -> Unit
)

@Composable
private fun MissingTracks(tracks: List<LbGapTrack>, clips: GapBoxClips?) {
	// B-071: a multi-disc gap numbers its rows "2-1", because the positions alone repeat.
	val showDisc = gapShowsDisc(tracks)
	// B-532: sized from the widest label at the current font scale, measured with the label's own style.
	val labelStyle = MaterialTheme.typography.bodySmall
	val measurer = rememberTextMeasurer()
	val density = LocalDensity.current
	val numberWidth = remember(tracks, showDisc, labelStyle, density) {
		GapRowLayout.numberColumnWidth(
			tracks,
			showDisc,
			measurePx = { measurer.measure(it, labelStyle, softWrap = false, maxLines = 1).size.width },
			pxToDp = { with(density) { it.toDp() } }
		)
	}
	val motion = rememberFoldMotion()
	// The clip control's 48 dp node carries its own room at the end.
	Column(Modifier.padding(start = 16.dp, end = if (clips != null) 4.dp else 16.dp, top = 4.dp, bottom = 4.dp)) {
		tracks.forEach { track ->
			// The row's clip by its key: the box draws what it last drew while the rows move under a poll.
			val row = clips?.keys?.indexOf(gapClipKey(track))?.takeIf { it >= 0 }
			val phase = clips?.let { c -> row?.let { r -> c.state.takeIf { it.row == r }?.phase } ?: ClipPhase.IDLE }
			Row(
				Modifier.fillMaxWidth().heightIn(min = GapRowLayout.MinHeight),
				verticalAlignment = Alignment.CenterVertically
			) {
				Text(
					gapPositionLabel(track, showDisc),
					style = labelStyle,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					softWrap = false,
					maxLines = 1,
					modifier = Modifier.width(numberWidth)
				)
				Column(Modifier.weight(1f).padding(vertical = GapRowLayout.VerticalPadding)) {
					Text(
						track.title,
						style = MaterialTheme.typography.bodyMedium,
						fontWeight = FontWeight.Medium,
						maxLines = GapRowLayout.TITLE_MAX_LINES,
						overflow = TextOverflow.Ellipsis
					)
					// Clips (stage B): the outcome, folded in under the title and said once, as on the not-owned page.
					if (phase != null) ClipOutcomeLines(phase)
				}
				StatePill(
					Pill(
						gapTrackStateLabel(track.state)?.let { FillText.Res(it) }
							?: FillText.Raw(track.state.replace('_', ' ')),
						gapTrackTone(track.state)
					),
					modifier = Modifier.padding(start = 8.dp)
				)
				if (clips != null && phase != null) {
					// The control's place is kept from the start, so a title does not re-wrap when it arrives; a row the
					// clips have not caught up with yet (a frame, between a poll and its rows) keeps it empty.
					Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
						// The plain one, not the row's scoped overload (this Box sits in the row).
						androidx.compose.animation.AnimatedVisibility(
							visible = clips.ready && row != null,
							enter = fadeIn(motion.effects()),
							exit = fadeOut(motion.effects())
						) {
							row?.let { r ->
								ClipControl(phase = phase, progress = clips.progress, title = track.title, onClick = { clips.onClip(r) })
							}
						}
					}
				}
			}
		}
	}
}

/**
 * Which release the count comes from: lb-bot measures the gap against the album's own MusicBrainz
 * tag, so a library tagged as a 17-track deluxe reports 17 slots when every pressing on offer has 12.
 * Wrong edition? is the remedy when that release is the wrong one; no download fixes it.
 */
@Composable
private fun MeasuredNote(album: String, total: Int, onWrongEdition: (() -> Unit)?) {
	if (total <= 0) return
	Row(Modifier.padding(horizontal = 16.dp).padding(top = 2.dp, bottom = 4.dp), verticalAlignment = Alignment.Top) {
		Icon(Icons.Outlined.Info, null, modifier = Modifier.padding(top = 1.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
		val note = stringResource(Res.string.gap_measured_against, album, total)
		val wrong = stringResource(Res.string.action_wrong_edition)
		Text(
			buildAnnotatedString {
				append(note)
				if (onWrongEdition != null) {
					append(" ")
					withStyle(SpanStyle(textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium)) { append(wrong) }
				}
			},
			style = MaterialTheme.typography.bodySmall,
			color = MaterialTheme.colorScheme.onSurfaceVariant,
			modifier = Modifier
				.padding(start = 8.dp)
				.then(if (onWrongEdition != null) Modifier.clickable(onClickLabel = wrong, onClick = onWrongEdition) else Modifier)
		)
	}
}

/** Find sources for the missing tracks: searching, the ranked cards, or nothing found. */
@Composable
private fun SourcesContent(
	stage: GapStage,
	ui: GapBoxUi,
	gap: LbGap?,
	onBack: () -> Unit,
	onClose: () -> Unit,
	onSelect: (Int) -> Unit,
	onRequest: (LbGapSource) -> Unit,
	onAuto: () -> Unit,
	onSearchAgain: () -> Unit,
	onAllowMp3: () -> Unit
) {
	val missing = gapFetchCount(gap)
	Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
		IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, stringResource(Res.string.gap_back), Modifier.size(20.dp)) }
		Column(Modifier.weight(1f)) {
			Text(stringResource(Res.string.action_find_sources), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
			if (missing > 0) {
				Text(
					pluralStringResource(Res.plurals.gap_for_missing_only, missing, missing),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		IconButton(onClick = onClose) { Icon(Icons.Outlined.Close, stringResource(Res.string.action_close), Modifier.size(20.dp)) }
	}
	HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
	val motion = rememberFoldMotion()
	AnimatedContent(
		targetState = stage,
		contentKey = { it::class },
		transitionSpec = {
			fadeIn(motion.effects()) togetherWith fadeOut(motion.effects()) using SizeTransform(clip = false) { _, _ -> snap() }
		},
		label = "gapSources"
	) { shown ->
		Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
			when (shown) {
				is GapStage.Choosing -> {
					Text(
						pluralStringResource(Res.plurals.gap_sources_best_first, shown.sources.size, shown.sources.size).uppercase(),
						style = MaterialTheme.typography.labelMedium,
						fontWeight = FontWeight.Bold,
						color = MaterialTheme.colorScheme.onSurfaceVariant,
						modifier = Modifier.padding(start = 4.dp)
					)
					val chosen = gapChosenSource(shown.sources, ui.selectedId)
					SourceCards(
						sources = shown.sources,
						selected = gapSelectedIndex(shown.sources, ui.selectedId),
						enabled = !ui.working,
						onSelect = { index -> gapSelection(shown.sources, index)?.let(onSelect) },
						// A gap's folder holds the album; there is no "every file" to ask for.
						onRequestAll = onRequest,
						listingFor = { ui.listings[it.id] },
						// Request sits right under the chosen card, as the storyboard has it; with no
						// safe preselection there is none until a card is tapped (a tap is consent).
						belowSelected = {
							Button(
								onClick = { chosen?.let(onRequest) },
								enabled = chosen != null && !ui.working,
								shape = ContinuousCapsule,
								modifier = Modifier.fillMaxWidth().padding(top = 8.dp).height(48.dp)
							) {
								Text(
									pluralStringResource(Res.plurals.gap_request_tracks, missing.coerceAtLeast(1), missing.coerceAtLeast(1)),
									fontWeight = FontWeight.SemiBold
								)
							}
						}
					)
					if (gap?.mp3WouldHelp == true && gap.allowMp3.not()) {
						OutlinedButton(onClick = onAllowMp3, enabled = !ui.working, shape = ContinuousCapsule, modifier = Modifier.fillMaxWidth()) {
							Text(stringResource(Res.string.gap_allow_mp3_request))
						}
					}
					FlowRow {
						TextButton(onClick = onSearchAgain, enabled = !ui.working) { Text(stringResource(Res.string.action_search_again)) }
						TextButton(onClick = onAuto, enabled = !ui.working) { Text(stringResource(Res.string.action_auto_pick)) }
					}
				}
				is GapStage.NoSources -> {
					Text(
						shown.reason.ifBlank { stringResource(Res.string.info_no_sources) },
						style = MaterialTheme.typography.bodyMedium
					)
					if (shown.mp3WouldHelp) {
						Button(onClick = onAllowMp3, enabled = !ui.working, shape = ContinuousCapsule, modifier = Modifier.fillMaxWidth()) {
							Text(stringResource(Res.string.gap_allow_mp3_request))
						}
					}
					OutlinedButton(onClick = onSearchAgain, enabled = !ui.working, shape = ContinuousCapsule, modifier = Modifier.fillMaxWidth()) {
						Text(stringResource(Res.string.action_search_again))
					}
				}
				else -> BusyLine(
					gap?.sourceTask?.current?.ifBlank { null } ?: stringResource(Res.string.gap_searching)
				)
			}
		}
	}
}

/** "Getting 3 tracks / FLAC · from <folder>", the bar, the steps, Cancel request. */
@Composable
private fun ActiveContent(stage: GapStage.Active, ui: GapBoxUi, onCancel: () -> Unit) {
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		Box(
			Modifier.clip(ContinuousCapsule).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 10.dp, vertical = 6.dp)
		) {
			CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondaryContainer)
		}
		Column(Modifier.weight(1f).padding(start = 12.dp)) {
			Text(
				pluralStringResource(Res.plurals.gap_getting, stage.wanted, stage.wanted),
				style = MaterialTheme.typography.titleSmall,
				fontWeight = FontWeight.SemiBold
			)
			val source = ui.fetched
			if (source != null) {
				val folder = sourceFolderName(source.folder, source.peer)
				Text(
					listOfNotNull(source.format.ifBlank { null }, stringResource(Res.string.gap_from, folder)).joinToString(" · "),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis
				)
			}
		}
		if (stage.wanted > 0) {
			Text(
				stringResource(Res.string.request_step_count, stage.done, stage.wanted),
				style = MaterialTheme.typography.labelMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
		}
	}
	HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
	Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
		val motion = rememberFoldMotion()
		// The bar eases to each value, never snaps.
		val progress by animateFloatAsState(
			if (stage.wanted > 0) stage.done.toFloat() / stage.wanted else 0f,
			motion.spatial(),
			label = "gapProgress"
		)
		LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
		RequestSteps(stage.steps)
		if (stage.failed > 0) {
			Text(
				stringResource(Res.string.info_gap_failed, stage.failed),
				style = MaterialTheme.typography.labelSmall,
				color = MaterialTheme.colorScheme.error
			)
		}
		OutlinedButton(onClick = onCancel, enabled = !ui.working, shape = ContinuousCapsule) {
			Text(stringResource(Res.string.request_cancel))
		}
	}
}

/** The result row the finish folds down to, before the box folds away. */
@Composable
private fun DoneContent(stage: GapStage.Done) {
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
		StatePill(Pill(FillText.Res(Res.string.lbbot_fill_verified), PillTone.GOOD))
		Column(Modifier.weight(1f).padding(start = 12.dp)) {
			Text(
				pluralStringResource(Res.plurals.gap_added, stage.added, stage.added),
				style = MaterialTheme.typography.titleSmall,
				fontWeight = FontWeight.SemiBold
			)
			if (stage.total > 0) {
				Text(
					stringResource(Res.string.gap_in_library, stage.present, stage.total),
					style = MaterialTheme.typography.bodySmall,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		Icon(Icons.Outlined.Check, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
	}
}

/** A fill that failed or waits on lb-bot: why, in lb-bot's words, and a row per way on. */
@Composable
private fun RecoveryContent(
	pill: Pill,
	reason: String,
	actions: List<Pair<org.jetbrains.compose.resources.StringResource, () -> Unit>>,
	working: Boolean
) {
	Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		StatePill(pill)
		if (reason.isNotBlank()) {
			Text(reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
			actions.forEachIndexed { index, (label, onClick) ->
				SegmentedListItem(
					onClick = onClick,
					enabled = !working,
					shapes = segmentedShapes(index = index, count = actions.size),
					colors = SegmentedListItemDefaults.segmentedColors(
						containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
						disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
					)
				) {
					Text(stringResource(label))
				}
			}
		}
	}
}
