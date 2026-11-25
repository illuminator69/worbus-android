package app.worbus.ui.screens.artist

import app.worbus.ui.screens.artist.components.HeroBudget
import app.worbus.ui.screens.artist.components.heroBudget
import kotlin.test.Test
import kotlin.test.assertEquals

/*
 * Follow an artist, fix round 1 (review I1): both artist heroes are a fixed height with their text anchored at the
 * bottom, so whatever they hold must fit under the top bar. The Follow control sits on the name's row (its height
 * reserved, so the name never moves when the control comes or goes); the teaser gives up lines, and the not-owned
 * page's pill goes, before anything runs under the top bar. Heights in dp; lines at M3's sizes: bodySmall 16 sp,
 * labelMedium 16 sp (+8 dp padding for a pill), displaySmall 44 sp, the name's row at least 48 dp.
 */
class HeroBudgetTest {
	// The hero's text height under the top bar: 400 dp / (width / 300 dp).
	private fun space(widthDp: Float) = 400f / (widthDp / 300f)

	private fun owned(widthDp: Float, scale: Float, bio: Boolean = true, more: Boolean = true) =
		heroBudget(space(widthDp), lineDp = 16f * scale, nameDp = 44f * scale, pillDp = 0f, teaser = bio, more = more)

	private fun unowned(widthDp: Float, scale: Float) =
		heroBudget(space(widthDp), lineDp = 16f * scale, nameDp = 44f * scale, pillDp = 16f * scale + 8f, teaser = false, more = false)

	@Test
	fun portraitAtEveryScaleKeepsTheWholeTeaser() {
		for (scale in listOf(1f, 1.3f)) assertEquals(HeroBudget(teaserLines = 3, more = true, pill = false), owned(411f, scale))
		assertEquals(HeroBudget(teaserLines = 3, more = true, pill = false), owned(411f, 2f))
		assertEquals(HeroBudget(0, false, pill = true), unowned(411f, 2f))
	}

	@Test
	fun landscapeGivesUpTeaserLinesNotTheTopBar() {
		// 900 dp wide: 133 dp under the top bar.
		val atOne = owned(900f, 1f)
		assertEquals(HeroBudget(teaserLines = 3, more = true, pill = false), atOne)
		val at13 = owned(900f, 1.3f)
		assertEquals(HeroBudget(teaserLines = 2, more = true, pill = false), at13)
		val at2 = owned(900f, 2f)
		assertEquals(HeroBudget(teaserLines = 0, more = false, pill = false), at2)
		for ((scale, budget) in listOf(1f to atOne, 1.3f to at13, 2f to at2)) {
			assertTrue(budget.heightDp(16f * scale, nameRowDp(44f * scale), 0f) <= space(900f), "fits at $scale")
		}
	}

	@Test
	fun theNotOwnedPillGoesBeforeTheNameDoes() {
		assertEquals(HeroBudget(0, false, pill = true), unowned(900f, 1f))
		assertEquals(HeroBudget(0, false, pill = true), unowned(900f, 1.3f))
		// At 2.0: pill 40 + 8 + name row 88 = 136 > 133: the pill goes.
		assertEquals(HeroBudget(0, false, pill = false), unowned(900f, 2f))
	}

	@Test
	fun noBioMeansNoTeaser() {
		assertEquals(HeroBudget(0, false, pill = false), owned(411f, 1f, bio = false))
		assertEquals(HeroBudget(3, false, pill = false), owned(411f, 1f, more = false))
	}

	private fun nameRowDp(nameDp: Float) = maxOf(nameDp, 48f)

	private fun assertTrue(value: Boolean, message: String) = kotlin.test.assertTrue(value, message)
}
