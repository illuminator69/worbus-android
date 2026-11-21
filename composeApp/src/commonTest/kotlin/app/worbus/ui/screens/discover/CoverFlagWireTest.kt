package app.worbus.ui.screens.discover

import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbFreshFeed
import app.worbus.domain.manager.LbListenBrainzChart
import app.worbus.domain.manager.lbChartAlbums
import app.worbus.domain.manager.lbWireJson
import app.worbus.ui.screens.discover.viewmodels.DiscoverUi
import app.worbus.ui.screens.home.freshShelf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/*
 * `hasCover` end to end: from lb-bot-shaped JSON, through every mapping a Fresh or chart row passes
 * (decoding, `lbChartAlbums`, the shelf, the Discover stack), to the URL a tile is given. The desktop
 * review found the flag dropped by a mapping layer that unit tests, feeding the UI directly, never
 * crossed. Absent stays absent (null), never false.
 */
class CoverFlagWireTest {

	private val freshBody = """{"releases":[
		{"releaseName":"Art","artist":"A","artistMbids":["ar1"],"releaseGroupMbid":"rg-art","releaseMbid":"rel-art",
		 "coverUrl":"https://coverartarchive.org/release/rel-art/front-250","artistOwned":true,"artistId":"nd1","hasCover":true},
		{"releaseName":"None","artist":"B","artistMbids":["ar2"],"releaseGroupMbid":"rg-none",
		 "coverUrl":"","artistOwned":true,"artistId":"nd2","hasCover":false},
		{"releaseName":"Old","artist":"C","artistMbids":["ar3"],"releaseGroupMbid":"rg-old",
		 "coverUrl":"https://coverartarchive.org/release-group/rg-old/front-250","artistOwned":true,"artistId":"nd3"}
	],"total":3}"""

	private val chartBody = """{"range":"week","source":"lb","ready":true,"albums":[
		{"rgid":"rg-art","title":"Art","artist":"A","coverUrl":"https://coverartarchive.org/release/rel-art/front-250","hasCover":true},
		{"rgid":"rg-none","title":"None","artist":"B","coverUrl":"","hasCover":false},
		{"rgid":"rg-old","title":"Old","artist":"C","coverUrl":""}
	]}"""

	private val feed = lbWireJson.decodeFromString(LbFreshFeed.serializer(), freshBody)

	@Test
	fun freshRowsKeepTheFlagAndAbsentStaysAbsent() {
		assertEquals(listOf<Boolean?>(true, false, null), feed.releases.map { it.hasCover })
	}

	@Test
	fun theShelfSkipsTheReleaseWithoutArtAndGivesTheOthersTheirUrls() {
		val shelf = freshShelf(feed)
		assertEquals(listOf("rg-art", "rg-old"), shelf.map { it.rgid })
		assertEquals(
			listOf<String?>(
				"https://coverartarchive.org/release/rel-art/front-250",
				"https://coverartarchive.org/release-group/rg-old/front-250"
			),
			shelf.map { it.coverUrl }
		)
	}

	@Test
	fun aShelfOfOnlyArtlessReleasesDrawsPlaceholdersAndNoRequest() {
		val only = feed.copy(releases = feed.releases.filter { it.releaseGroupMbid == "rg-none" })
		val shelf = freshShelf(only)
		assertEquals(listOf("rg-none"), shelf.map { it.rgid })
		assertNull(shelf.single().coverUrl)
	}

	@Test
	fun theDiscoverStackAsksForNoCoverForAFreshReleaseWithoutArt() {
		val stack = discoverStack(DiscoverUi(fresh = feed.releases))
		assertEquals(
			mapOf(
				"fresh:rg-art" to "https://coverartarchive.org/release/rel-art/front-250",
				"fresh:rg-none" to null,
				"fresh:rg-old" to "https://coverartarchive.org/release-group/rg-old/front-250"
			),
			stack.associate { it.key to it.art }
		)
	}

	@Test
	fun chartRowsKeepTheFlagThroughTheBrowseMappingAndAbsentStaysAbsent() {
		val chart = lbWireJson.decodeFromString(LbListenBrainzChart.serializer(), chartBody)
		val albums = lbChartAlbums(chart)
		assertEquals(listOf<Boolean?>(true, false, null), albums.map { it.hasCover })
		// the row with no art keeps no URL; the old row (no flag, blank URL) keeps the group front it always drew
		assertEquals(
			listOf("https://coverartarchive.org/release/rel-art/front-250", "", LbBotManager.caaCoverUrl("rg-old")),
			albums.map { it.coverUrl }
		)
	}

	@Test
	fun theStackAsksForNoCoverForAChartReleaseWithoutArt() {
		val chart = lbWireJson.decodeFromString(LbListenBrainzChart.serializer(), chartBody)
		val albums = lbChartAlbums(chart)
		// the stack takes two chart albums: one with art and the one without, then the one with no flag and the one without
		fun art(vararg ids: String) = discoverStack(DiscoverUi(lbCharts = albums.filter { it.rgid in ids })).associate { it.key to it.art }
		assertEquals(
			mapOf("lbchart:rg-art" to "https://coverartarchive.org/release/rel-art/front-250", "lbchart:rg-none" to null),
			art("rg-art", "rg-none")
		)
		assertEquals(
			mapOf("lbchart:rg-none" to null, "lbchart:rg-old" to LbBotManager.caaCoverUrl("rg-old")),
			art("rg-none", "rg-old")
		)
	}
}
