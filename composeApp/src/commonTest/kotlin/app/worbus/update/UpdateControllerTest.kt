package app.worbus.update

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.update_failed
import worbus.composeapp.generated.resources.update_install_aborted
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The update sheet's flow over fakes: what the user sees after each tap and each install outcome. */
class UpdateControllerTest {
	private val day = 24L * 60 * 60 * 1000
	private val releaseBody = """{"tag_name":"v0.9.1","html_url":"https://example.test/r","body":"notes",""" +
		""""assets":[{"name":"Worbus-v0.9.1.apk","size":38000000,"browser_download_url":"https://example.test/a.apk"}]}"""

	private class FakePrefs(override var popups: Boolean = true) : UpdatePrefs {
		override var skipped: String = ""
		override var lastCheckMs: Long = 0L
		override var pending: String = ""
	}

	private class FakeActions : UpdateActions {
		var cleared = 0
		var canInstallNow = true
		var permissionPages = 0
		val installed = mutableListOf<String>()
		var fail: UpdateProblem? = null
		var installPending = false
		var hold: kotlinx.coroutines.CompletableDeferred<Unit>? = null
		var percentLater: ((Int) -> Unit)? = null
		override suspend fun clear() { cleared++ }
		override fun resumePendingInstall() = installPending
		override suspend fun fetchVerified(release: GitHubRelease, onPercent: (Int) -> Unit, onVerifying: () -> Unit): String {
			onPercent(50)
			hold?.let { percentLater = onPercent; it.await() }
			fail?.let { throw it }
			onVerifying()
			return "/cache/updates/Worbus-v0.9.1.apk"
		}
		override fun canInstall() = canInstallNow
		override fun openPermissionPage() { permissionPages++ }
		override suspend fun install(path: String) { installed += path }
	}

	private val scope = CoroutineScope(Job() + Dispatchers.Unconfined)
	private var calls = 0
	private var now = 10 * day
	private val prefs = FakePrefs()
	private val actions = FakeActions()
	private var status = 200
	private var body = releaseBody
	private fun controller(status: Int = 200, body: String = releaseBody): UpdateController {
		this.status = status
		this.body = body
		return UpdateController(
			prefs = prefs, actions = actions,
			checker = UpdateChecker(offered = true) { calls++; this.status to this.body },
			current = "0.9.0", scope = scope, now = { now }, resumeGraceMs = 0
		)
	}

	@AfterTest
	fun tearDown() = scope.cancel()

	private fun UpdateController.waitIdle() = runBlocking { withTimeout(5_000) { checking.first { !it } } }

	@Test
	fun launchClearsOldFilesThenChecksWhenDue() {
		val c = controller()
		c.start()
		c.waitIdle()
		assertEquals(1, actions.cleared)
		assertEquals(1, calls)
		assertEquals(now, prefs.lastCheckMs)
		assertEquals(SheetPhase.Offer(), c.sheet.value?.phase)
		assertTrue(c.visible.value)
		c.start() // a recomposition, not a second launch
		assertEquals(1, calls)
	}

	@Test
	fun notDueOrSwitchedOffNeverCallsOut() {
		prefs.lastCheckMs = now - day / 2
		controller().apply { start(); waitIdle() }
		assertEquals(0, calls)
		prefs.lastCheckMs = 0
		prefs.popups = false
		controller().apply { start(); waitIdle() }
		assertEquals(0, calls)
	}

	@Test
	fun checkNowIgnoresTheSwitchAndTheSkip() {
		prefs.popups = false
		prefs.skipped = "0.9.1"
		val c = controller()
		c.checkNow()
		c.waitIdle()
		assertIs<UpdateAnswer.Available>(c.answer.value)
		assertEquals(SheetPhase.Offer(), c.sheet.value?.phase)
	}

	@Test
	fun aFailedAutomaticCheckShowsNoSheet() {
		val c = controller(status = 429)
		c.start()
		c.waitIdle()
		assertNull(c.sheet.value)
		assertEquals(UpdateAnswer.Failed("GitHub rate limit, try later"), c.answer.value)
	}

	@Test
	fun downloadThenInstall() {
		val c = controller().apply { start(); waitIdle() }
		c.download()
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
		assertEquals(listOf("/cache/updates/Worbus-v0.9.1.apk"), actions.installed)
	}

	@Test
	fun permissionFirstThenInstallOnReturn() {
		actions.canInstallNow = false
		val c = controller().apply { start(); waitIdle() }
		c.download()
		assertEquals(SheetPhase.NeedsPermission, c.sheet.value?.phase)
		c.allow()
		assertEquals(1, actions.permissionPages)
		c.onResume() // came back without allowing
		assertEquals(SheetPhase.NeedsPermission, c.sheet.value?.phase)
		assertTrue(actions.installed.isEmpty())
		actions.canInstallNow = true
		c.onResume()
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
		assertEquals(1, actions.installed.size)
	}

	@Test
	fun cancelledConfirmScreenGoesBackToOffer() {
		val c = controller().apply { start(); waitIdle() }
		c.download()
		c.onInstallEvent(InstallEvent.Aborted)
		assertEquals(SheetPhase.Offer(Copy(Res.string.update_install_aborted)), c.sheet.value?.phase)
		assertTrue(c.visible.value)
	}

	@Test
	fun aFailedDownloadSaysWhyAndCanBeTriedAgain() {
		actions.fail = UpdateProblem("incomplete download", retry = true)
		val c = controller().apply { start(); waitIdle() }
		c.download()
		assertEquals(SheetPhase.Problem(Copy(Res.string.update_failed, listOf("incomplete download")), retry = true), c.sheet.value?.phase)
		assertTrue(actions.installed.isEmpty())
		actions.fail = null
		c.download()
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
	}

	@Test
	fun laterAndSkip() {
		val c = controller().apply { start(); waitIdle() }
		c.later()
		assertNull(c.sheet.value)
		assertEquals("", prefs.skipped)
		c.checkNow()
		c.waitIdle()
		c.skip()
		assertNull(c.sheet.value)
		assertEquals("0.9.1", prefs.skipped)
	}

	@Test
	fun hideKeepsTheDownloadAndAProblemBringsTheSheetBack() {
		actions.fail = UpdateProblem("checksum does not match", retry = false)
		val c = controller().apply { start(); waitIdle() }
		c.hide()
		assertFalse(c.visible.value)
		c.download()
		assertTrue(c.visible.value)
		assertIs<SheetPhase.Problem>(c.sheet.value?.phase)
	}
	@Test
	fun aFailedAutomaticCheckIsNotStampedSoTheNextHourRetries() {
		controller(status = 429).apply { start(); waitIdle() }
		assertEquals(0L, prefs.lastCheckMs)
	}

	@Test
	fun installingWithNoAnswerFromAndroidGoesBackToOfferOnReturn() {
		val c = controller().apply { start(); waitIdle() }
		c.download()
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
		actions.installPending = true // the confirm screen is still there: it is shown again, phase kept
		c.onResume()
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
		actions.installPending = false // the session is gone and no status came
		c.onResume()
		assertEquals(SheetPhase.Offer(Copy(Res.string.update_install_aborted)), c.sheet.value?.phase)
		assertTrue(c.visible.value)
	}

	@Test
	fun aDownloadTheUserAskedForIsOfferedAgainAfterTheProcessDies() {
		controller().apply { start(); waitIdle() }.download()
		assertEquals("0.9.1", prefs.pending)
		assertEquals(now, prefs.lastCheckMs) // the relaunch below is not due for its daily check
		val relaunched = controller().apply { start(); waitIdle() }
		assertEquals(2, calls)
		assertEquals(SheetPhase.Offer(), relaunched.sheet.value?.phase)
		assertTrue(relaunched.visible.value)
	}

	@Test
	fun aPendingVersionNoLongerNewerIsForgotten() {
		prefs.lastCheckMs = now
		prefs.pending = "0.9.0" // the update went through: this copy is 0.9.0
		controller().apply { start(); waitIdle() }
		assertEquals("", prefs.pending)
		assertEquals(0, calls)
	}

	@Test
	fun aNewerReleaseReplacesADownloadInProgress() = runBlocking {
		actions.hold = kotlinx.coroutines.CompletableDeferred()
		val c = controller().apply { start(); waitIdle() }
		c.download()
		assertEquals(SheetPhase.Downloading(50), c.sheet.value?.phase)
		body = body.replace("v0.9.1", "v0.9.2").replace("Worbus-v0.9.1.apk", "Worbus-v0.9.2.apk")
		c.checkNow()
		c.waitIdle()
		assertEquals("v0.9.2", c.sheet.value?.release?.tag)
		assertEquals(SheetPhase.Offer(), c.sheet.value?.phase)
		actions.percentLater?.invoke(80) // a late write from the old download
		assertEquals(SheetPhase.Offer(), c.sheet.value?.phase)
		actions.hold = null
		c.download() // not ignored: the old job was cancelled
		assertEquals(SheetPhase.Installing, c.sheet.value?.phase)
	}
}
