package app.worbus.update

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
import worbus.composeapp.generated.resources.update_failed
import worbus.composeapp.generated.resources.update_install_aborted
import worbus.composeapp.generated.resources.update_latest
import worbus.composeapp.generated.resources.update_permission_explain
import worbus.composeapp.generated.resources.update_you_have
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UpdateSheetStateTest {
	private val release = GitHubRelease(tag = "v0.9.1", url = "https://example.test/r")
	private fun view(phase: SheetPhase, size: Long? = 38_000_000) = updateSheetStateOf(release, "0.9.0", phase, size)

	@Test
	fun offer() {
		val v = view(SheetPhase.Offer())
		assertEquals(Copy(Res.string.update_available_title, listOf("0.9.1")), v.title)
		assertEquals(Copy(Res.string.update_you_have, listOf("0.9.0")), v.line)
		assertEquals(Copy(Res.string.update_action_download_size, listOf("38.0 MB")), v.primary)
		assertEquals(Copy(Res.string.update_action_later), v.secondary)
		assertEquals(Copy(Res.string.update_closes_to_update), v.note)
		assertTrue(v.showSkip)
		assertNull(v.percent)
		assertEquals(Copy(Res.string.update_action_download), view(SheetPhase.Offer(), size = null).primary)
	}

	@Test
	fun megabytesHaveOneDecimal() {
		assertEquals("38.0 MB", megabytes(38_000_000))
		assertEquals("123.5 MB", megabytes(123_456_789))
		assertEquals("0.1 MB", megabytes(50_000))
	}

	@Test
	fun downloading() {
		val v = view(SheetPhase.Downloading(42))
		assertEquals(42, v.percent)
		assertNull(v.primary)
		assertEquals(Copy(Res.string.update_action_hide), v.secondary)
		assertFalse(v.showSkip)
	}

	@Test
	fun needsPermission() {
		val v = view(SheetPhase.NeedsPermission)
		assertEquals(Copy(Res.string.update_action_allow), v.primary)
		assertEquals(Copy(Res.string.update_permission_explain), v.note)
	}

	@Test
	fun problem() {
		val message = Copy(Res.string.update_failed, listOf("checksum does not match"))
		val v = view(SheetPhase.Problem(message, retry = false))
		assertEquals(Copy(Res.string.update_action_open_release_page), v.primary)
		assertEquals(message, v.note)
		// A download that broke off can be tried again; the page is still one tap away.
		val r = view(SheetPhase.Problem(Copy(Res.string.update_failed, listOf("incomplete download")), retry = true))
		assertEquals(Copy(Res.string.update_action_try_again), r.primary)
		assertEquals(Copy(Res.string.update_action_open_release_page), r.secondary)
	}

	@Test
	fun abortedReturnsToOffer() {
		val phase = phaseAfterInstall(InstallEvent.Aborted)
		assertEquals(SheetPhase.Offer(Copy(Res.string.update_install_aborted)), phase)
		assertEquals(Copy(Res.string.update_install_aborted), view(phase).note)
		assertEquals(SheetPhase.NeedsPermission, phaseAfterInstall(InstallEvent.NeedsPermission))
		assertEquals(SheetPhase.Installing, phaseAfterInstall(InstallEvent.Started))
	}

	@Test
	fun aboutLine() {
		assertEquals(Copy(Res.string.update_latest, listOf("0.9.0")), aboutLineOf(UpdateAnswer.None("0.9.0"), null))
		assertEquals(Copy(Res.string.update_couldnt_check, listOf("no network")), aboutLineOf(UpdateAnswer.Failed("no network"), null))
		assertEquals(
			Copy(Res.string.update_downloading_line, listOf("0.9.1", "42%")),
			aboutLineOf(UpdateAnswer.None("0.9.0"), release to SheetPhase.Downloading(42))
		)
		assertEquals(Copy(Res.string.update_available_title, listOf("0.9.1")), aboutLineOf(UpdateAnswer.Available(release, "0.9.0"), null))
		assertNull(aboutLineOf(null, null))
		assertNull(aboutLineOf(UpdateAnswer.Off, null))
	}
}
