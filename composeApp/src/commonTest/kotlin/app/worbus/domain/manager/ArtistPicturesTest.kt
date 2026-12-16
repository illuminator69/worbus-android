package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** B-586: the three gaps desktop had, mirrored from its `artist-picture` and `picture-queue` harnesses. */
class ArtistPicturesTest {
	// --- gap 1: Navidrome's no-picture answer is "no picture" ---------------------------------

	@Test
	fun anEmptyImageUrlIsNoPictureAndAbsentIsUnknown() {
		assertEquals(PictureHint.None, pictureHintOf(""))
		assertEquals(PictureHint.None, pictureHintOf("   "))
		assertEquals(PictureHint.Real, pictureHintOf("https://nd/rest/getCoverArt?id=ar-1"))
		assertEquals(PictureHint.Unknown, pictureHintOf(null))
	}

	@Test
	fun anOwnedArtistWithNoNavidromePictureTakesAnOutsideOneElsePlaceholder() {
		assertEquals("lb.jpg", artistPictureFor(true, "ar-1", PictureHint.None, "lb.jpg", "dz.jpg"))
		assertEquals("dz.jpg", artistPictureFor(true, "ar-1", PictureHint.None, "", "dz.jpg"))
		assertEquals("ar-1", artistPictureFor(true, "ar-1", PictureHint.None, null, null))
		// Navidrome's own, whenever it holds one or says nothing: never replaced.
		assertEquals("ar-1", artistPictureFor(true, "ar-1", PictureHint.Real, "lb.jpg", "dz.jpg"))
		assertEquals("ar-1", artistPictureFor(true, "ar-1", PictureHint.Unknown, "lb.jpg", "dz.jpg"))
	}

	// --- gap 2: a similar artist keeps lb-bot's imageUrl --------------------------------------

	@Test
	fun anArtistTheLibraryDoesNotHoldKeepsLbBotsPictureThenDeezers() {
		assertEquals("lb.jpg", artistPictureFor(false, null, PictureHint.Unknown, "lb.jpg", "dz.jpg"))
		assertEquals("dz.jpg", artistPictureFor(false, null, PictureHint.Unknown, "", "dz.jpg"))
		assertNull(artistPictureFor(false, null, PictureHint.Unknown, null, ""))
	}

	// --- gap 3: /lb/artist/pictures ------------------------------------------------------------

	@Test
	fun onlyArtistsThatCouldGetAnOutsidePictureAreAsked() {
		assertTrue(artistNeedsDeezer(true, PictureHint.None, null))
		assertFalse(artistNeedsDeezer(true, PictureHint.Real, null))
		assertFalse(artistNeedsDeezer(true, PictureHint.Unknown, null))
		assertTrue(artistNeedsDeezer(false, PictureHint.Unknown, ""))
		assertFalse(artistNeedsDeezer(false, PictureHint.Unknown, "lb.jpg"))
	}

	@Test
	fun theRouteAnswerDecodes() {
		val answer = app.worbus.domain.manager.lbWireJson.decodeFromString(
			LbArtistPictures.serializer(),
			"""{"pictures": {"Björk": "https://img/b.jpg", "Bad": ""}, "partial": true}"""
		)
		assertEquals(mapOf("Björk" to "https://img/b.jpg", "Bad" to ""), answer.pictures)
		assertTrue(answer.partial)
	}

	@Test
	fun anArtistWithNoPictureAnywhereIsAskedOnceThenNeverAgain() {
		val q = PictureQueue()
		q.want("Nobody", 0L)
		assertEquals(listOf("Nobody"), q.takeBatch(0L))
		q.answered(listOf("Nobody"), PictureAnswer.Got(mapOf("Nobody" to ""), partial = false), 1L)
		assertEquals("", q.cached("Nobody", 2L))
		q.want("Nobody", 3L) // the same row composes again
		assertNull(q.takeBatch(3L))
	}

	@Test
	fun aCompleteAnswerThatOmitsANameRecordsLookedNone_aPartialOneKeepsItWanted() {
		val q = PictureQueue()
		q.want("A", 0L); q.want("B", 0L)
		val batch = q.takeBatch(0L)!!
		q.answered(batch, PictureAnswer.Got(mapOf("A" to "a.jpg"), partial = true), 1L)
		assertEquals("a.jpg", q.cached("A", 1L))
		assertNull(q.cached("B", 1L))
		assertEquals(listOf("B"), q.takeBatch(1L))
		q.answered(listOf("B"), PictureAnswer.Got(emptyMap(), partial = false), 2L)
		assertEquals("", q.cached("B", 2L))
	}

	@Test
	fun batchesAreTwentyNamesAndTwoAtATime() {
		val q = PictureQueue()
		for (i in 0 until 50) q.want("N$i", 0L)
		assertEquals(20, q.takeBatch(0L)!!.size)
		assertEquals(20, q.takeBatch(0L)!!.size)
		assertNull(q.takeBatch(0L)) // two already running
	}

	@Test
	fun a404StopsTheAskingForTheSession_otherFailuresBackOffAndKeepTheNames() {
		val q = PictureQueue()
		q.want("A", 0L)
		val b = q.takeBatch(0L)!!
		q.answered(b, PictureAnswer.Failed(503), 10L)
		assertEquals(PictureQueue.BACKOFF_FIRST_MS, q.waitMs(10L))
		assertNull(q.takeBatch(20L))
		assertEquals(listOf("A"), q.takeBatch(10L + PictureQueue.BACKOFF_FIRST_MS))
		q.answered(listOf("A"), PictureAnswer.Failed(404), 50_000L)
		assertTrue(q.unsupported)
		q.want("B", 50_001L)
		assertNull(q.takeBatch(50_001L))
	}

	@Test
	fun aNameNobodyWantsAnyMoreIsNotAsked() {
		val q = PictureQueue()
		q.want("A", 0L)
		q.unwant("A")
		assertNull(q.takeBatch(0L))
	}
}

class PictureFailureStatusTest {
	@Test
	fun onlyAnUnknownRouteStopsTheAsking() {
		assertEquals(404, pictureFailureStatus(LbBotManager.LbError.RouteUnknown))
		assertEquals(502, pictureFailureStatus(LbBotManager.LbError.Busy))
		assertEquals(500, pictureFailureStatus(LbBotManager.LbError.Rejected(500, "x")))
		assertEquals(0, pictureFailureStatus(LbBotManager.LbError.Unreachable("x")))
	}
}
