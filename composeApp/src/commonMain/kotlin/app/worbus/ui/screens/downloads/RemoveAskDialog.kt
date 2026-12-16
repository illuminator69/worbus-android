package app.worbus.ui.screens.downloads

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.worbus.domain.manager.RemoveAsk
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Delete
import app.worbus.ui.components.common.SegmentedListButton
import app.worbus.ui.components.common.SegmentedListButtonDefaults
import app.worbus.ui.components.dialogs.FormDialog
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_cancel
import worbus.composeapp.generated.resources.action_remove_from_wishlist
import worbus.composeapp.generated.resources.wishlist_remove_ask_button
import worbus.composeapp.generated.resources.wishlist_remove_ask_confirm

/**
 * B-507: an admin's Remove of an album other people asked for says how many of their asks go with it, and waits
 * for a yes. Cancel changes nothing; Remove runs the Remove it interrupted ([RemoveAsk] is what
 * [app.worbus.domain.manager.removeAskFor] decided, so a row only the admin asked for never gets here). The
 * words are the owner's, the same as Worbus for desktop's.
 */
@Composable
fun RemoveAskDialog(ask: RemoveAsk, onConfirm: () -> Unit, onDismissRequest: () -> Unit) {
	FormDialog(
		onDismissRequest = onDismissRequest,
		icon = { Icon(Icons.Outlined.Delete, null) },
		title = { Text(stringResource(Res.string.action_remove_from_wishlist)) },
		buttons = {
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onConfirm,
				shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2),
				colors = SegmentedListButtonDefaults.errorColors()
			) { Text(stringResource(Res.string.wishlist_remove_ask_button)) }
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onDismissRequest,
				shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
			) { Text(stringResource(Res.string.action_cancel)) }
		},
		content = {
			Text(pluralStringResource(Res.plurals.wishlist_remove_ask_confirm, ask.others, ask.title, ask.others))
		}
	)
}
