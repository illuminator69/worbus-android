package app.worbus.ui.screens.artist

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import app.worbus.domain.manager.FollowWrite
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbFollows
import app.worbus.ui.components.common.FollowMessage
import app.worbus.ui.components.common.followControlActive
import app.worbus.ui.components.common.followWriteMessage
import app.worbus.ui.screens.artist.components.artistAboutOffered
import app.worbus.ui.screens.artist.components.lineDp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Follow an artist, fix round 3 (re-review R-a, R-b, R-c; controller Ruling 22).
 */
class FollowHeroTest {
	@Test
	fun theFadedControlIsInert() {
		// R-a: once the page has scrolled the name and the control fade out; a tap on that bare photo does nothing.
		assertTrue(followControlActive(shown = true, heroScrolled = false))
		assertFalse(followControlActive(shown = true, heroScrolled = true))
		assertFalse(followControlActive(shown = false, heroScrolled = false), "the held place is never a control")
	}

	@Test
	fun aWriteFromTheSheetIsSaidInTheSheet() {
		// R-b: the sheet is a window of its own; the app's snackbar sits under it. A failure there is said in the sheet.
		val refused = FollowWrite.Refused(400, "bad_types", "Pick at least one type.")
		assertEquals(FollowMessage("Pick at least one type.", inSheet = true), followWriteMessage(refused, sheetOpen = true, generic = "g"))
		assertEquals(FollowMessage("Pick at least one type.", inSheet = false), followWriteMessage(refused, sheetOpen = false, generic = "g"))
		assertEquals(
			FollowMessage("g", inSheet = true),
			followWriteMessage(FollowWrite.Failed(LbBotManager.LbError.Busy), sheetOpen = true, generic = "g")
		)
		assertEquals(FollowMessage("g", inSheet = false), followWriteMessage(FollowWrite.Refused(503, "", ""), false, "g"))
		assertNull(followWriteMessage(FollowWrite.Done(LbFollows()), sheetOpen = true, generic = "g"))
	}

	@Test
	fun aLineIsTheFontSizeConvertedTimesItsRatio() {
		// R-c: Compose (ui-text 1.13.0-alpha02 `resolveLineHeightInPx`) scales an sp line height by converting the FONT
		// SIZE (nonlinear above 1.05 on Android 14+) and keeping the line's ratio to it; the budget must read the same.
		val bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp)
		val displaySmall = TextStyle(fontSize = 36.sp, lineHeight = 44.sp)
		for (scale in listOf(1f, 1.3f, 2f)) {
			val d = Density(1f, scale)
			for (style in listOf(bodySmall, displaySmall)) {
				val expected = with(d) { style.fontSize.toDp().value } * (style.lineHeight.value / style.fontSize.value)
				assertEquals(expected, d.lineDp(style), 0.001f, "at $scale")
				// Never shorter than the line height converted on its own (the converter compresses larger sizes more).
				assertTrue(d.lineDp(style) >= with(d) { style.lineHeight.toDp().value } - 0.001f, "at $scale")
			}
		}
	}

	@Test
	fun aBioAlwaysOpensTheAboutSheet() {
		// Ruling 22: More always leads somewhere: the sheet shows the bio itself when lb-bot has nothing.
		assertTrue(artistAboutOffered(bio = "A short bio.", metaHasMore = false))
		assertTrue(artistAboutOffered(bio = null, metaHasMore = true))
		assertFalse(artistAboutOffered(bio = " ", metaHasMore = false))
		assertFalse(artistAboutOffered(bio = null, metaHasMore = false))
	}
}
