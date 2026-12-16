package app.worbus.ui.components.common

import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbDownloads
import app.worbus.domain.manager.LbFillEntry
import app.worbus.domain.manager.downloadsAfterError
import app.worbus.domain.manager.lbFailureOf
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.lbbot_fail_filed_elsewhere
import worbus.composeapp.generated.resources.lbbot_fill_failed
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** B-574 and B-397 (contract C2), and the two refusals the apps must show whatever the code. */
class FillKindsTest {
	private fun entry(state: String, outcome: String, settled: Boolean, kind: String = "", reason: String = "", source: String = "bob") = LbFillEntry(
		key = "rg-1", isGap = false, rgid = "rg-1", groupId = "", releaseMbid = "rel-1", artist = "After", album = "After EP",
		quality = "", state = state, outcome = outcome, reason = reason, percent = 40, done = 2, total = 5,
		mp3WouldHelp = false, failureKind = kind, retryable = true, attempts = 1, settled = settled,
		startedAt = 0L, finishedAt = 0L, bytesDone = 0L, bytesTotal = 0L, lastSource = source, leftOut = 0
	)

	private fun view(e: LbFillEntry) = describeFill(e, now = 0L, wishlistAvailable = false)

	@Test
	fun aFillFiledAsAnotherAlbumSaysSoAndKeepsTheReasonAsDetail() {
		val sentence = "Downloaded, but filed as 'After (Deluxe)' instead."
		val v = view(entry("failed", "failed", true, kind = "filed_elsewhere", reason = sentence))
		assertEquals(FillText.Res(Res.string.lbbot_fail_filed_elsewhere), v.headline)
		assertTrue(FillText.Raw(sentence) in v.sublines, v.sublines.toString())
	}

	@Test
	fun anOldFailuresReasonIsNotShownUnderARequeuedRow() {
		for (state in listOf("queued", "downloading")) {
			val old = view(entry(state, "", false, kind = "no_source", reason = "x"))
			assertTrue(FillText.Raw("x") !in old.sublines, "$state: ${old.sublines}")
			val note = view(entry(state, "", false, reason = "Trying another source"))
			assertTrue(FillText.Raw("Trying another source") in note.sublines, "$state: ${note.sublines}")
		}
	}

	@Test
	fun aKindThisBuildDoesNotKnowKeepsTheGenericFailureLine() {
		val v = view(entry("failed", "failed", true, kind = "from_the_future", reason = "Because."))
		assertEquals(FillText.Res(Res.string.lbbot_fill_failed), v.headline)
		assertEquals(Res.string.lbbot_fill_failed, failureHeadline("from_the_future"))
	}

	@Test
	fun aSwitchNoteOnAQueuedOrDownloadingFillIsShown() {
		val note = "@peer's folder holds only other versions of this album — queued from @bob instead"
		for (state in listOf("queued", "downloading")) {
			val v = view(entry(state, "running", false, reason = note))
			assertTrue(FillText.Raw(note) in v.sublines, "$state: ${v.sublines}")
		}
	}

	@Test
	fun noReasonAddsNothingToARunningFill() {
		assertEquals(listOf(FillText.Raw("@bob")), view(entry("queued", "running", false)).sublines)
	}

	@Test
	fun aRefusal409WithAnyCodeReachesTheUserAsLbBotsSentence() {
		for (code in listOf("owned", "owned_in_part", "a_code_from_the_future")) {
			val raw = """{"ok": false, "code": "$code", "error": "This album is already in your library."}"""
			val failure = lbFailureOf(409, raw)
			assertIs<LbBotManager.LbError.Rejected>(failure)
			assertEquals("This album is already in your library.", failure.message, code)
			assertEquals(code, failure.code)
			// and it is not read as "downloading is off"
			assertEquals(LbDownloads.ON, downloadsAfterError(LbDownloads.ON, failure), code)
		}
	}

	@Test
	fun aBadGatewayIsBusyNotAnEmptyAnswer() {
		// B-584 (C5): lb-bot answers 502 {"error": "Deezer unavailable: ..."}; cachedGet then hands the Browse feed null.
		assertEquals(LbBotManager.LbError.Busy, lbFailureOf(502, """{"error": "Deezer unavailable: timeout"}"""))
	}
}
