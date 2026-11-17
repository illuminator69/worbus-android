package app.worbus.ui.components.layouts

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Post-walk fix B-506: a row's title took the left half of a two-column grid even with no "See all" in the
 * right half, so "From your weekly playlists, not in your library" ran to four lines. With no action the
 * title takes the whole line (and stops at two lines, ellipsised, at any font scale).
 */
class SectionHeaderTest {
	@Test
	fun aTitleWithNoActionTakesTheWholeLine() {
		assertEquals(2, headerTitleSpan(hasAction = false, maxLineSpan = 2))
		assertEquals(1, headerTitleSpan(hasAction = true, maxLineSpan = 2))
		assertEquals(3, headerTitleSpan(hasAction = false, maxLineSpan = 3))
	}

	@Test
	fun aTitleAndAReasonStopAtTwoLines() {
		assertEquals(2, SECTION_TITLE_MAX_LINES)
		assertEquals(2, SECTION_REASON_MAX_LINES)
	}
}
