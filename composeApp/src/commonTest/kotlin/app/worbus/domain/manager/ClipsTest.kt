package app.worbus.domain.manager

import app.worbus.domain.manager.LbBotManager.LbError
import app.worbus.domain.manager.LbBotManager.LbResult
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Clips, stage B, Task A1: what one tap's two answers mean (the desktop's `clip-logic.harness.ts` cases). */
class ClipsTest {
	private val found: LbResult<LbClip> = LbResult.Ok(
		LbClip(found = true, id = "dz:1", title = "T", artist = "A", album = "Al", seconds = 30.0, mime = "audio/mpeg", source = "Deezer")
	)
	private val bytes: LbResult<ClipAudio> = LbResult.Ok(ClipAudio(ByteArray(480_000) { 1 }, "audio/mpeg"))

	@Test
	fun aFindThatFoundAClipAsksForItsAudioAndTheAudioDecides() {
		assertNull(clipFindOutcome(found))
		assertEquals(ClipOutcome.PLAY, clipOutcome(found, bytes))
	}

	@Test
	fun foundFalseIsNoClipOfThisTrack() {
		assertEquals(ClipOutcome.NONE, clipFindOutcome(LbResult.Ok(LbClip(found = false))))
		// A find that says found but carries no id is no clip either.
		assertEquals(ClipOutcome.NONE, clipFindOutcome(LbResult.Ok(LbClip(found = true, id = ""))))
	}

	@Test
	fun a404FindIsAnLbBotWithoutTheRoute() {
		assertEquals(ClipOutcome.NO_CLIPS_HERE, clipFindOutcome(LbResult.Failed(LbError.RouteUnknown)))
	}

	@Test
	fun a502OrNoAnswerOnTheFindIsCouldNotCheck() {
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipFindOutcome(LbResult.Failed(LbError.Busy)))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipFindOutcome(LbResult.Failed(LbError.Unreachable("timeout"))))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipFindOutcome(LbResult.Failed(LbError.Rejected(500, ""))))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipFindOutcome(LbResult.Failed(LbError.NotConfigured)))
	}

	@Test
	fun a400FindIsNoClip() {
		assertEquals(ClipOutcome.NONE, clipFindOutcome(LbResult.Failed(LbError.Rejected(400, "artist and title are required"))))
	}

	@Test
	fun a400Or404OnTheAudioIsNoClipAndA502OrNoAnswerIsCouldNotCheck() {
		assertEquals(ClipOutcome.NONE, clipOutcome(found, LbResult.Failed(LbError.RouteUnknown)))
		assertEquals(ClipOutcome.NONE, clipOutcome(found, LbResult.Failed(LbError.Rejected(400, ""))))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, LbResult.Failed(LbError.Busy)))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, LbResult.Failed(LbError.Unreachable(""))))
	}

	@Test
	fun anAudioBodyCutShortOrTooLargeCannotBePlayed() {
		assertEquals(ClipOutcome.FAILED, clipOutcome(found, LbResult.Failed(clipUnplayable("truncated"))))
		assertEquals(ClipOutcome.FAILED, clipOutcome(found, LbResult.Failed(clipUnplayable("too large"))))
	}

	@Test
	fun aFindThatFoundNothingIgnoresWhateverAudioAnswerIsPassed() {
		assertEquals(ClipOutcome.NONE, clipOutcome(LbResult.Ok(LbClip(found = false)), bytes))
		assertEquals(ClipOutcome.NO_CLIPS_HERE, clipOutcome(LbResult.Failed(LbError.RouteUnknown), bytes))
	}

	@Test
	fun foundWithNoAudioAnswerYetIsNotAPlay() {
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, null))
	}

	@Test
	fun aWholeButEmptyBodyIsCouldNotCheck() {
		// The desktop's R3: a 200 with no body is the server not delivering, and the tap is the retry.
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, LbResult.Ok(ClipAudio(ByteArray(0), "audio/mpeg"))))
	}

	@Test
	fun theClipIsOfferedWhenBothRoutesAreAnnouncedAndNoFindSaid404() {
		assertTrue(clipOffered(fullPreview = false, findRoute = true, audioRoute = true, noClipsHere = false))
	}

	@Test
	fun theFullLengthPreviewWinsOverAClip() {
		assertFalse(clipOffered(fullPreview = true, findRoute = true, audioRoute = true, noClipsHere = false))
	}

	@Test
	fun eitherRouteMissingMeansNoClip() {
		assertFalse(clipOffered(fullPreview = false, findRoute = false, audioRoute = true, noClipsHere = false))
		assertFalse(clipOffered(fullPreview = false, findRoute = true, audioRoute = false, noClipsHere = false))
	}

	@Test
	fun afterA404FindTheClipIsNotOfferedForTheRestOfTheSession() {
		assertFalse(clipOffered(fullPreview = false, findRoute = true, audioRoute = true, noClipsHere = true))
	}

	@Test
	fun theRoutesMustBeNamedAnEmptyAdvertIsNotAnAnnouncement() {
		assertTrue(clipRoutesAnnounced(listOf("GET /lb/status", CLIP_FIND_ROUTE, CLIP_AUDIO_ROUTE), proxyOff = false))
		assertFalse(clipRoutesAnnounced(emptyList(), proxyOff = false))
		assertFalse(clipRoutesAnnounced(listOf(CLIP_FIND_ROUTE), proxyOff = false))
		assertFalse(clipRoutesAnnounced(listOf(CLIP_FIND_ROUTE, CLIP_AUDIO_ROUTE), proxyOff = true))
	}

	@Test
	fun durationMsOfIsWholeMillisecondsFromMusicBrainzSeconds() {
		assertEquals(215_334L, durationMsOf(215.334))
		assertEquals(215_335L, durationMsOf(215.3346))
		assertEquals(180_000L, durationMsOf(180.0))
		assertNull(durationMsOf(0.0))
		assertNull(durationMsOf(-3.0))
		assertNull(durationMsOf(null))
		assertNull(durationMsOf(Double.NaN))
		assertNull(durationMsOf(Double.POSITIVE_INFINITY))
	}

	@Test
	fun theTracklistKeepsItsDuration() {
		val list = lbWireJson.decodeFromString(
			LbTracklist.serializer(),
			"""{"presenceKnown": false, "tracks": [{"position": 1, "title": "A", "duration": 215.334}, {"position": 2, "title": "B"}, {"position": 3, "title": "C", "duration": null}]}"""
		)
		assertEquals(listOf(215.334, null, null), list.tracks.map { it.duration })
	}

	@Test
	fun theBodyRead() {
		// Whole: what arrived is what was declared, or no length was declared.
		assertEquals(ClipBody.WHOLE, clipBodyRead(declaredLength = 480_000, received = 480_000, end = ClipBodyEnd.COMPLETE))
		assertEquals(ClipBody.WHOLE, clipBodyRead(declaredLength = null, received = 480_000, end = ClipBodyEnd.COMPLETE))
		// Over the cap, declared or read.
		assertEquals(ClipBody.TOO_LARGE, clipBodyRead(declaredLength = CLIP_MAX_BYTES + 1L, received = 0, end = ClipBodyEnd.COMPLETE))
		assertEquals(ClipBody.TOO_LARGE, clipBodyRead(declaredLength = null, received = CLIP_MAX_BYTES + 1L, end = ClipBodyEnd.COMPLETE))
		assertEquals(ClipBody.WHOLE, clipBodyRead(declaredLength = null, received = CLIP_MAX_BYTES.toLong(), end = ClipBodyEnd.COMPLETE))
		// Short of its Content-Length, or broken off while it was read: arrived in part.
		assertEquals(ClipBody.TRUNCATED, clipBodyRead(declaredLength = 480_000, received = 12_000, end = ClipBodyEnd.COMPLETE))
		assertEquals(ClipBody.TRUNCATED, clipBodyRead(declaredLength = null, received = 12_000, end = ClipBodyEnd.BROKE_OFF))
		// A stall past the timeout is the server not answering (the desktop's Q3), not a broken clip.
		assertEquals(ClipBody.STALLED, clipBodyRead(declaredLength = 480_000, received = 12_000, end = ClipBodyEnd.STALLED))
		// Nothing at all.
		assertEquals(ClipBody.EMPTY, clipBodyRead(declaredLength = null, received = 0, end = ClipBodyEnd.COMPLETE))
	}

	@Test
	fun theBodyReadAsAnAnswer() {
		val ok = clipAudioOf(ClipBody.WHOLE, ByteArray(3) { 1 }, "audio/mpeg; charset=x")
		assertTrue(ok is LbResult.Ok && ok.value.mime == "audio/mpeg" && ok.value.bytes.size == 3)
		val noType = clipAudioOf(ClipBody.WHOLE, ByteArray(3) { 1 }, "")
		assertEquals("audio/mpeg", (noType as LbResult.Ok).value.mime)
		assertEquals(ClipOutcome.FAILED, clipOutcome(found, clipAudioOf(ClipBody.TRUNCATED, ByteArray(0), "")))
		assertEquals(ClipOutcome.FAILED, clipOutcome(found, clipAudioOf(ClipBody.TOO_LARGE, ByteArray(0), "")))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, clipAudioOf(ClipBody.STALLED, ByteArray(0), "")))
		assertEquals(ClipOutcome.COULD_NOT_CHECK, clipOutcome(found, clipAudioOf(ClipBody.EMPTY, ByteArray(0), "")))
	}

	@Test
	fun clipTooShortIsUnder80PercentOfTheFindsSeconds() {
		assertTrue(clipTooShort(loadedMs = 1_000, findSeconds = 30.0))
		assertTrue(clipTooShort(loadedMs = 23_999, findSeconds = 30.0))
		assertFalse(clipTooShort(loadedMs = 24_000, findSeconds = 30.0))
		assertFalse(clipTooShort(loadedMs = 29_990, findSeconds = 30.0))
		// An unknown length, or a find without seconds, is not judged.
		assertFalse(clipTooShort(loadedMs = null, findSeconds = 30.0))
		assertFalse(clipTooShort(loadedMs = 1_000, findSeconds = 0.0))
	}

	@Test
	fun a2xxThatIsNotAudioCannotBePlayed() {
		// Ruling 20 R3: the hub's JSON (or an HTML error page) served with a 200 is not a clip: it fails at the
		// fetch, so the main player is never paused for it and the row does not wait for the start deadline.
		for (type in listOf("application/json", "text/html; charset=utf-8", "application/octet-stream")) {
			assertEquals(ClipOutcome.FAILED, clipOutcome(found, clipAudioOf(ClipBody.WHOLE, ByteArray(3) { 1 }, type)), type)
		}
		for (type in listOf("audio/mpeg", "audio/mpeg; charset=binary", "AUDIO/MPEG", "")) {
			assertEquals(ClipOutcome.PLAY, clipOutcome(found, clipAudioOf(ClipBody.WHOLE, ByteArray(3) { 1 }, type)), "'$type'")
		}
	}

	// ---- Clips by identity: what the find sends ------------------------------------------------ //

	@Test
	fun aFindWithNoIdentityIsExactlyTodaysRequest() {
		assertEquals(
			listOf("artist" to "AFX", "title" to "T", "album" to "Al", "durationMs" to "281400"),
			clipFindParams("AFX", "T", "Al", 281_400L)
		)
		assertEquals(
			listOf("artist" to "AFX", "title" to "T", "album" to "Al", "durationMs" to ""),
			clipFindParams("AFX", "T", "Al", null)
		)
		// Blank and zero are "no value": nothing is added.
		assertEquals(clipFindParams("AFX", "T", "Al", null), clipFindParams("AFX", "T", "Al", null, rgid = "", release = "", recording = "", disc = 0, position = 0))
		assertEquals(clipFindParams("AFX", "T", "Al", null), clipFindParams("AFX", "T", "Al", null, disc = -1, position = -3))
	}

	@Test
	fun discAndPositionGoOnlyBesideAnMbid() {
		// Ruling D-1 (the desktop's): a place is a tiebreak inside an identity, so alone it is not sent.
		assertEquals(clipFindParams("AFX", "T", "Al", null), clipFindParams("AFX", "T", "Al", null, disc = 2, position = 5))
		for (mbid in listOf(Triple("rg", "", ""), Triple("", "rel", ""), Triple("", "", "rec"))) {
			val q = clipFindParams("AFX", "T", "Al", null, mbid.first, mbid.second, mbid.third, disc = 2, position = 5)
			assertEquals(listOf("disc" to "2", "position" to "5"), q.takeLast(2), "$mbid")
		}
	}

	@Test
	fun aFindSendsEachIdentityFieldOnlyWhenItHasAValue() {
		val all = clipFindParams("AFX", "T", "Al", 1000L, rgid = "rg", release = "rel", recording = "rec", disc = 2, position = 5)
		assertEquals(
			listOf(
				"artist" to "AFX", "title" to "T", "album" to "Al", "durationMs" to "1000",
				"rgid" to "rg", "release" to "rel", "recording" to "rec", "disc" to "2", "position" to "5"
			),
			all
		)
		val some = clipFindParams("AFX", "T", "Al", null, rgid = "rg", recording = "rec", position = 5)
		assertEquals(listOf("rgid" to "rg", "recording" to "rec", "position" to "5"), some.drop(4))
	}
}
