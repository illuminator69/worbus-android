package app.worbus.ui.components.sheets

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_view_artist
import org.jetbrains.compose.resources.stringResource
import app.worbus.di.LocalPlatformContext
import app.worbus.domain.models.DomainSongArtist
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Artist
import app.worbus.ui.util.CoverAmbient

/**
 * "View artist" when there is more than one: a second SHEET, not a dialog, since it is a pick-one-of-a-list
 * reached from a sheet or a link. [artists] in credit order, main artist first; [ambient] is the cover's,
 * the same as the surface it was opened from.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtistChooserSheet(
	artists: List<DomainSongArtist>,
	ambient: CoverAmbient,
	onDismissRequest: () -> Unit,
	onPick: (artistId: String) -> Unit
) {
	val platformContext = LocalPlatformContext.current
	val colors = ListItemDefaults.colors(
		containerColor = Color.Transparent,
		headlineColor = ambient.scheme.onSurface,
		leadingIconColor = ambient.scheme.onSurfaceVariant,
		supportingColor = ambient.scheme.onSurfaceVariant,
		trailingIconColor = ambient.scheme.onSurface
	)
	ModalBottomSheet(
		onDismissRequest = onDismissRequest,
		sheetState = rememberModalBottomSheetState(true),
		ambient = ambient,
		contentWindowInsets = {
			BottomSheetDefaults.modalWindowInsets.add(
				WindowInsets(left = 8.dp, right = 8.dp)
			)
		}
	) {
		Column(
			modifier = Modifier.verticalScroll(rememberScrollState())
		) {
			Text(
				text = stringResource(Res.string.action_view_artist),
				style = MaterialTheme.typography.titleLarge,
				color = ambient.scheme.onSurface,
				modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
			)
			artists.forEach { artist ->
				ListItem(
					content = { Text(artist.name) },
					leadingContent = { Icon(Icons.Outlined.Artist, null) },
					onClick = {
						platformContext.clickSound()
						onPick(artist.id)
					},
					colors = colors,
					contentPadding = PaddingValues(horizontal = 16.dp)
				)
			}
			Spacer(Modifier.height(8.dp))
		}
	}
}
