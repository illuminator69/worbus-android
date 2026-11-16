package app.worbus.ui.screens.artist.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import app.worbus.ui.components.sheets.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_close
import worbus.composeapp.generated.resources.action_get_artist
import worbus.composeapp.generated.resources.get_artist_add
import worbus.composeapp.generated.resources.get_artist_added
import worbus.composeapp.generated.resources.get_artist_failed
import worbus.composeapp.generated.resources.get_artist_line
import worbus.composeapp.generated.resources.get_artist_max
import worbus.composeapp.generated.resources.get_artist_progress
import app.worbus.domain.manager.LbBotManager
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Check
import app.worbus.ui.components.common.RemoteCoverArt
import app.worbus.ui.screens.artist.GET_ARTIST_MAX
import app.worbus.ui.screens.artist.GetArtistItem
import app.worbus.ui.screens.artist.GetArtistResult
import app.worbus.ui.screens.artist.addOneByOne
import app.worbus.ui.screens.artist.getArtistSelection
import app.worbus.ui.screens.artist.toggleGetArtist
import app.worbus.ui.screens.external.components.releaseTypeName

/*
 * Discovery stage 2, Task A4: "Get this artist" on both artist pages. A button (where the hub carries the
 * wishlist and the artist has albums the library lacks) opens a sheet of those releases, built like the
 * custom radio's picker: a cover with a ring and a check when chosen, the rest dimmed once twenty are
 * chosen. Add puts them on the wishlist one at a time with a bar, and says how it went once, at the end.
 * The rules are `GetArtist.kt`'s. The run lives with the page, not the sheet: closing the sheet mid-run
 * lets it finish, and opening it again shows where it is.
 */

/** The picker and its run, kept by the page (the sheet comes and goes). */
@Stable
private class GetArtistRun {
	var open by mutableStateOf(false)
	var items by mutableStateOf<List<GetArtistItem>>(emptyList())
	var checked by mutableStateOf<Set<String>>(emptySet())
	var running by mutableStateOf(false)
	var done by mutableIntStateOf(0)
	var total by mutableIntStateOf(0)
	var result by mutableStateOf<GetArtistResult?>(null)
}

/**
 * The button, and the sheet it opens. [items] are the releases the library lacks (`getArtistItems`);
 * [lbPlays] ListenBrainz's plays by release group, for the order, null without an answer. Absent
 * (nothing drawn) without the wishlist or with nothing missing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GetArtistAction(
	artistName: String,
	items: List<GetArtistItem>,
	lbPlays: Map<String, Long>?,
	modifier: Modifier = Modifier
) {
	val lbBot = koinInject<LbBotManager>()
	val run = remember { GetArtistRun() }
	val scope = rememberCoroutineScope()
	if (!lbBot.isConfigured || !lbBot.supportsWishlist) return
	if (items.isEmpty() && !run.running && !run.open) return

	OutlinedButton(
		onClick = {
			if (!run.running) {
				// A fresh pick each time it opens after a run ended: the list has moved since.
				val selection = getArtistSelection(items, lbPlays)
				run.items = selection.items
				run.checked = selection.checked
				run.result = null
			}
			run.open = true
		},
		modifier = modifier.padding(horizontal = 16.dp)
	) {
		Text(
			if (run.running) stringResource(Res.string.get_artist_progress, run.done, run.total)
			else stringResource(Res.string.action_get_artist)
		)
	}

	if (!run.open) return
	ModalBottomSheet(onDismissRequest = { run.open = false }) {
		Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 16.dp)) {
			Text(
				stringResource(Res.string.action_get_artist),
				style = MaterialTheme.typography.titleLarge,
				fontWeight = FontWeight.Bold,
				modifier = Modifier.padding(horizontal = 20.dp)
			)
			Text(
				stringResource(Res.string.get_artist_line),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
			)
			val full = run.checked.size >= GET_ARTIST_MAX
			if (full && !run.running && run.result == null) {
				Text(
					stringResource(Res.string.get_artist_max, GET_ARTIST_MAX),
					style = MaterialTheme.typography.labelLarge,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.padding(horizontal = 20.dp)
				)
			}
			LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp).padding(top = 8.dp)) {
				items(run.items, key = { it.rgid }) { item ->
					val isChecked = item.rgid in run.checked
					PickRow(
						item = item,
						checked = isChecked,
						dimmed = full && !isChecked,
						enabled = !run.running && run.result == null && !(full && !isChecked),
						onClick = { run.checked = toggleGetArtist(run.checked, item.rgid) }
					)
				}
			}
			val result = run.result
			when {
				run.running -> Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
					Text(stringResource(Res.string.get_artist_progress, run.done, run.total))
					LinearProgressIndicator(
						progress = { if (run.total == 0) 0f else run.done.toFloat() / run.total },
						modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
						drawStopIndicator = {}
					)
				}
				result != null -> Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
					// One sentence for the whole run, never one per album.
					val sentence = pluralStringResource(Res.plurals.get_artist_added, result.added, result.added) +
						if (result.failed > 0) " " + pluralStringResource(Res.plurals.get_artist_failed, result.failed, result.failed) else ""
					Text(sentence, style = MaterialTheme.typography.bodyLarge)
					Button(
						onClick = { run.open = false },
						modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
						shape = RoundedCornerShape(26.dp)
					) { Text(stringResource(Res.string.action_close)) }
				}
				else -> Button(
					onClick = {
						val chosen = run.items.filter { it.rgid in run.checked }
						run.running = true
						run.done = 0
						run.total = chosen.size
						scope.launch {
							try {
								run.result = addOneByOne(
									chosen,
									add = { lbBot.wishlistAdd(it.rgid, artistName, it.title) != null },
									onProgress = { done, _ -> run.done = done }
								)
							} finally {
								run.running = false
							}
						}
					},
					enabled = run.checked.isNotEmpty(),
					modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
					shape = RoundedCornerShape(26.dp)
				) {
					Text(pluralStringResource(Res.plurals.get_artist_add, run.checked.size, run.checked.size))
				}
			}
		}
	}
}

/** One release: its cover with a ring and a check when chosen (the custom radio's PickTile), its line. */
@Composable
private fun PickRow(item: GetArtistItem, checked: Boolean, dimmed: Boolean, enabled: Boolean, onClick: () -> Unit) {
	val ring by animateColorAsState(if (checked) MaterialTheme.colorScheme.primary else Color.Transparent, label = "ring")
	val alpha by animateFloatAsState(if (dimmed) 0.38f else 1f, label = "dim")
	Row(
		Modifier
			.fillMaxWidth()
			.alpha(alpha)
			.semantics { selected = checked }
			.clickable(enabled = enabled, role = Role.Checkbox, onClick = onClick)
			.padding(horizontal = 16.dp, vertical = 6.dp),
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.spacedBy(14.dp)
	) {
		Box {
			Box(Modifier.size(62.dp).border(3.dp, ring, RoundedCornerShape(12.dp)).padding(4.dp)) {
				RemoteCoverArt(
					url = LbBotManager.caaCoverUrl(item.rgid).ifBlank { null },
					modifier = Modifier.size(54.dp),
					shape = RoundedCornerShape(9.dp),
					placeholderName = item.title
				)
			}
			if (checked) {
				Box(
					Modifier.align(Alignment.TopEnd).size(22.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
					contentAlignment = Alignment.Center
				) {
					Icon(Icons.Outlined.Check, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
				}
			}
		}
		Column(Modifier.weight(1f)) {
			Text(item.title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
			val line = listOfNotNull(releaseTypeName(item.type), item.year.takeIf { it.isNotBlank() }).joinToString(" · ")
			Text(line, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
		}
	}
}
