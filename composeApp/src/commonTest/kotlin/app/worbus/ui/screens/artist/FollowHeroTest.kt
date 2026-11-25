package app.worbus.ui.screens.artist

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import app.worbus.domain.manager.FollowWrite
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbFollows
import app.worbus.domain.manager.LbFollow
import app.worbus.domain.manager.LbMeta
import app.worbus.ui.components.common.FollowMessage
import app.worbus.ui.components.common.FollowSheetState
import app.worbus.ui.components.sheets.aboutSheetProse
import app.worbus.ui.screens.artist.components.artistAboutFallbackBio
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

	@Test
	fun aWikidataOnlyArtistsSheetSaysItOnce() {
		// Re-review 2, Q1: with no Navidrome biography the page's header text IS lb-bot's (its summary, else Wikidata's
		// one-liner); the sheet already draws that, so the page's own text handed to the sheet stays the biography alone.
		val wikidataOnly = LbMeta(wikidataDescription = "English rock band")
		val header = "English rock band"
		val fallback = artistAboutFallbackBio(biography = null, headerBio = header)
		val prose = aboutSheetProse(wikidataOnly, ownText = fallback)
		assertEquals(1, prose.all.count { it == "English rock band" })
		// A summary is drawn once too.
		val summaryOnly = LbMeta(summary = "A long summary.")
		val again = aboutSheetProse(summaryOnly, ownText = artistAboutFallbackBio(null, "A long summary."))
		assertEquals(1, again.all.count { it == "A long summary." })
		// Navidrome's own biography leads, and lb-bot's prose follows under its label.
		val both = aboutSheetProse(summaryOnly, ownText = artistAboutFallbackBio("Navidrome's bio.", "Navidrome's bio."))
		assertEquals(listOf("Navidrome's bio."), both.paragraphs)
		assertEquals(listOf("A long summary."), both.extra)
	}

	@Test
	fun aSheetClosedByAFollowGoneElsewhereForgetsItsLine() {
		// Re-review 2, Q4: a refusal shown just before the follow went away elsewhere does not come back next time.
		val open = FollowSheetState(open = true, message = "Couldn't change who you follow just now. Try again.")
		assertEquals(FollowSheetState(), open.afterFollow(null))
		assertEquals(open, open.afterFollow(LbFollow(mbid = "m")))
		assertEquals(FollowSheetState(), open.closed())
		assertEquals(FollowSheetState(open = true), FollowSheetState(message = "old").opened())
	}

	@Test
	fun aHiddenChipNeverReopensItsSheet() {
		// Re-review 3: lb-bot gone (or the routes missing) hides the chip with its sheet open; when the chip comes back
		// the sheet must not open by itself.
		val open = FollowSheetState(open = true, message = "x")
		assertEquals(FollowSheetState(), open.afterChip(app.worbus.domain.manager.FollowChipState.Hidden))
		assertEquals(open, open.afterChip(app.worbus.domain.manager.FollowChipState.Reserved))
		assertEquals(open, open.afterChip(app.worbus.domain.manager.FollowChipState.Shown(following = true, follow = null)))
	}
}

