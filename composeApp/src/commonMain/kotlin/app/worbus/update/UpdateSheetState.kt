package app.worbus.update

import org.jetbrains.compose.resources.StringResource
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.update_action_allow
import worbus.composeapp.generated.resources.update_action_download
import worbus.composeapp.generated.resources.update_action_download_size
import worbus.composeapp.generated.resources.update_action_hide
import worbus.composeapp.generated.resources.update_action_later
import worbus.composeapp.generated.resources.update_action_open_release_page
import worbus.composeapp.generated.resources.update_action_try_again
import worbus.composeapp.generated.resources.update_available_title
import worbus.composeapp.generated.resources.update_closes_to_update
import worbus.composeapp.generated.resources.update_couldnt_check
import worbus.composeapp.generated.resources.update_downloading_line
import worbus.composeapp.generated.resources.update_install_aborted
import worbus.composeapp.generated.resources.update_install_failed
import worbus.composeapp.generated.resources.update_installing
import worbus.composeapp.generated.resources.update_latest
import worbus.composeapp.generated.resources.update_permission_explain
import worbus.composeapp.generated.resources.update_verifying
import worbus.composeapp.generated.resources.update_you_have

/** One line of the sheet: a string resource and its arguments, so a host test reads it without a device. */
data class Copy(val res: StringResource, val args: List<String> = emptyList())

/** What Android's installer reported (ApkInstaller on Android). */
sealed interface InstallEvent {
	data object NeedsPermission : InstallEvent
	data object Started : InstallEvent
	data object Aborted : InstallEvent
	data class Failed(val reason: String) : InstallEvent
}

sealed interface SheetPhase {
	/** [note] replaces "Worbus will close to update." after an install that did not happen. */
	data class Offer(val note: Copy? = null) : SheetPhase
	data class Downloading(val percent: Int) : SheetPhase
	data object Verifying : SheetPhase
	data object NeedsPermission : SheetPhase
	data object Installing : SheetPhase

	/** [retry]: a download that broke off may be tried again; a bad checksum or key may not. */
	data class Problem(val message: Copy, val retry: Boolean) : SheetPhase
}

data class SheetView(
	val title: Copy,
	val line: Copy,
	val primary: Copy?,
	val secondary: Copy?,
	val showSkip: Boolean,
	val percent: Int?,
	val note: Copy?
)

/** Decimal megabytes with one decimal, as the desktop's popup writes them: `38.0 MB`. */
fun megabytes(bytes: Long): String {
	val tenths = (bytes + 50_000) / 100_000
	return "${tenths / 10}.${tenths % 10} MB"
}

fun versionOf(release: GitHubRelease): String = release.tag.removePrefix("v")

fun updateSheetStateOf(release: GitHubRelease, current: String, phase: SheetPhase, sizeBytes: Long?): SheetView {
	val title = Copy(Res.string.update_available_title, listOf(versionOf(release)))
	val line = Copy(Res.string.update_you_have, listOf(current))
	val later = Copy(Res.string.update_action_later)
	val hide = Copy(Res.string.update_action_hide)
	val page = Copy(Res.string.update_action_open_release_page)
	return when (phase) {
		is SheetPhase.Offer -> SheetView(
			title, line,
			primary = if (sizeBytes != null && sizeBytes > 0) {
				Copy(Res.string.update_action_download_size, listOf(megabytes(sizeBytes)))
			} else Copy(Res.string.update_action_download),
			secondary = later, showSkip = true, percent = null,
			note = phase.note ?: Copy(Res.string.update_closes_to_update)
		)
		is SheetPhase.Downloading -> SheetView(title, line, null, hide, showSkip = false, percent = phase.percent, note = null)
		SheetPhase.Verifying -> SheetView(title, line, null, hide, showSkip = false, percent = null, note = Copy(Res.string.update_verifying))
		SheetPhase.NeedsPermission -> SheetView(
			title, line, Copy(Res.string.update_action_allow), later, showSkip = false, percent = null,
			note = Copy(Res.string.update_permission_explain)
		)
		SheetPhase.Installing -> SheetView(title, line, null, hide, showSkip = false, percent = null, note = Copy(Res.string.update_installing))
		is SheetPhase.Problem -> SheetView(
			title, line,
			primary = if (phase.retry) Copy(Res.string.update_action_try_again) else page,
			secondary = if (phase.retry) page else later,
			showSkip = true, percent = null, note = phase.message
		)
	}
}

/** Where the sheet goes when Android's installer answers. */
fun phaseAfterInstall(event: InstallEvent): SheetPhase = when (event) {
	InstallEvent.NeedsPermission -> SheetPhase.NeedsPermission
	InstallEvent.Started -> SheetPhase.Installing
	InstallEvent.Aborted -> SheetPhase.Offer(Copy(Res.string.update_install_aborted))
	is InstallEvent.Failed -> SheetPhase.Problem(Copy(Res.string.update_install_failed, listOf(event.reason)), retry = false)
}

/** The line under About's Check now: a download in progress first, else the last check's answer. */
fun aboutLineOf(answer: UpdateAnswer?, shown: Pair<GitHubRelease, SheetPhase>?): Copy? {
	val phase = shown?.second
	if (phase is SheetPhase.Downloading) {
		return Copy(Res.string.update_downloading_line, listOf(versionOf(shown.first), "${phase.percent}%"))
	}
	return when (answer) {
		is UpdateAnswer.None -> Copy(Res.string.update_latest, listOf(answer.current))
		is UpdateAnswer.Failed -> Copy(Res.string.update_couldnt_check, listOf(answer.reason))
		is UpdateAnswer.Available -> Copy(Res.string.update_available_title, listOf(versionOf(answer.release)))
		UpdateAnswer.Off, null -> null
	}
}
