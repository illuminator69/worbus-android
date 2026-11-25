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

	@Test
	fun theChipIsDisabledWhenNotLiveButKeepsItsColours() {
		// Re-review 2, Q2 and Q3: no tap and no focus while not live, and no colour pop as the hero fades.
		assertTrue("enabled = live," in chip, "FollowChip must use enabled = live")
		assertTrue("disabledContainerColor = enabledColors.containerColor" in chip)
		// Re-review 3: M3 1.5.0-alpha27 reads disabledLabelColor for any disabled chip, selected or not.
		assertTrue("disabledLabelColor = if (following) enabledColors.selectedLabelColor else enabledColors.labelColor" in chip)
		assertTrue("disabledLeadingIconColor = if (following) enabledColors.selectedLeadingIconColor else enabledColors.leadingIconColor" in chip)
		assertTrue("colors = colors," in chip, "the chip must be given those colours")
		assertTrue("disabledSelectedContainerColor = enabledColors.selectedContainerColor" in chip)
		assertTrue("filterChipBorder(enabled = true" in chip)
	}

	@Test
	fun theAboutSheetIsHandedTheBiographyAlone() {
		// Re-review 2, Q1: never lb-bot's header text as the page's own (the sheet draws lb-bot's already).
		val screen = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/artist/ArtistDetailScreen.kt").readText()
		assertTrue("fallbackBio = artistAboutFallbackBio(state.artist.biography, headerBio)" in screen)
	}

	@Test
	fun aHiddenChipResetsItsSheet() {
		// Re-review 3: the early return for Hidden would skip the sheet's own close; the state is reset there.
		assertTrue("sheet = sheet.afterChip(state)" in chip)
	}
}
