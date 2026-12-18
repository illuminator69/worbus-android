package app.worbus.ui.screens.external

import app.worbus.domain.manager.DownloadsAccess
import app.worbus.domain.manager.LbFillEntry
import app.worbus.domain.manager.LbGapSource
import app.worbus.domain.manager.LbResolvedEdition
import app.worbus.domain.manager.LbWatch
import app.worbus.domain.manager.albumDownloadAnywayRequest
import app.worbus.domain.manager.failureCardAnywayRequest
import app.worbus.ui.components.common.FillButton
import app.worbus.ui.components.common.fillRowButtons
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * B-650 / S-161 (contract C-7, C-8): the request box's two places for "Download it anyway…" — the
 * picker's flagged row and the failure card — and who sees them.
 */
class DownloadAnywayStageTest {
	private fun source(peer: String = "bob", otherVersions: Boolean = false, recommended: Boolean = false) =
		LbGapSource(
			peer = peer, folder = "Music\\$peer", recommended = recommended, artistVerified = true, albumMatchOk = true,
			otherVersions = otherVersions, coverageFull = !otherVersions
		)

	@Test
	fun aFlaggedRowsActionIsDownloadItAnyway() {
		assertEquals(SourceAction.ANYWAY, sourceAction(source(otherVersions = true)))
	}

	@Test
	fun anOrdinaryRowsActionIsTheRequest() {
		assertEquals(SourceAction.REQUEST, sourceAction(source()))
	}

	@Test
	fun noRowChosenIsNoAction() {
		assertEquals(SourceAction.NONE, sourceAction(null))
	}

	@Test
	fun aFlaggedRowIsNeverPreselected() {
		// Even if lb-bot ever marked one recommended: it is known by the field.
		assertNull(preselectedSource(listOf(source(otherVersions = true, recommended = true))))
		assertEquals(1, preselectedSource(listOf(source(otherVersions = true, recommended = true), source(peer = "eve", recommended = true))))
	}

	private fun failed(forceable: Boolean) = LbFillEntry(
		key = "rg-1", isGap = false, rgid = "rg-1", groupId = "", releaseMbid = "rel-1", artist = "A", album = "After",
		quality = "", state = "failed", outcome = "failed", reason = "r", percent = 0, done = 0, total = 0,
		mp3WouldHelp = false, failureKind = "no_source", retryable = true, attempts = 1, settled = true,
		startedAt = 0L, finishedAt = 0L, canTryAnotherSource = true, lastSource = "bob",
		refusal = "other_versions", forceable = forceable
	)

	private fun input(support: Support, fill: LbFillEntry?) = RequestInput(
		support = support, fill = fill, indexed = null, search = SourceSearch.Idle, editionMbid = "ed-1",
		starting = false, wishlistAvailable = true, now = 1_000L
	)

	@Test
	fun theFailureCardOffersItAfterTryAnotherSource() {
		val stage = requestStage(input(Support.YES, failed(forceable = true)))
		assertIs<RequestStage.Failed>(stage)
		val actions = requestActions(stage.view)
		assertTrue(FillButton.DOWNLOAD_ANYWAY in actions, actions.toString())
		assertTrue(actions.indexOf(FillButton.TRY_ANOTHER) < actions.indexOf(FillButton.DOWNLOAD_ANYWAY), actions.toString())
		assertFalse(FillButton.WISHLIST in actions)
	}

	@Test
	fun aNonAdminNeverSeesTheBoxAtAll() {
		// Gated as every download action of the box is: a non-admin's box is not drawn (B-408).
		assertEquals(Support.ADMIN_ONLY, requestSupport(true, DownloadsAccess.ADMIN_ONLY, sourcePicker = true))
		assertEquals(RequestStage.AdminOnly, requestStage(input(Support.ADMIN_ONLY, failed(forceable = true))))
		assertEquals(RequestStage.Absent, requestStage(input(requestSupport(true, DownloadsAccess.ROLE_UNKNOWN, true), failed(forceable = true))))
	}

	// --- review N-4: the view model's two paths, as the pure steps it takes ---------------------

	@Test
	fun theFailureCardsButtonOnlyOpensTheConfirmation() {
		// `fillAction(DOWNLOAD_ANYWAY)` asks; it never reaches FillActions or the network.
		assertEquals(AnywayAsk(source = null), anywayAskFor(FillButton.DOWNLOAD_ANYWAY))
		for (other in FillButton.entries - FillButton.DOWNLOAD_ANYWAY) assertNull(anywayAskFor(other), other.name)
	}

	@Test
	fun nothingIsSentWithoutAnOpenConfirmation() {
		// Cancel, Back and a tap outside close the ask; a "Download anyway" with none open sends nothing.
		assertNull(anywaySendOnConfirm(null))
	}

	@Test
	fun thePickersRowLeadsToTheRequestWithBothSourceFields() {
		val flagged = source(otherVersions = true)
		val send = anywaySendOnConfirm(AnywayAsk(flagged))
		assertEquals(AnywaySend.Picked(flagged), send)
		val body = assertNotNull(
			albumDownloadAnywayRequest("rg-1", "flac", (send as AnywaySend.Picked).source, LbResolvedEdition("rel-1", "A", "After", 5))
		)
		assertEquals("bob", body.sourceUsername)
		assertEquals("Music\\bob", body.sourceFolder)
		assertEquals(true, body.overruleNames)
	}

	@Test
	fun theFailureCardLeadsToTheRequestWithNoSourceFields() {
		val send = anywaySendOnConfirm(assertNotNull(anywayAskFor(FillButton.DOWNLOAD_ANYWAY)))
		assertEquals(AnywaySend.Card, send)
		val row = LbWatch(
			kind = "album", key = "rg-1", releaseMbid = "rel-1", sourcePeer = "bob", sourceFolder = "Music\\bob",
			settled = true, outcome = "failed", refusal = "other_versions", forceable = true
		)
		val body = assertNotNull(failureCardAnywayRequest(row))
		assertNull(body.sourceUsername)
		assertNull(body.sourceFolder)
		assertEquals(true, body.overruleNames)
	}

	@Test
	fun theDownloadsListNeverOffersItWithoutTheConfirmation() {
		// The Downloads page's rows draw the vocabulary's buttons; the one confirmation lives in the album page's box.
		val buttons = fillRowButtons(
			listOf(FillButton.RETRY, FillButton.TRY_ANOTHER, FillButton.DOWNLOAD_ANYWAY, FillButton.DISMISS),
			lbBotOnly = false, canOpen = true, downloadsOn = true, wishlistAvailable = true, rgid = "rg-1"
		)
		assertFalse(FillButton.DOWNLOAD_ANYWAY in buttons, buttons.toString())
		assertTrue(FillButton.TRY_ANOTHER in buttons)
	}
}
