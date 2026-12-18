package app.worbus.ui.screens.external.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Download
import app.worbus.ui.components.common.SegmentedListButton
import app.worbus.ui.components.common.SegmentedListButtonDefaults
import app.worbus.ui.components.dialogs.FormDialog
import org.jetbrains.compose.resources.stringResource
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_cancel
import worbus.composeapp.generated.resources.download_anyway_body
import worbus.composeapp.generated.resources.download_anyway_confirm
import worbus.composeapp.generated.resources.download_anyway_title

/**
 * B-650 / S-161: the one confirmation before "Download it anyway" (contract C-8; the same words in all
 * three clients). It says what lb-bot will do (B1): the files are filed in this album under their own
 * titles, and the album's own tracks may still count as missing. Download anyway sends the request; Cancel,
 * Back and a tap outside send nothing. Built from the app's own dialog, as B-507's Remove ask is.
 */
@Composable
fun DownloadAnywayDialog(onConfirm: () -> Unit, onDismissRequest: () -> Unit) {
	FormDialog(
		onDismissRequest = onDismissRequest,
		icon = { Icon(Icons.Outlined.Download, null) },
		title = { Text(stringResource(Res.string.download_anyway_title)) },
		buttons = {
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onConfirm,
				shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2)
			) { Text(stringResource(Res.string.download_anyway_confirm)) }
			SegmentedListButton(
				modifier = Modifier.fillMaxWidth(),
				onClick = onDismissRequest,
				shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
			) { Text(stringResource(Res.string.action_cancel)) }
		},
		content = { Text(stringResource(Res.string.download_anyway_body)) }
	)
}
