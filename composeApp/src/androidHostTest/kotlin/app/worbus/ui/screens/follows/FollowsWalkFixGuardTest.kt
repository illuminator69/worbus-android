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
		assertTrue("followChipState(announced, mbid, answer, available, reading)" in chip)
	}

	@Test
	fun aFailedFirstReadIsRetriedWithTheDesktopsBackoff() {
		// Rulings 27 and 29: the manager retries through the pure rule (capped), its delay, and the foreground wait.
		val manager = sourceFile("src/commonMain/kotlin/app/worbus/domain/manager/LbBotManager.kt").readText()
		assertTrue("followsRetryAfter(read, followsStore.answer.value != null, _available.value, followsFailures)" in manager)
		assertTrue("val wait = followsRetryDelayMs(followsFailures++)" in manager)
		assertTrue("awaitFollowsRetry(wait, appForeground)" in manager)
	}

	@Test
	fun theActivityTellsTheManagerWhenTheAppIsInTheForeground() {
		// Ruling 29: the retry pauses in the background; the activity's STARTED state is the app's foreground signal.
		val activity = sourceFile("../androidApp/src/main/kotlin/app/worbus/androidApp/MainActivity.kt").readText()
		assertTrue("lbBot.setAppForeground(true)" in activity && "lbBot.setAppForeground(false)" in activity)
	}

	@Test
	fun theStoredScopeWaitsWhileARetryWaits() {
		// Ruling 29: Fresh, Home's shelf and Discover read the follows as pending while a retry waits.
		for (path in listOf(
			"src/commonMain/kotlin/app/worbus/ui/screens/fresh/viewmodels/FreshViewModel.kt",
			"src/commonMain/kotlin/app/worbus/ui/screens/home/HomeViewModel.kt",
			"src/commonMain/kotlin/app/worbus/ui/screens/discover/viewmodels/DiscoverViewModel.kt"
		)) {
			val text = sourceFile(path).readText()
			assertTrue("lbBotManager.followsReading" in text, "$path reads the retry")
		}
	}

	@Test
	fun theFreshTitleNeverWraps() {
		// B-562: "Fres" / "h" beside "Following (N)" at font 2.0; the title ellipsizes instead.
		assertTrue("Text(stringResource(Res.string.title_fresh), maxLines = 1, overflow = TextOverflow.Ellipsis)" in fresh)
	}

	@Test
	fun theFollowsRowsKeepTheirWordsAndHeadersDoNotTruncate() {
		// B-563, Ruling 28: the state words are lines of their own under the facts, never under the ellipsis.
		assertTrue("stateLines.forEach { Text(it) }" in row, "LibraryRow draws each state line whole")
		assertTrue("maxLines = titleLines" in header, "GroupHeader lets a caller keep its title whole")
		assertEquals(2, Regex("""stateLines = text.state""").findAll(follows).count(), "both row kinds")
		assertTrue("followsReleaseRowText(" in follows && "followsFollowRowText(" in follows)
		assertEquals(2, Regex("""titleLines = Int.MAX_VALUE""").findAll(follows).count(), "both section headers")
	}

	@Test
	fun homesFreshShelfWaitsForTheFollows() {
		// B-561.
		assertTrue("homeFreshWaiting(" in home)
	}
}
