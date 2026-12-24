package app.worbus.ui.screens.album.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.info_no_albums
import org.jetbrains.compose.resources.stringResource
import app.worbus.domain.models.DomainAlbum
import app.worbus.domain.models.DomainAlbumListType
import app.worbus.domain.models.settings.ListViewMode
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Album
import app.worbus.ui.components.common.ContentUnavailable
import app.worbus.ui.components.common.LetterHeader
import app.worbus.ui.components.layouts.artGridPlaceholder
import app.worbus.ui.core.UiState
import app.worbus.ui.screens.album.components.AlbumListScreenGridItem
import app.worbus.ui.util.animatedItem

fun LazyGridScope.albumListScreenContent(
	state: UiState<List<DomainAlbum>>,
	starred: Boolean,
	selectedSorting: DomainAlbumListType,
	selectedAlbum: DomainAlbum?,
	selectedAlbumRating: Int,
	selectedViewMode: ListViewMode,
	onUpdateSelection: (DomainAlbum) -> Unit,
	onClearSelection: () -> Unit,
	onSetShareId: (String) -> Unit,
	onSetStarred: (Boolean) -> Unit,
	onPlayNext: () -> Unit,
	onAddToQueue: () -> Unit,
	onRateSelectedAlbum: (Int) -> Unit,
	onViewArtist: (DomainAlbum) -> Unit
) {
	val data = state.data.orEmpty()
	if (data.isNotEmpty()) {
		if (selectedSorting == DomainAlbumListType.AlphabeticalByName) {
			val grouped = data.groupBy { it.name?.firstOrNull()?.uppercaseChar() ?: '#' }
				.toList()
				.sortedBy { it.first }

			grouped.forEach { (letter, albums) ->
				// Sticky over a grid; in place over the rows (as the artists' list).
				if (selectedViewMode == ListViewMode.Grid) stickyHeader { LetterHeader(letter.toString(), grid = true) }
				else item(span = { GridItemSpan(maxLineSpan) }) { LetterHeader(letter.toString()) }
				itemsIndexed(albums, { _, it -> it.id }) { index, album ->
					if (selectedViewMode == ListViewMode.Grid) {
						AlbumListScreenGridItem(
							modifier = animatedItem(),
							tab = "albums",
							album = album.selectedOr(selectedAlbum),
							selected = album.id == selectedAlbum?.id,
							starred = starred,
							onSelect = { onUpdateSelection(album) },
							onDeselect = { onClearSelection() },
							onSetStarred = { onSetStarred(it) },
							onSetShareId = onSetShareId,
							onPlayNext = onPlayNext,
							onAddToQueue = onAddToQueue,
							rating = selectedAlbumRating,
							onSetRating = onRateSelectedAlbum,
							onViewArtist = onViewArtist
						)
					} else {
						AlbumListScreenListItem(
							modifier = animatedItem(),
							index = index,
							count = albums.size,
							album = album.selectedOr(selectedAlbum),
							selected = album.id == selectedAlbum?.id,
							starred = starred,
							onSelect = { onUpdateSelection(album) },
							onDeselect = { onClearSelection() },
							onSetStarred = { onSetStarred(it) },
							onSetShareId = onSetShareId,
							onPlayNext = onPlayNext,
							onAddToQueue = onAddToQueue,
							rating = selectedAlbumRating,
							onSetRating = onRateSelectedAlbum,
							onViewArtist = onViewArtist
						)
					}
				}
			}
		} else {
			itemsIndexed(data, { _, it -> it.id }) { index, album ->
				if (selectedViewMode == ListViewMode.Grid) {
					AlbumListScreenGridItem(
						modifier = animatedItem(),
						tab = "albums",
						album = album.selectedOr(selectedAlbum),
						selected = album.id == selectedAlbum?.id,
						starred = starred,
						onSelect = { onUpdateSelection(album) },
						onDeselect = { onClearSelection() },
						onSetStarred = { onSetStarred(it) },
						onSetShareId = onSetShareId,
						onPlayNext = onPlayNext,
						onAddToQueue = onAddToQueue,
						rating = selectedAlbumRating,
						onSetRating = onRateSelectedAlbum,
						onViewArtist = onViewArtist
					)
				} else {
					AlbumListScreenListItem(
						modifier = animatedItem(),
						index = index,
						count = data.size,
						album = album.selectedOr(selectedAlbum),
						selected = album.id == selectedAlbum?.id,
						starred = starred,
						onSelect = { onUpdateSelection(album) },
						onDeselect = { onClearSelection() },
						onSetStarred = { onSetStarred(it) },
						onSetShareId = onSetShareId,
						onPlayNext = onPlayNext,
						onAddToQueue = onAddToQueue,
						rating = selectedAlbumRating,
						onSetRating = onRateSelectedAlbum,
						onViewArtist = onViewArtist
					)
				}
			}
		}
	} else {
		when (state) {
			is UiState.Loading -> {
				artGridPlaceholder(viewMode = selectedViewMode)
			}

			else -> {
				item(span = { GridItemSpan(maxLineSpan) }) {
					ContentUnavailable(
						icon = Icons.Outlined.Album,
						label = stringResource(Res.string.info_no_albums)
					)
				}
			}
		}
	}
}

/**
 * The album a row draws and acts on: the selected one, read whole with its songs, while its
 * sheet is open; the list's song-less row otherwise (row 4a). Selection is by id, as everywhere
 * (§7: a row's identity is its id).
 */
internal fun DomainAlbum.selectedOr(selected: DomainAlbum?): DomainAlbum =
	if (selected != null && selected.id == id) selected else this
