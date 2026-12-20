package app.worbus.ui.screens.external.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_download_all_files
import worbus.composeapp.generated.resources.action_show_files
import worbus.composeapp.generated.resources.info_source_artist_unverified
import worbus.composeapp.generated.resources.info_source_complete
import worbus.composeapp.generated.resources.info_source_files_unexpanded
import worbus.composeapp.generated.resources.info_source_matches_album
import worbus.composeapp.generated.resources.info_source_more_files
import worbus.composeapp.generated.resources.info_source_partial
import worbus.composeapp.generated.resources.info_source_recommended
import worbus.composeapp.generated.resources.info_source_wrong_album
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import app.worbus.domain.manager.LbGapSource
import app.worbus.domain.manager.LbSourceFiles
import app.worbus.domain.manager.sourceExtras
import app.worbus.ui.components.common.FillText
import app.worbus.ui.components.common.Pill
import app.worbus.ui.components.common.PillTone
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.SegmentedListItemDefaults
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.common.StatePill
import app.worbus.ui.components.sheets.SourceFileList
import app.worbus.ui.components.sheets.SourceMetaLine
import app.worbus.ui.util.Fold
import app.worbus.ui.util.rememberFoldMotion

/**
 * B-418 (the owner's re-walk, 2026-11-13): a source card's name, the folder's own. Its last path component;
 * when that is only a disc or format subfolder ("CD1", "Disc 2", "FLAC", "320"), the folder above it too
 * ("Debut (Live) / CD1"), since twenty cards named "CD1" cannot be told apart. Review L9: past EVERY such
 * subfolder ("Album / CD1 / FLAC", it lost the album), and never a Soulseek share root (`@@abcde`, a token,
 * not a name). No folder at all: the peer, as before.
 *
 * What lb-bot sends: the album sources (`GET /api/album/sources`) are an admin route, with the folder as
 * slskd reported it; a gap's sources ride `GET /api/gaps/<id>`, which any signed-in user may read, and no
 * role shortens its `folder` there or in the hub's projection of `/lb/gap`, so a non-admin gets the same
 * path and the same name.
 */
fun sourceFolderName(folder: String, peer: String): String {
	val parts = folder.split('\\', '/').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("@@") }
	if (parts.isEmpty()) return peer
	val generic = parts.takeLastWhile { GENERIC_SUBFOLDER.matches(it) }
	val named = parts.getOrNull(parts.size - generic.size - 1)
	return (listOfNotNull(named) + generic).joinToString(" / ")
}

/** A subfolder named for a disc, a side or a format, not for the album. */
private val GENERIC_SUBFOLDER = Regex(
	"(?i)((cd|disc|disk|side|vol(ume)?\\.?)[ _.-]*[0-9a-d]{1,2}|flac|mp3|aac|m4a|ogg|opus|wav|alac|v0|v2|320|256|192|24[ -]?bit|16[ -]?bit|hi-?res|scans?|artwork|covers?)"
)

/**
 * The ranked candidates, as radio cards (P4; they were `MissingAlbumSheet`'s `AlbumSources`).
 *
 * Every card answers three questions in order of how badly getting them wrong hurts: is this the
 * right *album*, does it have all the *tracks*, and is it the right *quality*. The album verdict is
 * on every card because it is the only one whose failure is silent: a partial download is obvious
 * afterwards, the wrong record is not. A folder with no artist evidence says so in the error role:
 * lb-bot will not fetch it unattended, and a tap here is consent.
 *
 * Tapping a card selects it and opens its file listing; the highlight eases from the old card to the
 * new one (the owner's note on the first build: it switched instantly). The selected card carries the second
 * action when its folder holds more than the album (B-084, [sourceExtras]); the first ("Request this
 * album" in the request box, "Request N tracks" in the gaps box) is the caller's, drawn right under the
 * chosen card through [belowSelected].
 */
@Composable
fun SourceCards(
	sources: List<LbGapSource>,
	selected: Int?,
	enabled: Boolean,
	onSelect: (Int) -> Unit,
	/** "Download all M files": every audio file in that card's folder. */
	onRequestAll: (LbGapSource) -> Unit,
	/** The folder listing fetched for a card, where the route does not carry it (a gap's). */
	listingFor: (LbGapSource) -> LbSourceFiles? = { null },
	/** Drawn right under the chosen card: both boxes put their Request button there. */
	belowSelected: (@Composable () -> Unit)? = null
) {
	val motion = rememberFoldMotion()
	Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
		sources.forEachIndexed { index, source ->
			val isSelected = index == selected
			// One eased fraction for everything the selection changes (the card's tone, its outline),
			// so choosing another card moves the highlight across rather than switching it.
			val chosen by animateFloatAsState(
				if (isSelected) 1f else 0f,
				motion.effects(),
				label = "sourceCardSelected"
			)
			val high = MaterialTheme.colorScheme.surfaceContainerHigh
			val container = lerp(high, MaterialTheme.colorScheme.surfaceContainerHighest, chosen)
			val outline = MaterialTheme.colorScheme.primary.copy(alpha = chosen)
			// Each card stands alone, fully rounded, so the outline follows the card's own edge.
			val shapes = segmentedShapes(index = 0, count = 1)
			SegmentedListItem(
				selected = isSelected,
				onClick = { onSelect(index) },
				enabled = enabled,
				shapes = shapes,
				// Every card stays on a surface role, where the lines' own colours (the verdict in
				// primary, a warning in error) were made to sit: a selection colour under them failed
				// contrast on a red cover (seen on the AVD). The chosen card is a step lighter and
				// outlined in primary, so it is told by more than its radio.
				colors = SegmentedListItemDefaults.segmentedColors(
					containerColor = container,
					disabledContainerColor = container,
					disabledContentColor = MaterialTheme.colorScheme.onSurface,
					selectedContainerColor = container
				),
				modifier = Modifier.border(2.dp, outline, shapes.shape),
				leadingContent = {
					RadioButton(selected = isSelected, onClick = null, enabled = enabled)
				}
			) {
				SourceCardBody(source, listingFor(source), isSelected, enabled, onRequestAll)
			}
			if (belowSelected != null) {
				Fold(visible = isSelected) { belowSelected() }
			}
		}
	}
}

@Composable
private fun SourceCardBody(
	source: LbGapSource,
	listing: LbSourceFiles?,
	selected: Boolean,
	enabled: Boolean,
	onRequestAll: (LbGapSource) -> Unit
) {
	// The card grows by itself when it is chosen (its file listing opens), so the cards under it
	// move down with the height rather than jumping.
	val motion = rememberFoldMotion()
	Column(
		Modifier.animateContentSize(motion.spatial<IntSize>()).padding(vertical = 4.dp),
		verticalArrangement = Arrangement.spacedBy(2.dp)
	) {
		val recommended = stringResource(Res.string.info_source_recommended)
		val pills = listOfNotNull(
			Pill(FillText.Raw(recommended), PillTone.OK).takeIf { source.recommended },
			source.format.takeIf { it.isNotBlank() }?.let { Pill(FillText.Raw(it), PillTone.NEUTRAL) }
		)
		if (pills.isNotEmpty()) {
			FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
				pills.forEach { StatePill(it) }
			}
		}
		Text(
			sourceFolderName(source.folder, source.peer),
			style = MaterialTheme.typography.bodyMedium,
			fontWeight = FontWeight.Medium,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis
		)
		Text(
			coverageText(source),
			style = MaterialTheme.typography.bodySmall,
			color = if (source.coverageFull) MaterialTheme.colorScheme.onSurface
			else MaterialTheme.colorScheme.onSurfaceVariant
		)
		// The verdict that would have caught the self-titled album.
		Text(
			if (source.albumMatchOk) stringResource(Res.string.info_source_matches_album)
			else stringResource(Res.string.info_source_wrong_album),
			style = MaterialTheme.typography.labelMedium,
			fontWeight = FontWeight.Medium,
			color = if (source.albumMatchOk) MaterialTheme.colorScheme.primary
			else MaterialTheme.colorScheme.error
		)
		// No artist evidence in the folder (lb-bot's artistVerified). lb-bot will not
		// fetch it unattended, and a tap here is consent — so the card must say so.
		if (!source.artistVerified) {
			Text(
				stringResource(Res.string.info_source_artist_unverified),
				style = MaterialTheme.typography.labelMedium,
				color = MaterialTheme.colorScheme.error
			)
		}
		SourceMetaLine(listOf(source.peer.takeIf { it.isNotBlank() }?.let { "@$it" }, source.bitrate, source.size))
		if (source.flags.isNotEmpty()) {
			Text(
				source.flags.joinToString(" • "),
				style = MaterialTheme.typography.labelSmall,
				color = MaterialTheme.colorScheme.error
			)
		}
		// The listing rides along with this route on purpose — it is a one-shot read, and
		// these rows are the evidence.
		// A gap's listing is fetched when its card is chosen; the album picker's rides along.
		val files = listing?.files ?: source.files
		if (selected && files.isNotEmpty()) {
			if (listing != null && !listing.expanded) {
				Text(
					stringResource(Res.string.info_source_files_unexpanded),
					style = MaterialTheme.typography.labelSmall,
					color = MaterialTheme.colorScheme.error
				)
			}
			SourceFileList(files, listing?.filesTruncated ?: source.filesTruncated)
		} else if (!selected && (files.isNotEmpty() || source.fileCount > 0)) {
			Text(
				stringResource(Res.string.action_show_files, files.size.takeIf { it > 0 } ?: source.fileCount),
				style = MaterialTheme.typography.labelSmall,
				color = MaterialTheme.colorScheme.primary
			)
		}
		// B-650: a folder named as other versions has one action, "Download it anyway…" (the box's button),
		// which already asks for every file in it; "Download all" would be a second way to the same refusal.
		val extras = sourceExtras(source).takeUnless { source.otherVersions }
		if (selected && extras != null) {
			// lb-bot's count, never one worked out from the listing above.
			Text(
				pluralStringResource(Res.plurals.info_source_more_files, extras.more, extras.more),
				style = MaterialTheme.typography.bodySmall,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
			TextButton(
				onClick = { onRequestAll(source) },
				enabled = enabled,
				// The quieter of the card's two actions, in the muted colour.
				colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
			) {
				Text(pluralStringResource(Res.plurals.action_download_all_files, extras.all, extras.all))
			}
		}
	}
}

/**
 * "All 12 tracks" / "9 of 12 tracks".
 *
 * lb-bot's own `coverage` string is used when it has one — the album picker sends
 * a pre-formatted label — and the counts are the fallback. Both come from pairing
 * the folder against the canonical tracklist, never from counting files.
 */
@Composable
private fun coverageText(source: LbGapSource): String {
	val have = source.coverageDetail.haveTracks
	val total = source.coverageDetail.totalTracks
	return when {
		total > 0 && have >= total -> stringResource(Res.string.info_source_complete, total)
		total > 0 -> stringResource(Res.string.info_source_partial, have, total)
		else -> source.coverage
	}
}
