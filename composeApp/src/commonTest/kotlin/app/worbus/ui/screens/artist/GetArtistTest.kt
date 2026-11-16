package app.worbus.ui.screens.artist

import app.worbus.domain.manager.LbRelease
import app.worbus.domain.manager.LbWishlist
import app.worbus.domain.manager.lbWireJson
import app.worbus.ui.screens.artist.viewmodels.DiscographyEntry
import app.worbus.ui.screens.artist.viewmodels.DiscographySection
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Discovery stage 2, Task A4: "Get this artist" (review focus 5). With 35 missing albums at most twenty
 * are checked and checkable, Albums first; the adds run one at a time, and a failure is counted, once,
 * at the end, never thrown and never a stop.
 */
class GetArtistTest {
	private fun missing(key: String, year: String) =
		DiscographyEntry(key, "T $key", year, release = LbRelease(rgid = key, title = "T $key", status = "missing"))

	private fun owned(key: String) =
		DiscographyEntry(key, key, "2000", release = LbRelease(rgid = key, title = key, status = "present"))

	private fun partly(key: String) = DiscographyEntry(
		key, key, "2001",
		release = LbRelease(rgid = key, title = key, status = "incomplete", groupId = "g-$key", present = 3, total = 9)
	)

	private val sections = listOf(
		DiscographySection("album", listOf(missing("a1", "2001"), missing("a2", "2015"), owned("o"), partly("p"), missing("a3", ""))),
		DiscographySection("single", listOf(missing("s1", "2022"))),
		DiscographySection("ep", listOf(missing("e1", "2019"), missing("a1", "2001")))
	)

	@Test
	fun onlyWhatTheLibraryLacksEntirelyIsOfferedOnce() {
		assertEquals(listOf("a1", "a2", "a3", "s1", "e1"), getArtistItems(sections).map { it.rgid })
		assertEquals("album", getArtistItems(sections).first().type)
	}

	@Test
	fun albumsFirstThenTheRestNewestFirstWithoutAnAnswer() {
		val selection = getArtistSelection(getArtistItems(sections))
		assertEquals(listOf("a2", "a1", "a3", "s1", "e1"), selection.items.map { it.rgid })
		assertEquals(selection.items.map { it.rgid }.toSet(), selection.checked)
	}

	@Test
	fun byListenBrainzPlaysWhenKnownTheUncountedAfterThem() {
		val selection = getArtistSelection(getArtistItems(sections), lbPlays = mapOf("a3" to 50L, "a1" to 90L, "e1" to 5L))
		assertEquals(listOf("a1", "a3", "a2", "e1", "s1"), selection.items.map { it.rgid })
	}

	@Test
	fun thirtyFiveMissingAlbumsOfferTwentyChecked() {
		val many = listOf(DiscographySection("album", (1..35).map { missing("rg$it", (1980 + it).toString()) }))
		val selection = getArtistSelection(getArtistItems(many))
		assertEquals(35, selection.items.size)
		assertEquals(GET_ARTIST_MAX, selection.checked.size)
		// The twenty newest.
		assertEquals((35 downTo 16).map { "rg$it" }.toSet(), selection.checked)
		// A twenty-first cannot be checked; one unchecked makes room.
		assertEquals(selection.checked, toggleGetArtist(selection.checked, "rg1"))
		val fewer = toggleGetArtist(selection.checked, "rg35")
		assertEquals(19, fewer.size)
		assertEquals(20, toggleGetArtist(fewer, "rg1").size)
		assertTrue("rg1" in toggleGetArtist(fewer, "rg1"))
	}

	@Test
	fun theAddsRunOneAtATimeAndEachOutcomeIsCountedOnce() = runBlocking {
		val items = getArtistSelection(getArtistItems(sections)).items
		var inFlight = 0
		var most = 0
		val order = mutableListOf<String>()
		val progress = mutableListOf<Pair<Int, Int>>()
		val result = addOneByOne(
			items,
			add = { item ->
				inFlight++
				most = maxOf(most, inFlight)
				kotlinx.coroutines.yield()
				order += item.rgid
				inFlight--
				when (item.rgid) {
					"a3" -> AddOutcome.FAILED
					"e1" -> AddOutcome.ALREADY
					"s1" -> throw IllegalStateException("hub answered 503")
					else -> AddOutcome.ADDED
				}
			},
			onProgress = { done, total -> progress += done to total }
		)
		assertEquals(1, most)
		assertEquals(items.map { it.rgid }, order)
		assertEquals(GetArtistResult(added = 2, failed = 2, already = 1), result)
		assertEquals((1..5).map { it to 5 }, progress)
	}

	// --- Fix round (review findings 3 and 4) -------------------------------------------------------

	@Test
	fun albumsAlreadyOnTheWishlistAreNotOffered() {
		val selection = getArtistSelection(getArtistItems(sections), listed = setOf("A2", "s1"))
		assertEquals(listOf("a1", "a3", "e1"), selection.items.map { it.rgid })
		assertEquals(setOf("a1", "a3", "e1"), selection.checked)
	}

	@Test
	fun lbBotsAddedFalseIsAlreadyOnTheWishlistNotAdded() {
		fun answer(body: String) = lbWireJson.decodeFromString(LbWishlist.serializer(), body)
		assertEquals(AddOutcome.ALREADY, wishlistAddOutcome(answer("""{"ok": true, "added": false, "rgid": "x", "wishlist": []}""")))
		assertEquals(AddOutcome.ADDED, wishlistAddOutcome(answer("""{"ok": true, "added": true, "rgid": "x", "wishlist": []}""")))
		// An lb-bot that sends no `added`: an ok was an add before it said.
		assertEquals(AddOutcome.ADDED, wishlistAddOutcome(answer("""{"ok": true, "wishlist": []}""")))
		assertEquals(AddOutcome.FAILED, wishlistAddOutcome(answer("""{"ok": false, "error": "rgid is required"}""")))
		assertEquals(AddOutcome.FAILED, wishlistAddOutcome(null))
	}

	@Test
	fun aRunsResultIsKeptUntilItHasBeenSeen() {
		val selection = getArtistSelection(getArtistItems(sections))
		val opened = pickedGetArtist(openGetArtist(GetArtistUi()), selection)
		assertEquals(true, opened.open)
		assertEquals(selection.checked, opened.checked)
		val running = startedGetArtist(opened)
		assertEquals(5, running.total)
		// Closed mid-run: the run goes on, and the sheet comes back on it.
		val closed = dismissGetArtist(running)
		assertEquals(false, closed.open)
		assertEquals(true, closed.running)
		assertEquals(running.copy(open = true), openGetArtist(closed))
		// It ends while the sheet is closed: the result stays, said beside the button, and the sheet opens on it.
		val ended = finishedGetArtist(closed, GetArtistResult(added = 4, failed = 1, already = 0))
		assertEquals(true, ended.resultBesideButton)
		val reopened = openGetArtist(ended)
		assertEquals(GetArtistResult(4, 1, 0), reopened.result)
		assertEquals(false, reopened.resultBesideButton)
		// Closed after it was shown: gone, and the next open is a fresh pick.
		val seen = dismissGetArtist(reopened)
		assertEquals(null, seen.result)
		assertEquals(true, openGetArtist(seen).loading)
	}
}
