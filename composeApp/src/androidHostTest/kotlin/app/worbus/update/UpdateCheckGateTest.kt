package app.worbus.update

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Update popups (I-086): a release build asks the fork for a newer version; F-Droid never does; a
 * debug build only with a stand-in feed (BuildInfo.UPDATE_FEED), so no walk reaches GitHub.
 */
class UpdateCheckGateTest {

	private val newer = 200 to """{"tag_name":"v0.9.1","html_url":"https://example.test/r","body":""}"""

	@Test
	fun releaseChecks() {
		assertTrue(updateChecksOffered(fdroid = false, debugBuild = false, feedOverride = ""))
	}

	@Test
	fun fdroidNever() {
		assertFalse(updateChecksOffered(fdroid = true, debugBuild = false, feedOverride = ""))
		assertFalse(updateChecksOffered(fdroid = true, debugBuild = true, feedOverride = "http://127.0.0.1:4891"))
	}

	@Test
	fun debugOnlyWithOverride() {
		assertFalse(updateChecksOffered(fdroid = false, debugBuild = true, feedOverride = ""))
		assertTrue(updateChecksOffered(fdroid = false, debugBuild = true, feedOverride = "http://127.0.0.1:4891"))
	}

	@Test
	fun notOfferedNeverCallsOut() = runBlocking {
		var calls = 0
		val checker = UpdateChecker(offered = false) { calls++; newer }
		assertEquals(UpdateAnswer.Off, checker.check("0.9.0", skipped = "", manual = false))
		assertEquals(UpdateAnswer.Off, checker.check("0.9.0", skipped = "", manual = true))
		assertEquals(0, calls)
	}

	@Test
	fun manualCallsOutEvenWhenAutomaticIsOff() = runBlocking {
		// The switch is the caller's: Check now passes manual = true and ignores it.
		var calls = 0
		val checker = UpdateChecker(offered = true) { calls++; newer }
		assertIs<UpdateAnswer.Available>(checker.check("0.9.0", skipped = "0.9.1", manual = true))
		assertEquals(1, calls)
	}

	@Test
	fun aThrownFetchIsAFailureInWords() = runBlocking {
		val logged = mutableListOf<Exception>()
		val offline = UpdateChecker(offered = true, onError = { logged += it }) { throw java.io.IOException("Unable to resolve host") }
		assertEquals(UpdateAnswer.Failed("no network"), offline.check("0.9.0", skipped = "", manual = true))
		val slow = UpdateChecker(offered = true, onError = { logged += it }) { throw java.net.SocketTimeoutException("timeout") }
		assertEquals(UpdateAnswer.Failed("no answer"), slow.check("0.9.0", skipped = "", manual = true))
		assertEquals(2, logged.size)
	}
}
