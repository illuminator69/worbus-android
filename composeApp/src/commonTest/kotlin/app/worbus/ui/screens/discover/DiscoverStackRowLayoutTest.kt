package app.worbus.ui.screens.discover

import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Residual B-517: at font scale 2.0 the "Not in library" pill at the row's end left the reason a narrow column, and
 * "Popularity among ListenBrainz's listeners, not a recommendation" read "Popularity / among Lis…". From a large
 * font on, the pill moves under the lines and the reason takes the lines it needs; at the usual sizes the row is
 * as it was (the pill at the end, the reason in two lines at most).
 */
class DiscoverStackRowLayoutTest {
	@Test
	fun atTheUsualSizesThePillStaysAtTheEnd() {
		assertEquals(StackRowLayout(pillAtEnd = true, reasonMaxLines = 2), stackRowLayout(fontScale = 1.0f))
		assertEquals(StackRowLayout(pillAtEnd = true, reasonMaxLines = 2), stackRowLayout(fontScale = 0.85f))
	}

	@Test
	fun atALargeFontThePillMovesOffTheTextAndTheReasonIsWhole() {
		// Android's first step above the default (1.15) already cut the sentence: every step above it moves the pill.
		assertEquals(StackRowLayout(pillAtEnd = false, reasonMaxLines = Int.MAX_VALUE), stackRowLayout(fontScale = 1.15f))
		assertEquals(StackRowLayout(pillAtEnd = false, reasonMaxLines = Int.MAX_VALUE), stackRowLayout(fontScale = 1.3f))
		assertEquals(StackRowLayout(pillAtEnd = false, reasonMaxLines = Int.MAX_VALUE), stackRowLayout(fontScale = 2.0f))
	}
}
