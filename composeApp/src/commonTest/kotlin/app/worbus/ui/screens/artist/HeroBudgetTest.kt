package app.worbus.ui.screens.artist

import app.worbus.ui.screens.artist.components.HeroBudget
import app.worbus.ui.screens.artist.components.heroBudget
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Follow an artist, fix rounds 1 and 2 (review I1, controller rulings 18 and 19): both artist heroes are a fixed
 * height with their text anchored at the bottom. The Follow control sits on the name's row (its height reserved, so
 * the name never moves); the teaser gives up lines first. Its "More" (the only way to the About sheet) is never given
 * up while there is a bio (Ruling 18), and the not-owned page's status pill is never dropped (Ruling 19): what still
 * does not fit is marked `fits = false`, and the hero's text then scrolls inside the hero, never under the top bar.
 * Heights in dp at M3's sizes: bodySmall 16 sp, labelMedium 16 sp (+8 dp for a pill), displaySmall 44 sp, the name's
 * row at least 48 dp.
 */
class HeroBudgetTest {
	// The hero's text height under the top bar: 400 dp / (width / 300 dp).
	private fun space(widthDp: Float) = 400f / (widthDp / 300f)

	private fun owned(widthDp: Float, scale: Float, bio: Boolean = true, truncated: Boolean = true, about: Boolean = true) =
		heroBudget(
			space(widthDp), lineDp = 16f * scale, nameDp = 44f * scale, pillDp = 0f,
			teaser = bio, truncated = truncated, about = about
		)

	private fun unowned(widthDp: Float, scale: Float) =
		heroBudget(
			space(widthDp), lineDp = 16f * scale, nameDp = 44f * scale, pillDp = 16f * scale + 8f,
			teaser = false, truncated = false, about = false
		)

	private fun fitsIn(budget: HeroBudget, widthDp: Float, scale: Float, pillDp: Float = 0f) =
		budget.heightDp(16f * scale, maxOf(44f * scale, 48f), pillDp) <= space(widthDp)

	@Test
	fun portraitAtEveryScaleKeepsTheWholeTeaser() {
		for (scale in listOf(1f, 1.3f, 2f)) {
			assertEquals(HeroBudget(teaserLines = 3, more = true, pill = false, fits = true), owned(411f, scale), "at $scale")
		}
		assertEquals(HeroBudget(0, false, pill = true, fits = true), unowned(411f, 2f))
	}

	@Test
	fun landscapeAtOnePointThreeCutsTheTeaserAndKeepsMore() {
		// 900 dp wide: 133 dp under the top bar. Three lines and More are 150 dp; two lines and More, 130.
		val budget = owned(900f, 1.3f)
		assertEquals(HeroBudget(teaserLines = 2, more = true, pill = false, fits = true), budget)
		assertTrue(fitsIn(budget, 900f, 1.3f))
		// A bio whole in three lines needs no More, and fits.
		assertEquals(HeroBudget(3, more = false, pill = false, fits = true), owned(900f, 1.3f, truncated = false))
		// A bio cut short by the budget keeps More, though its 220 characters were not cut (Ruling 18).
		// 1000 dp: 120 dp; three whole lines (128) do not fit, so one line and More (109).
		assertEquals(HeroBudget(1, more = true, pill = false, fits = true), owned(1000f, 1.3f, truncated = false))
	}

	@Test
	fun landscapeAtTwoKeepsMoreAloneWithNoTeaserLines() {
		// No teaser line fits beside More (162 dp with one line); More alone, 128 dp, does: the way to About stays.
		val budget = owned(900f, 2f)
		assertEquals(HeroBudget(teaserLines = 0, more = true, pill = false, fits = true), budget)
		assertTrue(fitsIn(budget, 900f, 2f))
		// With no About sheet to open, nothing is kept for it: that line holds one line of the teaser instead.
		assertEquals(HeroBudget(1, more = false, pill = false, fits = true), owned(900f, 2f, about = false))
	}

	@Test
	fun theNotOwnedPillIsNeverDropped() {
		assertEquals(HeroBudget(0, false, pill = true, fits = true), unowned(900f, 1f))
		assertEquals(HeroBudget(0, false, pill = true, fits = true), unowned(900f, 1.3f))
		// At 2.0: pill 40 + 8 + name row 88 = 136 > 133. The pill stays; the hero's text scrolls inside the hero.
		assertEquals(HeroBudget(0, false, pill = true, fits = false), unowned(900f, 2f))
	}

	@Test
	fun noBioMeansNoTeaserAndNoMore() {
		assertEquals(HeroBudget(0, false, pill = false, fits = true), owned(411f, 1f, bio = false))
		assertEquals(HeroBudget(3, false, pill = false, fits = true), owned(411f, 1f, truncated = false))
	}
}
