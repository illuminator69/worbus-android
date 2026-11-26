package app.worbus.ui.screens.follows

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Follow an artist, the walk's fixes (B-560, B-562, B-563, B-564, B-561): what the layout source must keep. The
 * rules behind them are pure and tested beside their models; these hold the call sites a host test cannot draw.
 */
class FollowsWalkFixGuardTest {
	private val chip = sourceFile("src/commonMain/kotlin/app/worbus/ui/components/common/FollowChip.kt").readText()
	private val follows = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/follows/FollowsScreen.kt").readText()
	private val fresh = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/fresh/FreshScreen.kt").readText()
	private val home = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/home/HomeScreen.kt").readText()
	private val row = sourceFile("src/commonMain/kotlin/app/worbus/ui/components/common/LibraryRow.kt").readText()
	private val header = sourceFile("src/commonMain/kotlin/app/worbus/ui/components/common/GroupHeader.kt").readText()

	@Test
	fun theFollowingSheetScrollsAndRestsFullyShown() {
		// B-560: in landscape at font 2.0 "Unfollow" was below the screen and the sheet did not scroll.
		val sheet = chip.substringAfter("private fun FollowSheet(").substringBefore("\n}\n")
		assertTrue("ModalBottomSheet(onDismissRequest = onDismiss)" in sheet, "the wrapper's one resting place, fully shown")
		assertTrue(".verticalScroll(rememberScrollState())" in sheet, "the sheet's body is one scrolling column")
	}

	@Test
	fun theFollowsMenuSheetScrollsToo() {
		val menu = follows.substringAfter("menuFor?.let { row ->").substringBefore("LaunchedEffect(Unit)")
		assertTrue(".verticalScroll(rememberScrollState())" in menu)
	}

	@Test
	fun theSheetReadsTheFollowsWhenOpened() {
		// B-564: a server setting changed since the page opened shows in the sheet.
		assertTrue("LaunchedEffect(sheet.open) { if (sheet.open) lbBot.refreshFollows() }" in chip)
	}

	@Test
	fun theControlFollowsLbBotAndTheReadInFlight() {
		assertTrue("followChipState(announced, mbid, answer, readFailed, available, reading)" in chip)
	}

	@Test
	fun theFreshTitleNeverWraps() {
		// B-562: "Fres" / "h" beside "Following (N)" at font 2.0; the title ellipsizes instead.
		assertTrue("Text(stringResource(Res.string.title_fresh), maxLines = 1, overflow = TextOverflow.Ellipsis)" in fresh)
	}

	@Test
	fun theFollowsRowsKeepTheirWordsAndHeadersDoNotTruncate() {
		// B-563.
		assertTrue("maxLines = lineLines" in row, "LibraryRow lets a caller give its line more lines")
		assertTrue("maxLines = titleLines" in header, "GroupHeader lets a caller keep its title whole")
		assertEquals(2, Regex("""lineLines = FOLLOWS_ROW_LINES""").findAll(follows).count(), "both row kinds")
		assertEquals(2, Regex("""titleLines = Int.MAX_VALUE""").findAll(follows).count(), "both section headers")
		assertEquals(2, Regex("""followsRowLine\(""").findAll(follows).count(), "both row kinds put their state first")
	}

	@Test
	fun homesFreshShelfWaitsForTheFollows() {
		// B-561.
		assertTrue("homeFreshWaiting(" in home)
	}
}
