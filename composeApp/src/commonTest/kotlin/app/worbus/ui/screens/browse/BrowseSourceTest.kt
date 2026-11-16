package app.worbus.ui.screens.browse

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Discovery stage 2, Task A3: the Charts page (opened from Search) reads Deezer's chart or ListenBrainz's,
 * chosen by chips above the genre chips and saved like the genre. ListenBrainz's chart is offered only where
 * the hub carries it, and has a week, a month and a year where Deezer has genres.
 */
class BrowseSourceTest {
	@Test
	fun theSavedSourceHoldsWhereTheHubOffersIt() {
		assertEquals(BrowseSource.LISTENBRAINZ, browseSourceOf("listenbrainz", listenBrainzOffered = true))
		assertEquals(BrowseSource.DEEZER, browseSourceOf("deezer", listenBrainzOffered = true))
		// A hub without the route: Deezer, whatever was saved; the saved word is kept for a later hub.
		assertEquals(BrowseSource.DEEZER, browseSourceOf("listenbrainz", listenBrainzOffered = false))
		// Nothing saved, or a word from a newer build: Deezer, today's page.
		assertEquals(BrowseSource.DEEZER, browseSourceOf("", listenBrainzOffered = true))
		assertEquals(BrowseSource.DEEZER, browseSourceOf("spotify", listenBrainzOffered = true))
	}

	@Test
	fun theSourceChipsAreOfferedOnlyOnTheChartsPageWithTheRoute() {
		assertEquals(listOf(BrowseSource.DEEZER, BrowseSource.LISTENBRAINZ), browseSources(BrowseKind.CHARTS, listenBrainzOffered = true))
		assertEquals(emptyList(), browseSources(BrowseKind.CHARTS, listenBrainzOffered = false))
		// Editors' picks are Deezer's alone.
		assertEquals(emptyList(), browseSources(BrowseKind.PICKS, listenBrainzOffered = true))
	}

	@Test
	fun theRangeIsWeekMonthOrYearAndAWeekByDefault() {
		assertEquals(listOf("week", "month", "year"), lbChartRanges())
		assertEquals("month", lbChartRangeOf("month"))
		assertEquals("week", lbChartRangeOf(""))
		assertEquals("week", lbChartRangeOf("decade"))
	}
}
