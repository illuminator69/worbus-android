package app.worbus.ui.components.common

import app.worbus.domain.manager.ActivityRequest
import app.worbus.domain.manager.LbFillEntry
import app.worbus.domain.manager.LbFillStatus
import app.worbus.domain.manager.asLedgerRow
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.lbbot_fail_no_source
import worbus.composeapp.generated.resources.lbbot_fail_other_versions
import worbus.composeapp.generated.resources.lbbot_fill_own_titles
import worbus.composeapp.generated.resources.lbbot_fill_wishlist_hint
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * B-650 / S-161 (contract C-8): the failure card of a fill lb-bot refused because the picked folder's
 * files are named as other versions, and the line a forced fill says where `leftOut`'s is said. The
 * same row is in PROTOCOL §15.2 and Worbus for desktop's `fill-vocabulary.ts`.
 */
class FillOtherVersionsTest {
	private val reason = "@bob's folder holds only other versions of this album's tracks (live)."

	private fun entry(
		refusal: String = "other_versions",
		forceable: Boolean = true,
		kind: String = "no_source",
		state: String = "failed",
		outcome: String = "failed",
		settled: Boolean = true,
		overruleNames: Boolean = false,
		isGap: Boolean = false
	) = LbFillEntry(
		key = "rg-1", isGap = isGap, rgid = if (isGap) "" else "rg-1", groupId = "", releaseMbid = "rel-1",
		artist = "After", album = "After EP", quality = "", state = state, outcome = outcome, reason = reason,
		percent = 40, done = 2, total = 5, mp3WouldHelp = false, failureKind = kind, retryable = true, attempts = 1,
		settled = settled, startedAt = 0L, finishedAt = 0L, canTryAnotherSource = true, lastSource = "bob",
		refusal = refusal, forceable = forceable, overruleNames = overruleNames
	)

	private fun view(e: LbFillEntry) = describeFill(e, now = 0L, wishlistAvailable = true)

	@Test
	fun theRefusalHasItsOwnHeadlineAndLbBotsReasonBelow() {
		val v = view(entry())
		assertEquals(FillText.Res(Res.string.lbbot_fail_other_versions), v.headline)
		assertTrue(FillText.Raw(reason) in v.sublines, v.sublines.toString())
	}

	@Test
	fun itOffersNoWishlistAndSaysNoWishlistLine() {
		val v = view(entry())
		assertFalse(FillButton.WISHLIST in v.buttons, v.buttons.toString())
		assertTrue(v.explain != FillText.Res(Res.string.lbbot_fill_wishlist_hint), v.explain.toString())
	}

	@Test
	fun tryAnotherSourceStaysAndDownloadItAnywayIsThereWhenForceable() {
		val v = view(entry())
		assertTrue(FillButton.TRY_ANOTHER in v.buttons, v.buttons.toString())
		assertTrue(FillButton.DOWNLOAD_ANYWAY in v.buttons, v.buttons.toString())
	}

	@Test
	fun withoutForceableThereIsNoDownloadItAnyway() {
		// lb-bot strips `forceable` for a non-admin, and leaves it false for a row it holds no folder for.
		val v = view(entry(forceable = false))
		assertEquals(FillText.Res(Res.string.lbbot_fail_other_versions), v.headline)
		assertFalse(FillButton.DOWNLOAD_ANYWAY in v.buttons, v.buttons.toString())
		assertFalse(FillButton.WISHLIST in v.buttons, v.buttons.toString())
	}

	@Test
	fun anotherNoSourceFailureIsTodaysCard() {
		val v = view(entry(refusal = "", forceable = false))
		assertEquals(FillText.Res(Res.string.lbbot_fail_no_source), v.headline)
		assertTrue(FillButton.WISHLIST in v.buttons)
		assertFalse(FillButton.DOWNLOAD_ANYWAY in v.buttons)
		// `forceable` alone, without the refusal, offers nothing either.
		assertFalse(FillButton.DOWNLOAD_ANYWAY in view(entry(refusal = "", forceable = true)).buttons)
	}

	@Test
	fun aRunningFillOffersNoDownloadItAnyway() {
		val v = view(entry(state = "downloading", outcome = "running", settled = false))
		assertFalse(FillButton.DOWNLOAD_ANYWAY in v.buttons)
	}

	@Test
	fun theHeadlineIsTheSameOnARowOnlyLbBotKnows() {
		val row = ActivityRequest(
			releaseMbid = "rel-1", rgid = "rg-1", state = "failed", failureKind = "no_source",
			refusal = "other_versions", reason = reason
		).asLedgerRow()
		val v = describeFill(row, now = 0L, wishlistAvailable = false)
		assertEquals(FillText.Res(Res.string.lbbot_fail_other_versions), v.headline)
		assertFalse(FillButton.DOWNLOAD_ANYWAY in v.buttons)
		assertEquals(Res.string.lbbot_fail_other_versions, failureHeadline("no_source", "other_versions"))
		assertEquals(Res.string.lbbot_fail_no_source, failureHeadline("no_source", ""))
	}

	// --- "Filed under their own titles." -------------------------------------------------------

	private val ownTitles = FillText.Res(Res.string.lbbot_fill_own_titles)

	@Test
	fun aForcedFillSaysSoWhereLeftOutIsSaid() {
		val downloading = view(entry(refusal = "", forceable = false, state = "downloading", outcome = "running",
			settled = false, overruleNames = true))
		assertTrue(downloading.sublines.any { it == ownTitles || (it is FillText.Joined && ownTitles in it.parts) },
			downloading.sublines.toString())
		val done = view(entry(refusal = "", forceable = false, state = "verified", outcome = "done", overruleNames = true))
		assertTrue(ownTitles in done.sublines, done.sublines.toString())
	}

	@Test
	fun anOrdinaryFillSaysNothingOfTitles() {
		val done = view(entry(refusal = "", forceable = false, state = "verified", outcome = "done"))
		assertFalse(ownTitles in done.sublines, done.sublines.toString())
	}

	@Test
	fun theSheetsStatusLineSaysItToo() {
		val status = LbFillStatus(state = "verified", overruleNames = true, leftOut = 0)
		assertEquals(ownTitles, fillDetailLine(status))
		assertNull(fillDetailLine(LbFillStatus(state = "verified", overruleNames = false, leftOut = 0)))
		assertNull(fillDetailLine(LbFillStatus(state = "verified", leftOut = 0)))
	}
}
