package app.worbus.ui.screens.discover

import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbBrowseAlbum
import app.worbus.domain.manager.LbFreshRelease
import app.worbus.ui.screens.discover.viewmodels.DiscoverArtist
import app.worbus.ui.screens.discover.viewmodels.DiscoverUi
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * P3: Discover's stack is music the library does not hold, dealt round-robin from the sources that
 * can say why: new from an artist you have, similar to one artist, Deezer's chart, Deezer's editors.
 * Owned items never appear, an empty source leaves no hole, and no row is without its reason.
 */
class DiscoverStackTest {

	private fun fresh(id: String, artistOwned: Boolean = true, releaseOwned: Boolean = false) = LbFreshRelease(
		releaseName = "Release $id", artist = "Artist $id", releaseGroupMbid = "rg-$id",
		artistOwned = artistOwned, releaseOwned = releaseOwned, coverUrl = "https://caa/$id"
	)

	private fun similar(id: String, owned: Boolean = false) = DiscoverArtist(
		mbid = "mb-$id", name = "Similar $id", owned = owned, indexed = false,
		artistId = if (owned) "nd-$id" else "", coverArtId = null
	)

	private fun deezer(id: String, owned: Boolean = false) = LbBrowseAlbum(
		title = "Album $id", artist = "Artist $id", deezerId = id, releaseOwned = owned
	)

	/** A ListenBrainz chart album: always a release group, owned by id. */
	private fun lbChart(id: String, owned: Boolean = false) = LbBrowseAlbum(
		rgid = "rg-$id", title = "Album $id", artist = "Artist $id", releaseOwned = owned,
		releaseAlbumId = if (owned) "nd-$id" else ""
	)

	private val full = DiscoverUi(
		fresh = (1..5).map { fresh("f$it") },
		similarArtists = (1..5).map { similar("s$it") },
		similarSeed = "Wolf Alice",
		charts = (1..5).map { deezer("c$it") },
		lbCharts = (1..5).map { lbChart("l$it") },
		editorial = (1..5).map { deezer("e$it") }
	)

	@Test
	fun dealtRoundRobinWithEachSourcesCap() {
		assertEquals(
			listOf(
				"fresh:rg-f1", "similar:mb-s1", "chart:c1", "lbchart:rg-l1", "picked:e1",
				"fresh:rg-f2", "similar:mb-s2", "chart:c2", "lbchart:rg-l2", "picked:e2"
			),
			discoverStack(full).map { it.key }
		)
		// Without the ListenBrainz chart the deal is today's.
		assertEquals(
			listOf(
				"fresh:rg-f1", "similar:mb-s1", "chart:c1", "picked:e1",
				"fresh:rg-f2", "similar:mb-s2", "chart:c2", "picked:e2",
				"fresh:rg-f3", "similar:mb-s3"
			),
			discoverStack(full.copy(lbCharts = emptyList())).map { it.key }
		)
	}

	@Test
	fun theListenBrainzChartGivesTwoUnownedAlbumsWithItsOwnReason() {
		val ui = DiscoverUi(lbCharts = listOf(lbChart("have", owned = true), lbChart("a"), lbChart("b"), lbChart("c")))
		val stack = discoverStack(ui)
		assertEquals(listOf("lbchart:rg-a", "lbchart:rg-b"), stack.map { it.key })
		assertTrue(stack.all { it.reason == DiscoverReason.ListenBrainzChart })
		// It opens as a browse album, through the resolver the Charts page shares.
		assertEquals(DiscoverTarget.Browse(lbChart("a")), stack[0].target)
		assertEquals(LbBotManager.caaCoverUrl("rg-a"), stack[0].art)
	}

	@Test
	fun everyRowSaysWhy() {
		val stack = discoverStack(full)
		assertEquals(DiscoverReason.Fresh, stack[0].reason)
		assertEquals(DiscoverReason.Similar("Wolf Alice"), stack[1].reason)
		assertEquals(DiscoverReason.Chart, stack[2].reason)
		assertEquals(DiscoverReason.ListenBrainzChart, stack[3].reason)
		assertEquals(DiscoverReason.Picked, stack[4].reason)
		assertTrue(stack.all { (it.reason as? DiscoverReason.Similar)?.seed?.isNotBlank() ?: true })
	}

	@Test
	fun ownedItemsNeverAppear() {
		val ui = DiscoverUi(
			fresh = listOf(fresh("owned", releaseOwned = true), fresh("stranger", artistOwned = false), fresh("ok")),
			similarArtists = listOf(similar("have", owned = true), similar("new")),
			similarSeed = "Seed",
			charts = listOf(deezer("c-owned", owned = true), deezer("c-new")),
			editorial = listOf(deezer("e-owned", owned = true))
		)
		assertEquals(listOf("fresh:rg-ok", "similar:mb-new", "chart:c-new"), discoverStack(ui).map { it.key })
	}

	/*
	 * Follow an artist (I-007): a fresh release by a followed artist is in the stack whether or not the library has
	 * the artist (the Following scope's rows reach it through the Fresh filters), and it says why in its own words.
	 */
	@Test
	fun aFollowedArtistsReleaseSaysSoAndNeedNotBeOwned() {
		val followedRow = fresh("followed", artistOwned = false).copy(artistMbids = listOf("other", "m-f"))
		val ui = DiscoverUi(
			fresh = listOf(followedRow, fresh("mine"), fresh("stranger", artistOwned = false)),
			followed = setOf("m-f")
		)
		val stack = discoverStack(ui)
		assertEquals(listOf("fresh:rg-followed", "fresh:rg-mine"), stack.map { it.key })
		assertEquals(listOf(DiscoverReason.FreshFollowed, DiscoverReason.Fresh), stack.map { it.reason })
	}

	@Test
	fun anEmptySourceLeavesNoHole() {
		val ui = full.copy(fresh = emptyList(), charts = emptyList(), lbCharts = emptyList())
		assertEquals(
			listOf("similar:mb-s1", "picked:e1", "similar:mb-s2", "picked:e2", "similar:mb-s3"),
			discoverStack(ui).map { it.key }
		)
		assertEquals(emptyList(), discoverStack(DiscoverUi()))
	}

	@Test
	fun noSeedNoSimilarRows() {
		val stack = discoverStack(full.copy(similarSeed = ""))
		assertTrue(stack.none { it.reason is DiscoverReason.Similar })
		assertEquals(3 + 2 + 2 + 2, stack.size)
	}

	@Test
	fun theLimitHolds() {
		assertEquals(4, discoverStack(full, limit = 4).size)
	}

	/*
	 * Discovery stage 2: the two new rows' ids are the desktop's (`discover-rows.ts`), and the catalogue is in
	 * the render order `navi-connect/CLAUDE.md` §6 writes down.
	 */
	@Test
	fun theCatalogueIsTheSharedRenderOrder() {
		assertEquals(
			listOf(
				"mixes", "fresh", "similar-artists", "charts", "lb-charts", "editorial",
				"listenbrainz", "weekly-missing", "rediscovery", "mood"
			),
			DISCOVER_ROWS.map { it.id.wireId }
		)
		assertEquals(
			DiscoverCapability.LbBot("GET /lb/charts/listenbrainz"),
			DISCOVER_ROWS.single { it.id == DiscoverRowId.LB_CHARTS }.capability
		)
		assertEquals(
			DiscoverCapability.LbBot("GET /lb/playlists/missing"),
			DISCOVER_ROWS.single { it.id == DiscoverRowId.WEEKLY_MISSING }.capability
		)
	}
}
