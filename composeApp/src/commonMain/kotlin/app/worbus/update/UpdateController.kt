package app.worbus.update

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.update_failed

/** The three stored values the update sheet reads (PreferenceManager on Android). */
interface UpdatePrefs {
	/** "Show a popup when a new version is out": the existing `checkForUpdates`. */
	var popups: Boolean
	var skipped: String
	var lastCheckMs: Long

	/** The version whose Download the user pressed, until it is installed, refused or put off. */
	var pending: String
}

/** A download that may not go on to the installer, in the words the sheet shows. */
class UpdateProblem(val reason: String, val retry: Boolean) : Exception(reason)

/**
 * What only Android can do. A plain interface, no `expect`: Android is the only platform
 * (I-060). Implemented in androidMain, bound in PlatformModule.android.kt.
 */
interface UpdateActions {
	/** Deletes whatever an earlier download or install left in the cache. */
	suspend fun clear()

	/**
	 * Back in Worbus while installing: true when the install session is still open (its confirm
	 * screen is shown again from the foreground), false when it is gone with no answer.
	 */
	fun resumePendingInstall(): Boolean

	/**
	 * Downloads the release's APK and checks its size, its SHA256SUMS line and its signing key;
	 * the verified file's path. Throws [UpdateProblem].
	 */
	suspend fun fetchVerified(release: GitHubRelease, onPercent: (Int) -> Unit, onVerifying: () -> Unit): String
	fun canInstall(): Boolean
	fun openPermissionPage()

	/** Commits an install session; the outcome comes back through [UpdateController.onInstallEvent]. */
	suspend fun install(path: String)
}

/**
 * The update sheet's state (I-086), one per process: the sheet composed at the app's root and
 * About's Check now must see the same state, and each page has its own ViewModel store.
 */
class UpdateController(
	private val prefs: UpdatePrefs,
	private val actions: UpdateActions,
	private val checker: UpdateChecker,
	val current: String,
	private val scope: CoroutineScope,
	private val now: () -> Long,
	private val log: (String) -> Unit = {},
	private val resumeGraceMs: Long = 2_000
) {
	data class Shown(val release: GitHubRelease, val phase: SheetPhase)

	private val _sheet = MutableStateFlow<Shown?>(null)

	/** The release on offer and where its sheet is; null when there is nothing to show. */
	val sheet: StateFlow<Shown?> = _sheet.asStateFlow()

	private val _visible = MutableStateFlow(false)

	/** False after Hide: the download goes on and the sheet comes back when it needs the user. */
	val visible: StateFlow<Boolean> = _visible.asStateFlow()

	private val _answer = MutableStateFlow<UpdateAnswer?>(null)
	val answer: StateFlow<UpdateAnswer?> = _answer.asStateFlow()

	private val _checking = MutableStateFlow(false)
	val checking: StateFlow<Boolean> = _checking.asStateFlow()

	private val checks = Mutex()
	private var started = false
	private var download: Job? = null
	private var downloading: GitHubRelease? = null
	private var verifiedPath: String? = null
	private var askedForPermission = false

	/** Once per process, after login: old files go, then the automatic check, again every 24 h while it runs. */
	fun start() {
		if (started) return
		started = true
		scope.launch {
			runCatching { actions.clear() }
			// A Download the user pressed before the process died (low memory, swiped away, the
			// unknown-apps page): offered again at once, not at the next daily check.
			val pending = prefs.pending
			if (pending.isNotEmpty()) {
				if (isNewer(pending, current)) check(manual = true) else prefs.pending = ""
			}
			while (true) {
				if (prefs.popups && dueForCheck(prefs.lastCheckMs, now())) {
					// Stamped only when GitHub answered: a failed check is tried again next hour.
					if (check(manual = false) !is UpdateAnswer.Failed) prefs.lastCheckMs = now()
				}
				delay(HOUR_MS)
			}
		}
	}

	/** About's Check now: ignores the switch and a stored skip, and always answers in words. */
	fun checkNow() {
		scope.launch { check(manual = true) }
	}

	private suspend fun check(manual: Boolean): UpdateAnswer = checks.withLock {
		_checking.value = true
		try {
			val answer = checker.check(current, prefs.skipped, manual)
			_answer.value = answer
			when (answer) {
				is UpdateAnswer.Available -> offer(answer.release, manual)
				is UpdateAnswer.Failed -> log("update check failed (${if (manual) "manual" else "automatic"}): ${answer.reason}")
				else -> Unit
			}
			answer
		} finally {
			_checking.value = false
		}
	}

	private fun offer(release: GitHubRelease, manual: Boolean) {
		val shown = _sheet.value
		val busy = shown != null && versionOf(shown.release) == versionOf(release) &&
			shown.phase !is SheetPhase.Offer && shown.phase !is SheetPhase.Problem
		if (!busy) {
			// A newer release replaces one still downloading: that download stops, so Download works.
			if (downloading?.let { versionOf(it) != versionOf(release) } == true) {
				download?.cancel()
				downloading = null
			}
			_sheet.value = Shown(release, SheetPhase.Offer())
		}
		if (!busy || manual) _visible.value = true
	}

	/** A phase written by the work for [release]; dropped when the sheet shows another release by now. */
	private fun setPhaseFor(release: GitHubRelease, phase: SheetPhase) {
		if (_sheet.value?.release?.let(::versionOf) == versionOf(release)) setPhase(phase)
	}

	private fun setPhase(phase: SheetPhase) {
		val shown = _sheet.value ?: return
		_sheet.value = shown.copy(phase = phase)
		if (phase is SheetPhase.Offer || phase is SheetPhase.Problem || phase is SheetPhase.NeedsPermission) {
			_visible.value = true
		}
	}

	/** Download, or Try again. One at a time. */
	fun download() {
		val release = _sheet.value?.release ?: return
		if (download?.isActive == true) return
		prefs.pending = versionOf(release)
		downloading = release
		setPhase(SheetPhase.Downloading(0))
		download = scope.launch {
			try {
				val path = actions.fetchVerified(
					release,
					onPercent = { setPhaseFor(release, SheetPhase.Downloading(it)) },
					onVerifying = { setPhaseFor(release, SheetPhase.Verifying) }
				)
				verifiedPath = path
				installOrAsk(path)
			} catch (e: CancellationException) {
				throw e
			} catch (e: UpdateProblem) {
				log("update ${versionOf(release)} refused: ${e.reason}")
				setPhaseFor(release, SheetPhase.Problem(Copy(Res.string.update_failed, listOf(e.reason)), e.retry))
			} catch (e: Exception) {
				log("update ${versionOf(release)} failed: ${e.message}")
				setPhaseFor(release, SheetPhase.Problem(Copy(Res.string.update_failed, listOf("incomplete download")), retry = true))
			} finally {
				if (downloading === release) downloading = null
			}
		}
	}

	private suspend fun installOrAsk(path: String) {
		if (!actions.canInstall()) {
			setPhase(SheetPhase.NeedsPermission)
			return
		}
		setPhase(SheetPhase.Installing)
		actions.install(path)
	}

	/** Allow: Android's "install unknown apps" page for Worbus. */
	fun allow() {
		askedForPermission = true
		actions.openPermissionPage()
	}

	/** Back from the permission page (ON_RESUME): install if it was allowed, else keep asking. */
	fun onResume() {
		if (_sheet.value?.phase == SheetPhase.Installing) {
			// Android may never answer: its confirm screen was blocked (Worbus was in the background) or
			// left by Home. Shown again if the session is open; otherwise back to Download, with why.
			scope.launch {
				delay(resumeGraceMs) // a Cancel's status broadcast may still be on its way
				if (_sheet.value?.phase == SheetPhase.Installing && !actions.resumePendingInstall()) {
					verifiedPath = null
					onInstallEvent(InstallEvent.Aborted)
				}
			}
			return
		}
		if (_sheet.value?.phase != SheetPhase.NeedsPermission || !askedForPermission) return
		val path = verifiedPath ?: return
		if (!actions.canInstall()) return
		askedForPermission = false
		scope.launch { installOrAsk(path) }
	}

	fun onInstallEvent(event: InstallEvent) {
		if (event is InstallEvent.Aborted || event is InstallEvent.Failed) verifiedPath = null
		if (event is InstallEvent.Aborted) prefs.pending = ""
		if (event is InstallEvent.Failed) log("update install failed: ${event.reason}")
		setPhase(phaseAfterInstall(event))
	}

	/** Later, a swipe or Back: the offer goes; a download in progress keeps going, hidden. */
	fun later() {
		if (_sheet.value?.phase !is SheetPhase.Downloading && _sheet.value?.phase != SheetPhase.Verifying) prefs.pending = ""
		when (_sheet.value?.phase) {
			is SheetPhase.Offer, is SheetPhase.Problem, SheetPhase.NeedsPermission, null -> _sheet.value = null
			else -> Unit
		}
		_visible.value = false
	}

	fun hide() {
		_visible.value = false
	}

	fun skip() {
		val release = _sheet.value?.release ?: return
		prefs.skipped = versionOf(release)
		prefs.pending = ""
		_sheet.value = null
		_visible.value = false
	}

	private companion object {
		const val HOUR_MS = 60L * 60 * 1000
	}
}
