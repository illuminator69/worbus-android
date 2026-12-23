package app.worbus.ui.components.sheets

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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.kyant.capsule.ContinuousCapsule
import io.ktor.client.HttpClient
import io.ktor.client.statement.bodyAsText
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_dont_show_again
import worbus.composeapp.generated.resources.action_update_app
import worbus.composeapp.generated.resources.info_update
import worbus.composeapp.generated.resources.title_update
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import org.koin.core.parameter.parametersOf
import app.worbus.di.LocalPlatformContext
import app.worbus.domain.manager.PreferenceManager
import app.worbus.di.PlatformContext
import app.worbus.generated.BuildInfo
import app.worbus.update.GitHubRelease
import app.worbus.update.UpdateAnswer
import app.worbus.update.UpdateChecker
import app.worbus.update.latestReleaseUrl
import app.worbus.update.updateChecksOffered
import app.worbus.update.updateFeedBase
import app.worbus.ui.components.common.Markdown
import app.worbus.ui.components.dialogs.LinkConfirmationDialog
import app.worbus.ui.theme.defaultFont
import app.worbus.ui.util.rememberNowPlayingCoverAmbient
import app.worbus.util.userAgent
import io.ktor.client.plugins.UserAgent

class ChangelogViewModel(
	platformContext: PlatformContext
) : ViewModel() {
	val release: StateFlow<GitHubRelease?>
		field = MutableStateFlow(null)

	private val updateClient = HttpClient {
		install(UserAgent) { agent = userAgent() }
		install(ContentNegotiation) {
			json(Json { ignoreUnknownKeys = true })
		}
	}

	// Release builds never ask: the only release GitHub could answer with is upstream's (N1).
	private val checker = UpdateChecker(
		offered = updateChecksOffered(
			fdroid = BuildInfo.FDROID,
			debugBuild = platformContext.isDebugBuild,
			feedOverride = BuildInfo.UPDATE_FEED
		),
		fetch = {
			val response = updateClient.get(
				latestReleaseUrl(updateFeedBase(platformContext.isDebugBuild, BuildInfo.UPDATE_FEED))
			)
			response.status.value to response.bodyAsText()
		}
	)

	init {
		checkForUpdates(platformContext.appVersion)
	}

	fun checkForUpdates(currentVersion: String) {
		viewModelScope.launch {
			release.value = (checker.check(currentVersion, skipped = "", manual = false) as? UpdateAnswer.Available)?.release
		}
	}

	fun clearRelease() {
		release.value = null
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChangelogSheet() {
	val preferenceManager = koinInject<PreferenceManager>()
	val platformContext = LocalPlatformContext.current
	val viewModel = koinViewModel<ChangelogViewModel>(
		parameters = { parametersOf(platformContext) }
	)
	val release by viewModel.release.collectAsStateWithLifecycle()
	var linkToOpen by rememberSaveable { mutableStateOf<String?>(null) }

	release?.let { release ->
		ModalBottomSheet(
			onDismissRequest = { viewModel.clearRelease() },
			sheetState = rememberBottomSheetState(
				initialValue = SheetValue.Hidden,
				enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded)
			),
			// Composed at the app's root, outside every page: the playing song's colours like every
			// other surface (P1 round 2), not the app's plain scheme.
			ambient = rememberNowPlayingCoverAmbient()
		) {
			Column(
				modifier = Modifier
					.fillMaxWidth()
					.verticalScroll(rememberScrollState())
					.padding(horizontal = 16.dp)
			) {
				Column(
					modifier = Modifier.fillMaxWidth(),
					horizontalAlignment = Alignment.CenterHorizontally
				) {
					Text(
						text = stringResource(Res.string.title_update),
						style = MaterialTheme.typography.titleLarge,
						fontFamily = defaultFont(round = 100f)
					)
					Text(
						stringResource(Res.string.info_update, release.tag),
						style = MaterialTheme.typography.bodyMedium
					)
				}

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

				Spacer(Modifier.height(8.dp))
				Spacer(Modifier.weight(1f))

				Button(
					onClick = { linkToOpen = release.url },
					modifier = Modifier.fillMaxWidth(),
					shape = ContinuousCapsule
				) {
					Text(
						text = stringResource(Res.string.action_update_app),
						fontFamily = defaultFont(100)
					)
				}

				OutlinedButton(
					onClick = {
						viewModel.clearRelease()
						preferenceManager.checkForUpdates = false
					},
					modifier = Modifier.fillMaxWidth(),
					shape = ContinuousCapsule
				) {
					Text(
						text = stringResource(Res.string.action_dont_show_again),
						fontFamily = defaultFont(100)
					)
				}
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
