package app.worbus.domain.manager

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/*
 * B-650 / S-161, "Download it anyway": the app's half of the contract (PLAN-lbbot-download-anyway-
 * 2026-12-17.md, C-1, C-5, C-7, C-8, C-9), against the contract's own bodies. Worbus for desktop's
 * `album-download.harness.ts` holds the same cases.
 */
class DownloadAnywayTest {
	// --- C-1: the two request shapes ----------------------------------------------------------

	private val picked = LbGapSource(peer = "bob", folder = "Music\\After (Live at Brixton)", fileCount = 6)
	private val edition = LbResolvedEdition("rel-1", "After", "After EP", 5)

	private fun sent(request: LbDownloadRequest?): Map<String, Any?> = lbWireJson.parseToJsonElement(
		lbWireJson.encodeToString(LbDownloadRequest.serializer(), assertNotNull(request))
	).jsonObject.toMap()

	@Test
	fun thePickersRowSendsTheKeyWithThePeerAndTheFolder() {
		val body = sent(albumDownloadAnywayRequest("rg-1", "flac", picked, edition))
		assertEquals(JsonPrimitive(true), body["overruleNames"])
		assertEquals(JsonPrimitive("bob"), body["sourceUsername"])
		assertEquals(JsonPrimitive("Music\\After (Live at Brixton)"), body["sourceFolder"])
		assertEquals(JsonPrimitive("rel-1"), body["release_mbid"])
		assertEquals(JsonPrimitive("rg-1"), body["rgid"])
		// lb-bot asks a forced folder for every file itself (C-2); `allFiles` keeps its own meaning.
		assertFalse("allFiles" in body)
		assertFalse("excludeUsers" in body)
	}

	@Test
	fun theFailureCardSendsTheKeyWithNoSourceAtAll() {
		val body = sent(albumDownloadAnywayRequest("rg-1", "", null, edition))
		assertEquals(JsonPrimitive(true), body["overruleNames"])
		assertFalse("sourceUsername" in body)
		assertFalse("sourceFolder" in body)
		assertEquals(JsonPrimitive("rel-1"), body["release_mbid"], "lb-bot reads the folder off THIS release's row")
	}

	@Test
	fun aPeerWithoutItsFolderIsNeverSent() {
		// lb-bot would force the peer's first-ranked folder, which nobody named (review F4).
		assertNull(albumDownloadAnywayRequest("rg-1", "", LbGapSource(peer = "bob", folder = ""), edition))
		assertNull(albumDownloadAnywayRequest("rg-1", "", LbGapSource(peer = "bob", folder = "  "), edition))
		assertNull(albumDownloadAnywayRequest("rg-1", "", LbGapSource(peer = "", folder = "x"), edition))
		assertNull(albumDownloadAnywayRequest("", "", picked, edition))
	}

	private fun failedRow(allowMp3: Boolean) = LbWatch(
		kind = "album", key = "rg-1", releaseMbid = "rel-1", quality = "flac", artist = "After", album = "After EP",
		editionTotalTracks = 5, sourcePeer = "bob", sourceFolder = "Music\\After (Live at Brixton)",
		settled = true, outcome = "failed", refusal = REFUSAL_OTHER_VERSIONS, forceable = true, allowMp3 = allowMp3
	)

	@Test
	fun theFailureCardKeepsTheRowsMp3OptInAndNamesNoSource() {
		// Review N-1: as a retry resends it (`allowMp3 || watch.allowMp3`); desktop sends it too.
		val body = sent(failureCardAnywayRequest(failedRow(allowMp3 = true)))
		assertEquals(JsonPrimitive(true), body["allowMp3"])
		assertEquals(JsonPrimitive(true), body["overruleNames"])
		assertFalse("sourceUsername" in body, "the card names no source, though the row knows its peer")
		assertFalse("sourceFolder" in body)
		assertEquals(JsonPrimitive("rel-1"), body["release_mbid"])
		assertEquals(JsonPrimitive("rg-1"), body["rgid"])
		assertEquals(JsonPrimitive("flac"), body["quality"])
	}

	@Test
	fun theFailureCardOfARowWithoutTheOptInSendsNone() {
		// The retry's own shape: the opt-in is omitted rather than sent false.
		val body = sent(failureCardAnywayRequest(failedRow(allowMp3 = false)))
		assertFalse("allowMp3" in body, body.toString())
		assertEquals(JsonPrimitive(true), body["overruleNames"])
	}

	@Test
	fun aGapRowHasNoFailureCardRequest() {
		assertNull(failureCardAnywayRequest(failedRow(allowMp3 = false).copy(kind = "gap")))
	}

	@Test
	fun theKeyIsNeverSentFalse() {
		// An ordinary download carries no key at all; there is no request with `overruleNames: false`.
		val plain = lbWireJson.encodeToString(
			LbDownloadRequest.serializer(),
			albumDownloadRequest("rg-1", "flac", picked, edition, allFiles = true)
		)
		assertFalse("overruleNames" in plain, plain)
	}

	// --- C-1 / C-8: the answer's echo ---------------------------------------------------------

	private fun answer(extra: String): LbDownloadResult = albumDownloadResult(
		lbWireJson.decodeFromString(
			LbDownloadResponse.serializer(),
			"""{"ok":true,"existing":false,"resolved":{"release_mbid":"rel-1"}$extra}"""
		)
	)

	@Test
	fun theEchoIsReadAsSentAndAbsentStaysAbsent() {
		assertEquals(true, answer(""","overruleNames":true""").overruleNames)
		assertEquals(false, answer(""","overruleNames":false""").overruleNames)
		assertNull(answer("").overruleNames)
	}

	@Test
	fun aNewForcedFillSaysNothingMore() {
		assertEquals(AnywayNote.None, anywayNote(ok = true, existing = false, echo = true))
	}

	@Test
	fun aFillAlreadyRunningUnforcedIsSaidAsNotChanged() {
		assertEquals(AnywayNote.AlreadyRunning, anywayNote(ok = true, existing = true, echo = false))
	}

	@Test
	fun noEchoIsAServerThatDidNotTakeIt() {
		// An older lb-bot, or a hub that dropped the key: nothing is claimed about the filing.
		assertEquals(AnywayNote.NotTaken, anywayNote(ok = true, existing = false, echo = null))
		assertEquals(AnywayNote.NotTaken, anywayNote(ok = true, existing = true, echo = null))
		assertEquals(AnywayNote.NotTaken, anywayNote(ok = true, existing = false, echo = false))
	}

	@Test
	fun aRunningFillThatIsAlreadyForcedNeedsNoNote() {
		assertEquals(AnywayNote.None, anywayNote(ok = true, existing = true, echo = true))
	}

	@Test
	fun anAnswerThatStartedNothingSaysNoNote() {
		listOf(true, false, null).forEach { echo ->
			assertEquals(AnywayNote.None, anywayNote(ok = false, existing = false, echo = echo), "echo=$echo")
		}
	}

	@Test
	fun aStaleSourceIsLbBotsOwnSentence() {
		val sentence = "That source is no longer on record. Search again and pick it."
		val failure = lbFailureOf(409, """{"ok":false,"code":"force_stale","error":"$sentence"}""")
		assertEquals(LbBotManager.LbError.Rejected(409, sentence, FORCE_STALE), failure)
	}

	// --- C-7: the picker row and the one-tap --------------------------------------------------

	private fun row(extra: String = ""): LbGapSource = lbWireJson.decodeFromString(
		LbGapSource.serializer(),
		"""{"peer":"bob","folder":"x","format":"FLAC","coverageFull":true,"coverageDetail":{"haveTracks":5,"totalTracks":5},""" +
			""""albumMatchOk":true,"artistVerified":true,"recommended":true$extra}"""
	)

	@Test
	fun theRowIsKnownByItsFieldAndItsLabelRidesInFlags() {
		assertFalse(row().otherVersions)
		val flagged = row(""","otherVersions":true,"coverageFull":false,"recommended":false,"flags":["files named as other versions of the album's tracks"]""")
		assertEquals(true, flagged.otherVersions)
		assertEquals(listOf("files named as other versions of the album's tracks"), flagged.flags)
	}

	@Test
	fun theOneTapTakesACleanCompleteFirstRow() {
		assertNull(acquireRefusal(row(), "flac-any"))
	}

	@Test
	fun theOneTapNeverTakesAFlaggedFirstRow() {
		// Even if a flagged row ever arrived reading complete: it is known by the field, not by coverage.
		assertEquals(AcquireReason.OTHER_VERSIONS, acquireRefusal(row(""","otherVersions":true"""), ""))
		assertEquals(
			AcquireReason.OTHER_VERSIONS,
			acquireRefusal(row(""","otherVersions":true,"coverageFull":false,"recommended":false"""), "")
		)
	}

	@Test
	fun theOneTapNeverTakesAFirstRowThatIsNotComplete() {
		// The row lb-bot's budget did not reach also reads `coverageFull: false` (C-7, review F9).
		assertEquals(AcquireReason.INCOMPLETE, acquireRefusal(row(""","coverageFull":false,"recommended":false"""), ""))
	}

	// --- C-5 / C-9: the fill view's fields, absent and said ------------------------------------

	private fun frame(extra: String = ""): LbFillStatus = lbWireJson.decodeFromString(
		LbFillStatus.serializer(),
		"""{"state":"failed","failureKind":"no_source","source":"bob"$extra}"""
	)

	@Test
	fun theFieldsAreReadAsSentAndAbsentIsNotSaid() {
		val silent = frame()
		assertNull(silent.refusal)
		assertNull(silent.forceable)
		assertNull(silent.overruleNames)
		val said = frame(""","refusal":"other_versions","forceable":true,"overruleNames":true""")
		assertEquals("other_versions", said.refusal)
		assertEquals(true, said.forceable)
		assertEquals(true, said.overruleNames)
		val cleared = frame(""","refusal":"","forceable":false,"overruleNames":false""")
		assertEquals("", cleared.refusal)
		assertEquals(false, cleared.forceable)
		assertEquals(false, cleared.overruleNames)
	}

	private fun view(
		state: String = "failed",
		source: String = "bob",
		leftOut: Int? = null,
		refusal: String? = null,
		forceable: Boolean? = null,
		overruleNames: Boolean? = null
	) = LbFillStatus(
		state = state, source = source, leftOut = leftOut,
		refusal = refusal, forceable = forceable, overruleNames = overruleNames
	)

	private val refused = view(refusal = "other_versions", forceable = true, overruleNames = false, leftOut = 0)

	@Test
	fun aFrameThatDoesNotSayKeepsTheLastSaidValues() {
		val kept = fillKeepingLeftOut(view(), refused)
		assertEquals("other_versions", kept.refusal)
		assertEquals(true, kept.forceable)
		assertEquals(false, kept.overruleNames)
	}

	@Test
	fun aFrameThatCarriesLeftOutButNotTheNewFieldsStillKeepsThem() {
		// The keep was keyed on `leftOut`; the new fields are kept each on its own (review, Item 4).
		val kept = fillKeepingLeftOut(view(leftOut = 2), refused)
		assertEquals(2, kept.leftOut)
		assertEquals("other_versions", kept.refusal)
		assertEquals(true, kept.forceable)
	}

	@Test
	fun aValuePresentReplacesFalseAndEmptyIncluded() {
		val next = fillKeepingLeftOut(view(refusal = "", forceable = false, overruleNames = true), refused)
		assertEquals("", next.refusal)
		assertEquals(false, next.forceable)
		assertEquals(true, next.overruleNames)
	}

	@Test
	fun aNewSearchKeepsNothing() {
		val next = fillKeepingLeftOut(view(state = "searching", source = ""), refused)
		assertNull(next.refusal)
		assertNull(next.forceable)
		assertNull(next.overruleNames)
	}

	@Test
	fun anotherSourceKeepsNothing() {
		val forced = view(state = "downloading", refusal = "", forceable = false, overruleNames = true, leftOut = 0)
		val next = fillKeepingLeftOut(view(state = "downloading", source = "carol"), forced)
		assertNull(next.overruleNames, "a folder the fill moved on to is not forced (C-2)")
		assertNull(next.refusal)
	}

	@Test
	fun nothingIsMadeUpWhenNothingWasSaid() {
		val next = fillKeepingLeftOut(view(), previous = null)
		assertNull(next.refusal)
		assertNull(next.forceable)
	}

	// --- the persisted ledger --------------------------------------------------------------------

	@Test
	fun aRowStoredBeforeTheFieldsLoadsAndSaysNothingOfThem() {
		val settings = MemorySettings()
		val prefs = PreferenceManager(settings, testSecrets(settings))
		val store = FillLedgerStore(prefs, lbWireJson, { 1_800_000_000_000L }, log = { _, _, _ -> })
		prefs.lbBotWatches = """{"rg-1": {"kind": "album", "key": "rg-1", "releaseMbid": "rel-1", "startedAt": 1799999999000,""" +
			""" "settled": true, "finishedAt": 1799999999500, "outcome": "failed", "failureKind": "no_source", "leftOut": 0}}"""
		val entry = store.load().getValue("rg-1").toEntry()
		assertEquals("", entry.refusal)
		assertEquals(false, entry.forceable)
		assertEquals(false, entry.overruleNames)
		assertEquals("no_source", entry.failureKind)
	}

	@Test
	fun aStoredRowCarriesTheFieldsAndAReopenClearsThem() {
		val watch = lbWireJson.decodeFromString(
			LbWatch.serializer(),
			"""{"kind":"album","key":"rg-1","settled":true,"outcome":"failed","refusal":"other_versions","forceable":true,"overruleNames":false}"""
		)
		assertEquals("other_versions", watch.toEntry().refusal)
		assertEquals(true, watch.toEntry().forceable)
		val again = watch.reopened("rel-1", emptyList(), allowMp3 = false, now = 1L)
		assertEquals("", again.refusal)
		assertEquals(false, again.forceable)
		assertEquals(false, again.overruleNames)
	}

	// --- /lb/activity (review F12) --------------------------------------------------------------

	@Test
	fun anActivityRowCarriesTheRefusalToItsLedgerRow() {
		val activity = lbWireJson.decodeFromString(
			LbActivity.serializer(),
			"""{"version":1,"requests":[{"releaseMbid":"rel-1","rgid":"rg-1","state":"failed","failureKind":"no_source","refusal":"other_versions","reason":"r"}]}"""
		)
		val row = activity.requests.single()
		assertEquals("other_versions", row.refusal)
		assertEquals("other_versions", row.asLedgerRow().refusal)
		// A row only lb-bot knows carries no device button (no `forceable` on that route).
		assertEquals(false, row.asLedgerRow().forceable)
	}
}
