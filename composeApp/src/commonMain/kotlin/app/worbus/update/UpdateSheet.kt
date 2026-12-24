package app.worbus.update

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.worbus.ui.components.common.Markdown
import app.worbus.ui.components.dialogs.LinkConfirmationDialog
import app.worbus.ui.components.sheets.ModalBottomSheet
import app.worbus.ui.theme.defaultFont
import app.worbus.ui.util.rememberNowPlayingCoverAmbient
import com.kyant.capsule.ContinuousCapsule
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.update_action_skip

@Composable
fun Copy.text(): String = stringResource(res, *args.toTypedArray())

/**
 * The update sheet (I-086), composed once at the app's root after login, where upstream's
 * changelog sheet was. Download fetches and verifies the APK and hands it to Android's installer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UpdateSheet() {
	val controller = koinInject<UpdateController>()
	val shown by controller.sheet.collectAsStateWithLifecycle()
	val visible by controller.visible.collectAsStateWithLifecycle()
	var linkToOpen by rememberSaveable { mutableStateOf<String?>(null) }

	LaunchedEffect(Unit) { controller.start() }
	// Back from Android's "install unknown apps" page: install if it was allowed.
	LifecycleResumeEffect(Unit) {
		controller.onResume()
		onPauseOrDispose { }
	}

	val current = shown
	if (current != null && visible) {
		val release = current.release
		val phase = current.phase
		val view = updateSheetStateOf(release, controller.current, phase, apkAssetOf(release)?.size)
		val busy = phase is SheetPhase.Downloading || phase == SheetPhase.Verifying || phase == SheetPhase.Installing
		ModalBottomSheet(
			onDismissRequest = { if (busy) controller.hide() else controller.later() },
			// Composed at the app's root, outside every page: the playing song's colours like every
			// other surface (P1 round 2), not the app's plain scheme.
			ambient = rememberNowPlayingCoverAmbient()
		) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					// The phases swap buttons and lines: the sheet's height follows in motion, not a jump.
					.animateContentSize()
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp)
			) {
				Column(
					modifier = Modifier.fillMaxWidth(),
					horizontalAlignment = Alignment.CenterHorizontally
				) {
					Text(
						text = view.title.text(),
						style = MaterialTheme.typography.titleLarge,
						fontFamily = defaultFont(round = 100f),
						textAlign = TextAlign.Center
					)
					Text(view.line.text(), style = MaterialTheme.typography.bodyMedium)
				}

				if (release.body.isNotBlank()) {
					Spacer(Modifier.height(8.dp))
					Markdown(
						text = release.body,
						modifier = Modifier
							.heightIn(max = 400.dp)
							.fillMaxWidth()
							.clip(MaterialTheme.shapes.large)
							.background(MaterialTheme.colorScheme.surfaceContainerHigh)
							.verticalScroll(rememberScrollState())
							.padding(10.dp)
					)
				}

				Spacer(Modifier.height(12.dp))
				when {
					view.percent != null -> LinearProgressIndicator(
						progress = { view.percent / 100f },
						modifier = Modifier.fillMaxWidth()
					)
					busy -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
				}
				view.note?.let {
					Text(
						it.text(),
						style = MaterialTheme.typography.bodyMedium,
						modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
						textAlign = TextAlign.Center
					)
				}

				view.primary?.let { label ->
					Button(
						onClick = {
							when (phase) {
								SheetPhase.NeedsPermission -> controller.allow()
								is SheetPhase.Problem -> if (phase.retry) controller.download() else linkToOpen = release.url
								else -> controller.download()
							}
						},
						modifier = Modifier.fillMaxWidth(),
						shape = ContinuousCapsule
					) {
						Text(text = label.text(), fontFamily = defaultFont(100))
					}
				}
				view.secondary?.let { label ->
					OutlinedButton(
						onClick = {
							when {
								busy -> controller.hide()
								phase is SheetPhase.Problem && phase.retry -> linkToOpen = release.url
								else -> controller.later()
							}
						},
						modifier = Modifier.fillMaxWidth(),
						shape = ContinuousCapsule
					) {
						Text(text = label.text(), fontFamily = defaultFont(100))
					}
				}
				if (view.showSkip) {
					TextButton(
						onClick = { controller.skip() },
						modifier = Modifier.fillMaxWidth(),
						shape = ContinuousCapsule
					) {
						Text(text = stringResource(Res.string.update_action_skip), fontFamily = defaultFont(100))
					}
				}
				Spacer(Modifier.height(8.dp))
			}
		}
	}

	if (linkToOpen != null) {
		LinkConfirmationDialog(
			linkToOpen = linkToOpen!!,
			onDismissRequest = { linkToOpen = null }
		)
	}
}
