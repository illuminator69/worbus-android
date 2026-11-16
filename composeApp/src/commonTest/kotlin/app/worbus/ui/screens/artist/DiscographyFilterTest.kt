package app.worbus.ui.screens.artist

import app.worbus.domain.manager.LbRelease
import app.worbus.domain.models.DomainAlbum
import app.worbus.ui.screens.artist.viewmodels.DiscographyEntry
import app.worbus.ui.screens.artist.viewmodels.DiscographySection
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

/*
 * P4 round 2: the discography page's chips. Type chips count each type ("All" counts them all),
 * an ownership filter flattens the list and counts its matches against the whole, and a sort orders
 * within a section. The artist page's few "popular releases" are the most played first.
 */
class DiscographyFilterTest {
	private fun album(id: String, plays: Int) = DomainAlbum(
		id = id, name = id, artistName = "A", artistId = "a", year = null, coverArtId = null,
		genre = null, genres = emptyList(), songCount = 7, duration = null, createdAt = Instant.fromEpochSeconds(0),
		starredAt = null, lastPlayedAt = null, userRating = null, version = null, musicBrainzId = null,
		songs = emptyList(), playCount = plays
	)

	private fun owned(key: String, year: String, plays: Int) =
		DiscographyEntry(key, key, year, album = album("al-$key", plays), release = LbRelease(rgid = key, title = key, status = "present"))

	private fun missing(key: String, year: String) =
		DiscographyEntry(key, key, year, release = LbRelease(rgid = key, title = key, status = "missing"))

	private fun partly(key: String, year: String, plays: Int) = DiscographyEntry(
		key, key, year, album = album("al-$key", plays),
		release = LbRelease(rgid = key, title = key, status = "incomplete", groupId = "g-$key", present = 9, total = 12)
	)

	private fun syncing(key: String, year: String) =
		DiscographyEntry(key, key, year, release = LbRelease(rgid = key, title = key, status = "present"))

	private val sections = listOf(
		DiscographySection(
			"album",
			listOf(
				owned("quiet", "2022", plays = 54),
				partly("soft", "2024", plays = 61),
				syncing("wire", "2025"),
				missing("slow", "2019"),
				owned("static", "2018", plays = 5)
			)
		),
		DiscographySection("ep", listOf(missing("ghost", "2017"), owned("night", "2020", plays = 3))),
		DiscographySection("single", emptyList())
	)

	@Test
	fun typeChipsCountEachTypeAndAllCountsThemAllSkippingEmptyTypes() {
		assertEquals(
			listOf(TypeChip(null, 7), TypeChip("album", 5), TypeChip("ep", 2)),
			typeChips(sections)
		)
	}

	@Test
	fun ownershipReadsPartlyBeforeOwnedAndCountsSyncingAsOwned() {
		val all = sections.flatMap { it.entries }.associate { it.key to ownershipOf(it) }
		assertEquals(Ownership.PARTLY, all["soft"])
		assertEquals(Ownership.OWNED, all["quiet"])
		assertEquals(Ownership.OWNED, all["wire"])
		assertEquals(Ownership.MISSING, all["slow"])
	}

	@Test
	fun noFilterKeepsTheSectionsAndSortsMostPlayedWithinEach() {
		val view = discographyView(sections, DiscographyFilter())
		assertEquals(false, view.flat)
		assertEquals(listOf("album", "ep"), view.sections.map { it.type })
		// Plays first; the unplayed ones (nothing in the library to play) newest first.
		assertEquals(listOf("soft", "quiet", "static", "wire", "slow"), view.sections[0].entries.map { it.key })
		assertEquals(7, view.matched)
		assertEquals(7, view.total)
	}

	@Test
	fun aTypeChipKeepsOnlyThatSection() {
		val view = discographyView(sections, DiscographyFilter(type = "ep"))
		assertEquals(listOf("ep"), view.sections.map { it.type })
		assertEquals(2, view.matched)
		assertEquals(7, view.total)
	}

	@Test
	fun aTypeThatIsGoneShowsEverythingRatherThanNothing() {
		val view = discographyView(sections, DiscographyFilter(type = "live"))
		assertEquals(listOf("album", "ep"), view.sections.map { it.type })
	}

	@Test
	fun anOwnershipFilterFlattensTheListAndCountsMatchesAgainstTheWhole() {
		val view = discographyView(sections, DiscographyFilter(ownership = Ownership.MISSING, sort = DiscographySort.NEWEST))
		assertTrue(view.flat)
		assertEquals(listOf("slow", "ghost"), view.sections.single().entries.map { it.key })
		assertEquals(2, view.matched)
		assertEquals(7, view.total)
	}

	@Test
	fun ownershipAndTypeCombine() {
		val view = discographyView(sections, DiscographyFilter(type = "album", ownership = Ownership.OWNED, sort = DiscographySort.OLDEST))
		assertEquals(listOf("static", "quiet", "wire"), view.sections.single().entries.map { it.key })
	}

	@Test
	fun anOwnershipFilterWithNoMatchesHasNoSections() {
		val only = listOf(DiscographySection("album", listOf(owned("quiet", "2022", 1))))
		val view = discographyView(only, DiscographyFilter(ownership = Ownership.MISSING))
		assertTrue(view.sections.isEmpty())
		assertEquals(0, view.matched)
		assertEquals(1, view.total)
	}

	@Test
	fun titleSortIgnoresCaseAndBlankYearsSortLast() {
		val mixed = listOf(
			DiscographySection("album", listOf(missing("b", ""), missing("C", "2001"), missing("a", "1999")))
		)
		assertEquals(listOf("a", "b", "C"), discographyView(mixed, DiscographyFilter(sort = DiscographySort.TITLE)).sections[0].entries.map { it.key })
		assertEquals(listOf("C", "a", "b"), discographyView(mixed, DiscographyFilter(sort = DiscographySort.NEWEST)).sections[0].entries.map { it.key })
		assertEquals(listOf("a", "C", "b"), discographyView(mixed, DiscographyFilter(sort = DiscographySort.OLDEST)).sections[0].entries.map { it.key })
	}

	@Test
	fun popularReleasesAreTheMostPlayedThenSyncingThenNewestMissingAlbums() {
		assertEquals(listOf("soft", "quiet", "static", "night"), popularReleases(sections).map { it.key })
		assertEquals(
			listOf("soft", "quiet", "static", "night", "wire", "slow"),
			popularReleases(sections, limit = 10).map { it.key }
		)
	}

	@Test
	fun popularReleasesOfAnArtistTheLibraryLacksAreItsNewestAlbums() {
		val none = listOf(DiscographySection("album", listOf(missing("x", "2001"), missing("y", "2010"))), DiscographySection("ep", listOf(missing("z", "2020"))))
		assertEquals(listOf("y", "x"), popularReleases(none).map { it.key })
	}

	/*
	 * B-405 review m1: the discography is a lazy list, which throws on a repeated key where the old Column
	 * drew the row twice. Two lb-bot rows with one rgid used to become two entries keyed alike.
	 */
	@Test
	fun aRepeatedKeyIsListedOnce() {
		val twice = listOf(DiscographySection("album", listOf(missing("rg", "2001"), missing("rg", "2001"), missing("other", "2000"))))
		assertEquals(listOf("other", "rg"), discographyView(twice, DiscographyFilter()).sections.single().entries.map { it.key }.sorted())
		val flat = discographyView(twice, DiscographyFilter(ownership = Ownership.MISSING))
		assertEquals(listOf("other", "rg"), flat.sections.single().entries.map { it.key }.sorted())
		assertEquals(2, flat.matched)
	}

	// --- Discovery stage 2: ListenBrainz plays (Task A2) -----------------------------------------

	private val lacking = listOf(
		DiscographySection("album", listOf(missing("a", "2020"), missing("B", "2015"), missing("c", "2010"), missing("d", "2022"))),
		DiscographySection("single", listOf(missing("s", "2023")))
	)

	@Test
	fun popularReleasesOrderTheMissingAlbumsByListenBrainzPlaysThenNewest() {
		// Keys are lower-case on the popularity side; an entry's rgid matches whatever its case.
		val plays = mapOf("b" to 100L, "c" to 500L, "s" to 9_000L)
		assertEquals(listOf("c", "B", "d", "a"), popularReleases(lacking, lbPlays = plays).map { it.key })
		// No answer: today's newest first.
		assertEquals(listOf("d", "a", "B", "c"), popularReleases(lacking).map { it.key })
		// Owned albums keep the library's own plays ahead of them.
		assertEquals(listOf("soft", "quiet", "static", "night"), popularReleases(sections, lbPlays = mapOf("slow" to 1L)).map { it.key })
		assertEquals(
			listOf("soft", "quiet", "static", "night", "wire", "slow"),
			popularReleases(sections, limit = 10, lbPlays = mapOf("slow" to 1L)).map { it.key }
		)
	}

	@Test
	fun theListenBrainzSortIsByPlaysWithTheUnplayedLastNewestFirst() {
		val plays = mapOf("b" to 100L, "c" to 500L)
		val view = discographyView(lacking, DiscographyFilter(sort = DiscographySort.LISTENBRAINZ_POPULAR), plays)
		assertEquals(listOf("c", "B", "d", "a"), view.sections[0].entries.map { it.key })
		// A popular single sorts by its plays like any release (review note 8: two singles, so a wrong comparator fails).
		val twoSingles = listOf(DiscographySection("single", listOf(missing("s1", "2023"), missing("s2", "2001"), missing("s3", "2010"))))
		val singles = discographyView(twoSingles, DiscographyFilter(sort = DiscographySort.LISTENBRAINZ_POPULAR), mapOf("s2" to 7L, "s3" to 90L))
		assertEquals(listOf("s3", "s2", "s1"), singles.sections[0].entries.map { it.key })
	}

	@Test
	fun theListenBrainzSortIsOfferedOnlyWithAnAnswer() {
		assertEquals(
			listOf(DiscographySort.MOST_PLAYED, DiscographySort.NEWEST, DiscographySort.OLDEST, DiscographySort.TITLE),
			sortsOffered(playsKnown = true, lbPopularKnown = false)
		)
		assertEquals(
			listOf(DiscographySort.MOST_PLAYED, DiscographySort.LISTENBRAINZ_POPULAR, DiscographySort.NEWEST, DiscographySort.OLDEST, DiscographySort.TITLE),
			sortsOffered(playsKnown = true, lbPopularKnown = true)
		)
		assertEquals(
			listOf(DiscographySort.LISTENBRAINZ_POPULAR, DiscographySort.NEWEST, DiscographySort.OLDEST, DiscographySort.TITLE),
			sortsOffered(playsKnown = false, lbPopularKnown = true)
		)
	}

	@Test
	fun aSavedSortThatIsNotOfferedFallsBackToThePagesDefault() {
		val lb = DiscographyFilter(type = "album", sort = DiscographySort.LISTENBRAINZ_POPULAR)
		assertEquals(lb.copy(sort = DiscographySort.MOST_PLAYED), lb.offered(playsKnown = true, lbPopularKnown = false))
		assertEquals(lb.copy(sort = DiscographySort.NEWEST), lb.offered(playsKnown = false, lbPopularKnown = false))
		assertEquals(lb, lb.offered(playsKnown = false, lbPopularKnown = true))
		val most = DiscographyFilter(sort = DiscographySort.MOST_PLAYED)
		assertEquals(most.copy(sort = DiscographySort.NEWEST), most.offered(playsKnown = false, lbPopularKnown = true))
	}

	@Test
	fun popularIsLbBotsMarkByReleaseGroupAndNothingWithoutAnAnswer() {
		val b = lacking[0].entries[1]
		assertTrue(isLbPopular(b, setOf("b")))
		assertEquals(false, isLbPopular(b, emptySet()))
		// The library's own album list (no lb-bot index) has no release group to mark.
		assertEquals(false, isLbPopular(DiscographyEntry("x", "x", "2001", album = album("al-x", 1)), setOf("x")))
	}

	// --- Fix round: the strip's order fixed at its first draw (Ruling 11), a restored sort held (note 7) ---

	@Test
	fun theStripsOrderIsFixedAtItsFirstDrawAndALateAnswerDoesNotMoveIt() {
		// First draw before the answer: today's order, newest first, and that order is kept.
		val (first, freeze) = frozenPopularReleases(null, lacking, lbPlays = null)
		assertEquals(listOf("d", "a", "B", "c"), first.map { it.key })
		val plays = mapOf("b" to 100L, "c" to 500L)
		val (later, kept) = frozenPopularReleases(freeze, lacking, lbPlays = plays)
		assertEquals(listOf("d", "a", "B", "c"), later.map { it.key })
		assertEquals(freeze, kept)
		// A new visit (nothing frozen) draws in ListenBrainz's order.
		assertEquals(listOf("c", "B", "d", "a"), frozenPopularReleases(null, lacking, lbPlays = plays).first.map { it.key })
	}

	@Test
	fun theStripIsSortedAgainWhenItsReleasesChange() {
		val (_, freeze) = frozenPopularReleases(null, lacking, lbPlays = null)
		// "c" landed: a release changed where the library stands on it, so the strip is drawn again.
		val landed = listOf(
			DiscographySection("album", listOf(missing("a", "2020"), missing("B", "2015"), owned("c", "2010", plays = 3), missing("d", "2022"))),
			DiscographySection("single", listOf(missing("s", "2023")))
		)
		val (strip, next) = frozenPopularReleases(freeze, landed, lbPlays = mapOf("b" to 100L))
		assertEquals(listOf("c", "B", "d", "a"), strip.map { it.key })
		assertTrue(next != freeze)
		// The rows themselves are the current ones, in the kept order.
		val (again, _) = frozenPopularReleases(next, landed, lbPlays = null)
		assertEquals(Ownership.OWNED, ownershipOf(again.first()))
		// Nothing to draw freezes nothing.
		assertEquals(null, frozenPopularReleases(null, emptyList(), lbPlays = null).second)
	}

	@Test
	fun aRestoredListenBrainzSortHoldsWhileTheAnswerIsOnItsWay() {
		val lb = DiscographyFilter(sort = DiscographySort.LISTENBRAINZ_POPULAR)
		// Still reading: the sort holds, so the menu and the list do not flip twice.
		assertEquals(lb, lb.offered(playsKnown = true, lbPopularKnown = false, lbPending = true))
		assertEquals(DiscographySort.LISTENBRAINZ_POPULAR in sortsOffered(true, lbPopularKnown = false, lbPending = true, current = lb.sort), true)
		// Answered with nothing: the page's default.
		assertEquals(lb.copy(sort = DiscographySort.MOST_PLAYED), lb.offered(playsKnown = true, lbPopularKnown = false, lbPending = false))
		// Another sort is not offered ListenBrainz's while it is pending.
		assertEquals(false, DiscographySort.LISTENBRAINZ_POPULAR in sortsOffered(true, lbPopularKnown = false, lbPending = true, current = DiscographySort.NEWEST))
	}
}
