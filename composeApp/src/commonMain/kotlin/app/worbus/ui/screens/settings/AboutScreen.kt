package app.worbus.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.about_credit
import worbus.composeapp.generated.resources.about_licence
import worbus.composeapp.generated.resources.about_navidrome
import worbus.composeapp.generated.resources.info_app_version
import worbus.composeapp.generated.resources.action_copy_logs_for_report
import worbus.composeapp.generated.resources.option_check_for_updates
import worbus.composeapp.generated.resources.subtitle_check_for_updates
import worbus.composeapp.generated.resources.title_about
import worbus.composeapp.generated.resources.title_source_code
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import app.worbus.di.LocalNavStack
import app.worbus.di.LocalPlatformContext
import app.worbus.di.PlatformType
import app.worbus.domain.manager.PreferenceManager
import app.worbus.generated.BuildInfo
import androidx.lifecycle.compose.dropUnlessResumed
import app.worbus.update.UpdateController
import app.worbus.update.aboutLineOf
import app.worbus.update.text
import app.worbus.update.updateChecksOffered
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import worbus.composeapp.generated.resources.update_action_check_now
import worbus.composeapp.generated.resources.update_checking
import app.worbus.icons.Icons
import app.worbus.icons.outlined.ChevronForward
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.SegmentedListItemDefaults
import app.worbus.ui.components.dialogs.LinkConfirmationDialog
import app.worbus.ui.components.layouts.NestedTopBar
import app.worbus.ui.components.layouts.NestedTopBarDefaults
import app.worbus.ui.navigation.Screen
import app.worbus.ui.screens.settings.components.SettingsGroup
import app.worbus.ui.screens.settings.components.SettingsGroupDefaults
import app.worbus.ui.screens.settings.components.SettingsNavItem
import app.worbus.ui.screens.settings.components.SettingsToggleItem
import app.worbus.util.versionLine

/** This fork's repository (upstream's repository, Codeberg mirror and Discord are not ours). */
private const val SOURCE_CODE_URL = "https://github.com/illuminator69/worbus-android"

/** The credit line's link (design §6.8): the app this is a fork of. The only upstream link About has. */
const val UPSTREAM_CREDIT_URL = "https://github.com/ssalggnikool/Navic"

/** Every link About offers. */
val aboutLinks = listOf(SOURCE_CODE_URL, UPSTREAM_CREDIT_URL)

@Composable
fun SettingsAboutScreen() {
	val preferenceManager = koinInject<PreferenceManager>()
	val backStack = LocalNavStack.current

	@Suppress("DEPRECATION")
	val clipboard = LocalClipboardManager.current
	val platformContext = LocalPlatformContext.current
	val hideBack = platformContext.sizeClass.widthSizeClass >= WindowWidthSizeClass.Medium
	var linkToOpen by rememberSaveable { mutableStateOf<String?>(null) }

	Scaffold(
		topBar = {
			NestedTopBar(
				title = { Text(stringResource(Res.string.title_about)) },
				navigationAction = {
					if (!hideBack) {
						NestedTopBarDefaults.NavigationAction()
					}
				}
			)
		}
	) { innerPadding ->
		Column(
			modifier = Modifier
				.padding(innerPadding)
				.verticalScroll(rememberScrollState())
				.padding(horizontal = 16.dp),
			verticalArrangement = Arrangement.spacedBy(SettingsGroupDefaults.GapBetweenGroups)
		) {
			SettingsGroup {
				val text = buildString {
					append(platformContext.name + "\n")
					append(
						stringResource(
							Res.string.info_app_version,
							versionLine(platformContext.appVersion, BuildInfo.GIT_COMMIT, release = !platformContext.isDebugBuild)
						)
					)
				}
				SegmentedListItem(
					onClick = { clipboard.setText(AnnotatedString(text)) },
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 4),
					content = { Text(text) }
				)
				// Worbus P5 (design §6.8): the credit, with its link, the licence and the Navidrome line.
				SettingsNavItem(
					onClick = { linkToOpen = UPSTREAM_CREDIT_URL },
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 4),
					content = { Text(stringResource(Res.string.about_credit)) }
				)
				SegmentedListItem(
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 2, count = 4),
					content = { Text(stringResource(Res.string.about_licence)) }
				)
				SegmentedListItem(
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 3, count = 4),
					content = { Text(stringResource(Res.string.about_navidrome)) }
				)
			}

			SettingsGroup {
				val count = if (platformContext.platformType == PlatformType.Android) 2 else 1
				SettingsNavItem(
					onClick = { linkToOpen = SOURCE_CODE_URL },
					shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = count),
					content = { Text(stringResource(Res.string.title_source_code)) }
				)
				if (platformContext.platformType == PlatformType.Android) {
					// The Logs page holds the copy-all button; a release build has no Developer options to reach it from.
					SettingsNavItem(
						onClick = dropUnlessResumed {
							backStack.lastOrNull()?.let {
								if (it is Screen.Settings.About) {
									backStack.add(Screen.Settings.Logs)
								}
							}
						},
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = count),
						content = { Text(stringResource(Res.string.action_copy_logs_for_report)) }
					)
				}
			}

			// Update popups (I-086): release builds ask the fork; debug builds only with a stand-in feed.
			if (updateChecksOffered(
					fdroid = BuildInfo.FDROID,
					debugBuild = platformContext.isDebugBuild,
					feedOverride = BuildInfo.UPDATE_FEED
				)
			) {
				val updates = koinInject<UpdateController>()
				val answer by updates.answer.collectAsStateWithLifecycle()
				val shown by updates.sheet.collectAsStateWithLifecycle()
				val checking by updates.checking.collectAsStateWithLifecycle()
				val line = aboutLineOf(answer, shown?.let { it.release to it.phase })
				SettingsGroup {
					SettingsToggleItem(
						content = { Text(stringResource(Res.string.option_check_for_updates)) },
						supportingContent = { Text(stringResource(Res.string.subtitle_check_for_updates)) },
						checked = preferenceManager.checkForUpdates,
						onCheckedChange = { preferenceManager.checkForUpdates = it },
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 0, count = 2)
					)
					// Check now ignores the switch and a skipped version, and always answers in words.
					SegmentedListItem(
						onClick = { updates.checkNow() },
						enabled = !checking,
						shapes = SegmentedListItemDefaults.segmentedShapes(index = 1, count = 2),
						supportingContent = when {
							checking -> { { Text(stringResource(Res.string.update_checking)) } }
							line != null -> { { Text(line.text()) } }
							else -> null
						},
						content = { Text(stringResource(Res.string.update_action_check_now)) }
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
