package app.worbus.ui.screens.browse

import app.worbus.ui.util.SwapRows
import app.worbus.ui.util.rememberRowSwap
import app.worbus.ui.util.ClaimAfterFirstFrame
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_retry
import worbus.composeapp.generated.resources.browse_charts_line
import worbus.composeapp.generated.resources.browse_lb_empty
import worbus.composeapp.generated.resources.browse_lb_line_month
import worbus.composeapp.generated.resources.browse_lb_line_week
import worbus.composeapp.generated.resources.browse_lb_line_year
import worbus.composeapp.generated.resources.browse_lb_month
import worbus.composeapp.generated.resources.browse_lb_not_ready
import worbus.composeapp.generated.resources.browse_lb_week
import worbus.composeapp.generated.resources.browse_lb_year
import worbus.composeapp.generated.resources.browse_source_deezer
import worbus.composeapp.generated.resources.browse_source_listenbrainz
import worbus.composeapp.generated.resources.browse_empty
import worbus.composeapp.generated.resources.browse_failed
import worbus.composeapp.generated.resources.browse_pick_genre
import worbus.composeapp.generated.resources.browse_picks_line
import worbus.composeapp.generated.resources.browse_rank
import worbus.composeapp.generated.resources.browse_unresolved
import worbus.composeapp.generated.resources.home_not_owned
import worbus.composeapp.generated.resources.home_owned
import worbus.composeapp.generated.resources.search_tile_charts
import worbus.composeapp.generated.resources.search_tile_picks
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import app.worbus.di.LocalNavStack
import app.worbus.domain.manager.LbBrowseAlbum
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Check
import app.worbus.icons.outlined.Download
import app.worbus.ui.components.common.PageChips
import app.worbus.ui.components.common.RemoteCoverArt
import app.worbus.ui.components.layouts.ArtGridItem
import app.worbus.ui.components.layouts.NestedTopBar
import app.worbus.ui.navigation.Screen
import app.worbus.ui.screens.discover.viewmodels.BrowseTarget
import app.worbus.ui.util.COVER_FADE_MS
import app.worbus.ui.util.arrive
import app.worbus.ui.util.placeholderBrush
import app.worbus.ui.util.rememberArrivalGate
import app.worbus.ui.util.animatedItem

private const val PLACEHOLDER_TILES = 8

/**
 * Charts and Editors' picks (P3), the browse cards' two Deezer pages: a title, one line saying where
 * the albums come from, the genre chips (absent when the hub offers no genre list, as Discover's are),
 * then a grid of albums with their rank on a chart and an Owned / Not owned badge. A tile opens what
 * [app.worbus.domain.manager.BrowseResolver] says it is: the library album or the unowned album page;
 * a tile nothing matches says so and opens nothing. While the first read is out, tinted tiles of the
 * final size; a chip change keeps the tiles until the new genre lands.
 */
@Composable
fun BrowseFeedScreen(kind: BrowseKind) {
	val viewModel = koinViewModel<BrowseFeedViewModel>(key = kind.name) { parametersOf(kind) }
	val state by viewModel.state.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current
	val scope = rememberCoroutineScope()
	val snackbarHostState = remember { SnackbarHostState() }
	val gate = rememberArrivalGate()
	// Tiles scrolled in later appear at once (audit L1-08).
	ClaimAfterFirstFrame(gate, remember(state.albums) { state.albums.map { it.feedKey() } })
	val unresolved = stringResource(Res.string.browse_unresolved)

	val open: (LbBrowseAlbum) -> Unit = { album ->
		scope.launch {
			when (val target = viewModel.resolve(album)) {
				is BrowseTarget.Library -> backStack.add(Screen.CollectionDetail(target.albumId, "browse", coverArtId = target.coverArtId))
				is BrowseTarget.External -> backStack.add(
					Screen.ExternalAlbum(rgid = target.rgid, artistName = album.artist, title = album.title)
				)
				null -> snackbarHostState.showSnackbar(unresolved)
			}
		}
	}

	val title = stringResource(if (kind == BrowseKind.CHARTS) Res.string.search_tile_charts else Res.string.search_tile_picks)
	val listenBrainz = state.source == BrowseSource.LISTENBRAINZ
	val line = stringResource(
		when {
			// Discovery stage 2: ListenBrainz's chart says whose and which range.
			listenBrainz -> when (state.range) {
				"month" -> Res.string.browse_lb_line_month
				"year" -> Res.string.browse_lb_line_year
				else -> Res.string.browse_lb_line_week
			}
			kind == BrowseKind.CHARTS -> Res.string.browse_charts_line
			else -> Res.string.browse_picks_line
		}
	)
	val pickGenre = stringResource(Res.string.browse_pick_genre)
	val rowSwap = rememberRowSwap()

	Scaffold(
		topBar = { NestedTopBar({ Text(title) }) },
		snackbarHost = { SnackbarHost(snackbarHostState) }
	) { padding ->
		// The genre chips swap the tiles once the new chart lands: they fade through (ContentSwap.kt's SwapRows), that
		// change only (review L7: the chip arms it, the chart's landing runs it). The chips are an item of the grid,
		// on screen when tapped: no scroll reset.
		SwapRows(rowSwap, state.albums) { LazyVerticalGrid(
			modifier = Modifier.fillMaxSize(),
			columns = GridCells.Adaptive(150.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalArrangement = Arrangement.spacedBy(16.dp),
			contentPadding = PaddingValues(
				start = 8.dp,
				end = 8.dp,
				top = padding.calculateTopPadding(),
				bottom = padding.calculateBottomPadding() + 16.dp
			)
		) {
			item(span = { GridItemSpan(maxLineSpan) }, key = "line", contentType = "line") {
				Text(
					if (state.genres.isNotEmpty() && !listenBrainz) "$line $pickGenre" else line,
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant,
					modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
				)
			}
			// Discovery stage 2: Deezer's chart or ListenBrainz's, above the genre chips (Charts only, where the
			// hub carries ListenBrainz's chart).
			if (state.sources.isNotEmpty()) {
				item(span = { GridItemSpan(maxLineSpan) }, key = "sources", contentType = "chips") {
					PageChips(
						options = state.sources,
						selected = state.source,
						label = { source ->
							stringResource(
								if (source == BrowseSource.LISTENBRAINZ) Res.string.browse_source_listenbrainz
								else Res.string.browse_source_deezer
							)
						},
						onSelect = { rowSwap.chipTapped(); viewModel.setSource(it) },
						contentPadding = PaddingValues(horizontal = 8.dp),
						modifier = Modifier.padding(top = 8.dp)
					)
				}
			}
			// With ListenBrainz the genre chips give way to its week, month and year.
			if (listenBrainz) {
				item(span = { GridItemSpan(maxLineSpan) }, key = "ranges", contentType = "chips") {
					PageChips(
						options = lbChartRanges(),
						selected = state.range,
						label = { range ->
							stringResource(
								when (range) {
									"month" -> Res.string.browse_lb_month
									"year" -> Res.string.browse_lb_year
									else -> Res.string.browse_lb_week
								}
							)
						},
						onSelect = { rowSwap.chipTapped(); viewModel.setRange(it) },
						contentPadding = PaddingValues(horizontal = 8.dp),
						modifier = Modifier.padding(vertical = 8.dp)
					)
				}
			}
			if (state.genres.isNotEmpty() && !listenBrainz) {
				item(span = { GridItemSpan(maxLineSpan) }, key = "genres", contentType = "chips") {
					PageChips(
						options = state.genres.map { it.id },
						selected = state.genre,
						label = { id -> state.genres.firstOrNull { it.id == id }?.name ?: id },
						onSelect = { rowSwap.chipTapped(); viewModel.setGenre(it) },
						contentPadding = PaddingValues(horizontal = 8.dp),
						modifier = Modifier.padding(vertical = 8.dp)
					)
				}
			}
			when {
				state.albums.isNotEmpty() -> itemsIndexed(
					state.albums,
					key = { _, album -> album.feedKey() },
					contentType = { _, _ -> "album" }
				) { index, album ->
					val key = album.feedKey()
					BrowseFeedTile(
						album = album,
						rank = if (kind == BrowseKind.CHARTS) index + 1 else null,
						onClick = { open(album) },
						modifier = animatedItem().arrive(gate, key, index)
					)
				}
				state.loading -> items(PLACEHOLDER_TILES, span = { GridItemSpan(1) }) { index ->
					PlaceholderTile(seed = "${kind.name}$index")
				}
				state.failed -> item(span = { GridItemSpan(maxLineSpan) }, key = "failed") {
					FeedNote(stringResource(Res.string.browse_failed), onRetry = { viewModel.retry() })
				}
				// ListenBrainz still computing this range: said, with Retry, never "nothing here".
				state.notReady -> item(span = { GridItemSpan(maxLineSpan) }, key = "not-ready") {
					FeedNote(stringResource(Res.string.browse_lb_not_ready), onRetry = { viewModel.retry() })
				}
				state.empty -> item(span = { GridItemSpan(maxLineSpan) }, key = "empty") {
					FeedNote(stringResource(if (listenBrainz) Res.string.browse_lb_empty else Res.string.browse_empty), onRetry = null)
				}
			}
		} }
	}
}

@Composable
private fun BrowseFeedTile(album: LbBrowseAlbum, rank: Int?, onClick: () -> Unit, modifier: Modifier) {
	ArtGridItem(
		modifier = modifier,
		onClick = onClick,
		coverArtId = null,
		title = album.title,
		subtitle = album.artist,
		id = album.deezerId.ifBlank { album.rgid },
		tab = "browse",
		cover = { source ->
			RemoteCoverArt(
				url = album.coverUrl.ifBlank { null },
				contentDescription = album.title,
				modifier = Modifier.fillMaxWidth(),
				interactionSource = source,
				crossfadeMs = COVER_FADE_MS,
				placeholderName = album.title
			)
		},
		coverOverlay = {
			if (rank != null) RankBadge(rank)
			OwnedBadge(album.releaseOwned)
		}
	)
}

@Composable
private fun BoxScope.RankBadge(rank: Int) {
	val words = stringResource(Res.string.browse_rank, rank)
	Box(
		modifier = Modifier
			.align(Alignment.TopStart)
			.padding(8.dp)
			.clip(MaterialTheme.shapes.small)
			.background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f))
			.semantics { contentDescription = words }
			.padding(horizontal = 8.dp, vertical = 2.dp)
	) {
		Text("$rank", style = MaterialTheme.typography.labelLarge, color = Color.White)
	}
}

/** A check where lb-bot's index says the release is on disk, an arrow where it is not. */
@Composable
private fun BoxScope.OwnedBadge(owned: Boolean) {
	val words = stringResource(if (owned) Res.string.home_owned else Res.string.home_not_owned)
	Box(
		modifier = Modifier
			.align(Alignment.TopEnd)
			.padding(8.dp)
			.size(26.dp)
			.clip(CircleShape)
			.background(
				if (owned) MaterialTheme.colorScheme.primary
				else MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f)
			)
			.semantics { contentDescription = words },
		contentAlignment = Alignment.Center
	) {
		Icon(
			imageVector = if (owned) Icons.Outlined.Check else Icons.Outlined.Download,
			contentDescription = null,
			tint = if (owned) MaterialTheme.colorScheme.onPrimary else Color.White,
			modifier = Modifier.size(16.dp)
		)
	}
}

/** A tile's size and tint before its album is known. */
@Composable
private fun PlaceholderTile(seed: String) {
	val bar = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
	Column(Modifier.padding(8.dp)) {
		Box(
			Modifier
				.fillMaxWidth()
				.aspectRatio(1f)
				.clip(MaterialTheme.shapes.large)
				.background(placeholderBrush(seed))
		)
		Box(Modifier.padding(top = 8.dp).width(110.dp).height(14.dp).clip(MaterialTheme.shapes.extraSmall).background(bar))
		Box(Modifier.padding(top = 6.dp).width(72.dp).height(12.dp).clip(MaterialTheme.shapes.extraSmall).background(bar))
	}
}

@Composable
private fun FeedNote(text: String, onRetry: (() -> Unit)?) {
	Column(
		modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 40.dp),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		Text(
			text,
			style = MaterialTheme.typography.bodyLarge,
			color = MaterialTheme.colorScheme.onSurfaceVariant,
			textAlign = TextAlign.Center
		)
		if (onRetry != null) {
			OutlinedButton(onClick = onRetry, modifier = Modifier.padding(top = 12.dp)) {
				Text(stringResource(Res.string.action_retry))
			}
		}
	}
}
