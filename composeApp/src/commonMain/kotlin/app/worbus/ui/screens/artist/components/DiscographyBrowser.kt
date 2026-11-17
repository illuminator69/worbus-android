package app.worbus.ui.screens.artist.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_rescan_discography
import worbus.composeapp.generated.resources.discography_chip
import worbus.composeapp.generated.resources.discography_matched_missing
import worbus.composeapp.generated.resources.discography_matched_owned
import worbus.composeapp.generated.resources.discography_matched_partly
import worbus.composeapp.generated.resources.discography_none_match
import worbus.composeapp.generated.resources.discography_of_total
import worbus.composeapp.generated.resources.discography_ownership
import worbus.composeapp.generated.resources.discography_sort_most_played
import worbus.composeapp.generated.resources.discography_sort_newest
import worbus.composeapp.generated.resources.discography_sort_oldest
import worbus.composeapp.generated.resources.discography_sort_title
import worbus.composeapp.generated.resources.discography_sort_lb_popular
import worbus.composeapp.generated.resources.option_all
import worbus.composeapp.generated.resources.release_missing
import worbus.composeapp.generated.resources.release_owned
import worbus.composeapp.generated.resources.release_partly_owned
import worbus.composeapp.generated.resources.release_tap_hint
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource
import app.worbus.icons.Icons
import app.worbus.icons.outlined.KeyboardArrowDown
import app.worbus.icons.outlined.Refresh
import app.worbus.icons.outlined.Sort
import app.worbus.ui.screens.artist.DiscographyFilter
import app.worbus.ui.screens.artist.DiscographySort
import app.worbus.ui.screens.artist.Ownership
import app.worbus.ui.screens.artist.discographyView
import app.worbus.ui.screens.artist.entryTypes
import app.worbus.ui.screens.artist.ownershipOf
import app.worbus.ui.screens.artist.typeChips
import app.worbus.ui.screens.artist.offered
import app.worbus.ui.screens.artist.sortsOffered
import app.worbus.domain.manager.LbPopularity
import app.worbus.ui.screens.artist.viewmodels.DiscographyEntry
import app.worbus.ui.screens.artist.DiscographyView
import app.worbus.ui.screens.external.components.releaseRowItems
import app.worbus.ui.util.ArrivalGate
import app.worbus.domain.manager.LbFillEntry
import androidx.compose.foundation.lazy.LazyListScope
import app.worbus.ui.screens.artist.viewmodels.DiscographySection
import app.worbus.ui.screens.external.components.ReleaseRows

/*
 * navi-connect P4, round 2: the discography behind chips, as the owner's mockups draw it. Type chips
 * with counts in one scrolling row; under them the ownership menu, the sort and a rescan. With an
 * ownership filter on, the list is one list whose rows name their type, under a heading that counts
 * what matched ("4 missing of 13 · tap to find sources"). The discography page and the unowned
 * artist page both draw it.
 */

/**
 * The chips and the list for [sections], filtered by [filter]. [onRescan] null hides the rescan
 * chip (nothing to scan from here); [pills] false where every row would read "Owned". [lbPopularity]
 * (discovery stage 2) is the artist's ListenBrainz plays and lb-bot's three "Popular", null without an
 * answer: no sort for it, no label.
 */
@Composable
fun DiscographyBrowser(
	sections: List<DiscographySection>,
	filter: DiscographyFilter,
	onFilter: (DiscographyFilter) -> Unit,
	onOpenEntry: (DiscographyEntry) -> Unit,
	onLongClick: ((DiscographyEntry) -> Unit)?,
	onRescan: (() -> Unit)?,
	rescanning: Boolean,
	pills: Boolean,
	/** The unowned artist page: a tap is where a release's sources are found, so say so. */
	tapHint: Boolean = false,
	/** No plays to sort by (an artist the library lacks): the sort menu leaves "Most played" out. */
	playsKnown: Boolean = true,
	lbPopularity: LbPopularity? = null,
	/** The popularity is still being read: a restored ListenBrainz sort holds until it answers. */
	lbPending: Boolean = false
) {
	val lbKnown = lbPopularity != null
	// A saved "Popular on ListenBrainz" with no answer reads as the page's default sort; still reading, it holds.
	val shown = filter.offered(playsKnown, lbKnown, lbPending)
	val view = discographyView(sections, shown, lbPopularity?.plays)
	val lbPopular = lbPopularity?.popular.orEmpty()
	Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
		DiscographyFilters(sections, shown, onFilter, onRescan, rescanning, playsKnown, lbPopularKnown = lbKnown, lbPending = lbPending)
		// Every change of chip or sort plays the rows' arrival again (the owner's note on round 2):
		// the ownership menu already did, by swapping between the flat list and the sections, and
		// the type chips and the sort changed the rows in place with no motion at all. A new filter
		// is a new composition of the list, so its arrival gate starts empty.
		key(shown) {
			when {
				view.flat && view.sections.isEmpty() -> Text(
					stringResource(Res.string.discography_none_match),
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.padding(horizontal = 20.dp)
				)
				view.flat -> {
					val types = remember(sections) { entryTypes(sections) }
					Column {
						MatchedHeading(filter.ownership, view.matched, view.total)
						ReleaseRows(
							sections = view.sections,
							sectionTitle = { sectionTitle(it) },
							onOpenEntry = onOpenEntry,
							onLongClick = onLongClick,
							headings = false,
							typeOf = { types[it.key] ?: "album" },
							pills = pills,
							lbPopular = lbPopular
						)
					}
				}
				else -> ReleaseRows(
					sections = view.sections,
					sectionTitle = { sectionTitle(it) },
					onOpenEntry = onOpenEntry,
					onLongClick = onLongClick,
					tapHint = tapHint,
					countInHeading = !tapHint,
					pills = pills,
					lbPopular = lbPopular
				)
			}
		}
	}
}

/** The type chips, then the ownership menu, the sort and the rescan: the list's filters. */
@Composable
fun DiscographyFilters(
	sections: List<DiscographySection>,
	filter: DiscographyFilter,
	onFilter: (DiscographyFilter) -> Unit,
	onRescan: (() -> Unit)?,
	rescanning: Boolean,
	playsKnown: Boolean = true,
	modifier: Modifier = Modifier,
	/** An answer with rows from ListenBrainz: the sort menu offers "Popular on ListenBrainz". */
	lbPopularKnown: Boolean = false,
	/** Still reading it: a restored "Popular on ListenBrainz" stays in the menu meanwhile. */
	lbPending: Boolean = false
) {
	val chips = typeChips(sections)
	// The menu offers only what this discography holds; one kind alone needs no menu.
	val kinds = sections.flatMap { it.entries }.map(::ownershipOf).toSet()
	Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
		if (chips.size > 2) {
			Row(
				Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
				horizontalArrangement = Arrangement.spacedBy(8.dp)
			) {
				chips.forEach { chip ->
					val name = chip.type?.let { sectionTitle(it) } ?: stringResource(Res.string.option_all)
					PageChip(
						selected = filter.type == chip.type,
						label = stringResource(Res.string.discography_chip, name, chip.count),
						onClick = { onFilter(filter.copy(type = chip.type)) }
					)
				}
			}
		}
		Row(
			Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically
		) {
			if (kinds.size > 1) {
				OwnershipChip(filter.ownership, kinds) { onFilter(filter.copy(ownership = it)) }
			}
			SortChip(filter.sort, sortsOffered(playsKnown, lbPopularKnown, lbPending, filter.sort)) { onFilter(filter.copy(sort = it)) }
			if (onRescan != null) RescanChip(rescanning, onRescan)
		}
	}
}

/**
 * B-405: the list under [DiscographyFilters] as lazy items ([releaseRowItems]), for the discography page,
 * which drew every group's first 40 rows in the first frame of its transition. [view] is
 * `discographyView(sections, filter)`; the caller holds the ledger, the arrival gate (a new one per
 * filter, so a change of chip or sort plays the rows' arrival again, as [DiscographyBrowser]'s
 * `key(filter)` does) and the open groups.
 */
fun LazyListScope.discographyItems(
	view: DiscographyView,
	filter: DiscographyFilter,
	types: Map<String, String>,
	onOpenEntry: (DiscographyEntry) -> Unit,
	onLongClick: ((DiscographyEntry) -> Unit)?,
	ledger: List<LbFillEntry>,
	gate: ArrivalGate,
	expanded: List<String>,
	onExpand: (String) -> Unit,
	pills: Boolean,
	/** lb-bot's three "Popular" release groups (lower-case); empty without an answer. */
	lbPopular: Set<String> = emptySet()
) {
	when {
		view.flat && view.sections.isEmpty() -> item(key = "discography-none") {
			Text(
				stringResource(Res.string.discography_none_match),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant,
				modifier = Modifier.padding(horizontal = 20.dp)
			)
		}
		view.flat -> {
			item(key = "discography-matched") { MatchedHeading(filter.ownership, view.matched, view.total) }
			releaseRowItems(
				sections = view.sections,
				sectionTitle = { sectionTitle(it) },
				onOpenEntry = onOpenEntry,
				onLongClick = onLongClick,
				ledger = ledger,
				gate = gate,
				expanded = expanded,
				onExpand = onExpand,
				headings = false,
				typeOf = { types[it.key] ?: "album" },
				pills = pills,
				lbPopular = lbPopular
			)
		}
		else -> releaseRowItems(
			sections = view.sections,
			sectionTitle = { sectionTitle(it) },
			onOpenEntry = onOpenEntry,
			onLongClick = onLongClick,
			ledger = ledger,
			gate = gate,
			expanded = expanded,
			onExpand = onExpand,
			countInHeading = true,
			pills = pills,
			lbPopular = lbPopular
		)
	}
}

/** "4 missing  of 13 · tap to find sources": the count in the heading's weight, the rest quiet. */
@Composable
private fun MatchedHeading(ownership: Ownership, matched: Int, total: Int) {
	val count = when (ownership) {
		Ownership.OWNED -> stringResource(Res.string.discography_matched_owned, matched)
		Ownership.PARTLY -> stringResource(Res.string.discography_matched_partly, matched)
		else -> stringResource(Res.string.discography_matched_missing, matched)
	}
	val rest = listOfNotNull(
		stringResource(Res.string.discography_of_total, total),
		stringResource(Res.string.release_tap_hint).lowercase().takeIf { ownership == Ownership.MISSING }
	).joinToString(" · ")
	val quiet = MaterialTheme.colorScheme.onSurfaceVariant
	Text(
		buildAnnotatedString {
			withStyle(SpanStyle(fontWeight = FontWeight(600))) { append(count) }
			append("  ")
			withStyle(SpanStyle(color = quiet, fontSize = MaterialTheme.typography.bodySmall.fontSize)) { append(rest) }
		},
		style = MaterialTheme.typography.titleMediumEmphasized,
		modifier = Modifier.padding(horizontal = 20.dp).padding(bottom = 6.dp)
	)
}

/** The mockup's chip: a filled capsule when chosen, the page's glass when not, no outline. */
@Composable
private fun PageChip(
	selected: Boolean,
	label: String,
	onClick: () -> Unit,
	leadingIcon: (@Composable () -> Unit)? = null,
	trailingIcon: (@Composable () -> Unit)? = null
) {
	FilterChip(
		selected = selected,
		onClick = onClick,
		label = { Text(label, style = MaterialTheme.typography.labelLarge) },
		leadingIcon = leadingIcon,
		trailingIcon = trailingIcon,
		shape = ContinuousCapsule,
		colors = FilterChipDefaults.filterChipColors(
			containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f),
			labelColor = MaterialTheme.colorScheme.onSurface,
			iconColor = MaterialTheme.colorScheme.onSurface,
			selectedContainerColor = MaterialTheme.colorScheme.inverseSurface,
			selectedLabelColor = MaterialTheme.colorScheme.inverseOnSurface,
			selectedLeadingIconColor = MaterialTheme.colorScheme.inverseOnSurface,
			selectedTrailingIconColor = MaterialTheme.colorScheme.inverseOnSurface
		),
		border = FilterChipDefaults.filterChipBorder(
			enabled = true,
			selected = selected,
			borderColor = Color.Transparent,
			selectedBorderColor = Color.Transparent
		)
	)
}

private val OWNERSHIP_ORDER = listOf(Ownership.ALL, Ownership.OWNED, Ownership.PARTLY, Ownership.MISSING)

private fun Ownership.label(): StringResource = when (this) {
	Ownership.ALL -> Res.string.option_all
	Ownership.OWNED -> Res.string.release_owned
	Ownership.PARTLY -> Res.string.release_partly_owned
	Ownership.MISSING -> Res.string.release_missing
}

@Composable
private fun OwnershipChip(current: Ownership, kinds: Set<Ownership>, onPick: (Ownership) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Box {
		PageChip(
			selected = current != Ownership.ALL,
			label = stringResource(Res.string.discography_ownership, stringResource(current.label())),
			onClick = { open = true },
			trailingIcon = { Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(18.dp)) }
		)
		DropdownMenu(open, onDismissRequest = { open = false }) {
			OWNERSHIP_ORDER.filter { it == Ownership.ALL || it in kinds || it == current }.forEach { option ->
				DropdownMenuItem(
					text = { Text(stringResource(option.label())) },
					leadingIcon = { RadioButton(selected = option == current, onClick = null) },
					onClick = {
						onPick(option)
						open = false
					}
				)
			}
		}
	}
}

private fun DiscographySort.label(): StringResource = when (this) {
	DiscographySort.MOST_PLAYED -> Res.string.discography_sort_most_played
	DiscographySort.LISTENBRAINZ_POPULAR -> Res.string.discography_sort_lb_popular
	DiscographySort.NEWEST -> Res.string.discography_sort_newest
	DiscographySort.OLDEST -> Res.string.discography_sort_oldest
	DiscographySort.TITLE -> Res.string.discography_sort_title
}

@Composable
private fun SortChip(current: DiscographySort, offered: List<DiscographySort>, onPick: (DiscographySort) -> Unit) {
	var open by remember { mutableStateOf(false) }
	Box {
		PageChip(
			selected = false,
			label = stringResource(current.label()),
			onClick = { open = true },
			leadingIcon = { Icon(Icons.Outlined.Sort, null, Modifier.size(18.dp)) }
		)
		DropdownMenu(open, onDismissRequest = { open = false }) {
			offered.forEach { option ->
				DropdownMenuItem(
					text = { Text(stringResource(option.label())) },
					leadingIcon = { RadioButton(selected = option == current, onClick = null) },
					onClick = {
						onPick(option)
						open = false
					}
				)
			}
		}
	}
}

/** Rescan this artist: an icon in a chip-high capsule, a spinner while the walk runs. */
@Composable
private fun RescanChip(rescanning: Boolean, onRescan: () -> Unit) {
	val label = stringResource(Res.string.action_rescan_discography)
	Box(
		Modifier
			.size(width = 48.dp, height = 32.dp)
			.clip(ContinuousCapsule)
			.background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.6f))
			.clickable(enabled = !rescanning, onClickLabel = label, role = Role.Button, onClick = onRescan),
		contentAlignment = Alignment.Center
	) {
		if (rescanning) {
			CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
		} else {
			Icon(Icons.Outlined.Refresh, contentDescription = label, modifier = Modifier.size(18.dp))
		}
	}
}
