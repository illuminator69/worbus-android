package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * Cover design 2026-11-17: a Fresh row says whether ListenBrainz knows art for it (`hasCover`). False
 * means no request and the placeholder; absent means "not known" and the cover is asked for as before,
 * so an older lb-bot, or a body cached before the field, shows no fewer covers than it did.
 */
class FreshCoverTest {

	private fun row(coverUrl: String = "", rgid: String = "rg-a", hasCover: Boolean? = null) =
		LbFreshRelease(releaseGroupMbid = rgid, coverUrl = coverUrl, hasCover = hasCover)

	@Test
	fun noArtIsNoUrl() {
		assertNull(LbBotManager.freshCoverUrl(row(coverUrl = "https://caa/x", hasCover = false)))
		// even with no URL at all: the group front must not be rebuilt for a release that has none
		assertNull(LbBotManager.freshCoverUrl(row(coverUrl = "", hasCover = false)))
	}

	@Test
	fun unknownKeepsTheUrl() {
		assertEquals("https://caa/x", LbBotManager.freshCoverUrl(row(coverUrl = "https://caa/x")))
		assertEquals("https://caa/x", LbBotManager.freshCoverUrl(row(coverUrl = "https://caa/x", hasCover = true)))
	}

	@Test
	fun unknownWithoutUrlFallsBackToTheGroup() {
		assertEquals(LbBotManager.caaCoverUrl("rg-a"), LbBotManager.freshCoverUrl(row()))
		// a row with art but a blank URL (a release front that lb-bot could not name) takes the group front too
		assertEquals(LbBotManager.caaCoverUrl("rg-a"), LbBotManager.freshCoverUrl(row(hasCover = true)))
		// nothing to build from: no URL
		assertNull(LbBotManager.freshCoverUrl(row(rgid = "")))
	}

	@Test
	fun decodesHasCover() {
		val body = """{"releases":[{"releaseGroupMbid":"rg","hasCover":false},{"releaseGroupMbid":"rg2","hasCover":true},{"releaseGroupMbid":"rg3"}]}"""
		val feed = lbWireJson.decodeFromString(LbFreshFeed.serializer(), body)
		assertEquals(false, feed.releases[0].hasCover)
		assertEquals(true, feed.releases[1].hasCover)
		assertNull(feed.releases[2].hasCover)
	}
}
