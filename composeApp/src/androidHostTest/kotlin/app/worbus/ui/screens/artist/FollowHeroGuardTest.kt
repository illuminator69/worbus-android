package app.worbus.ui.screens.artist

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Follow an artist, fix round 3 (re-review R-a, R-d; controller rulings 19 and 21): what the heroes' source must keep.
 * The not-owned hero does not call `heroBudget`, so Ruling 19 is held here: its status pill is always drawn.
 */
class FollowHeroGuardTest {
	private val hero = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/components/ArtistHero.kt").readText()
	private val heading = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/artist/components/DetailHeading.kt").readText()
	private val chip = sourceFile("src/commonMain/kotlin/app/worbus/ui/components/common/FollowChip.kt").readText()

	@Test
	fun theNotOwnedHeroAlwaysDrawsItsStatusPill() {
		val lines = hero.lines()
		val at = lines.indexOfFirst { it.trim().startsWith("StatePill(") }
		assertTrue(at >= 0, "ArtistHero draws no StatePill")
		val before = lines.subList(0, at).last { it.isNotBlank() }.trim()
		assertFalse(before.startsWith("if (") || before.endsWith("{") && "if" in before, "the pill is drawn under a condition: $before")
	}

	@Test
	fun bothHeroesHandTheControlWhetherItIsLive() {
		// R-a: while the page has scrolled (the name faded) the control is told it is not live.
		assertTrue("control(!scrolled)" in hero)
		assertTrue("control(!scrolled)" in heading)
	}

	@Test
	fun theGapBesideTheNameIsTheControlsOwn() {
		// Ruling 21: no empty 8 dp beside the name when no control is drawn: the chip pads itself.
		assertFalse("padding(start = 8.dp).alpha(progress)" in hero || "padding(start = 8.dp).alpha(progress)" in heading)
		assertTrue("padding(start = 8.dp)" in chip)
	}
}
