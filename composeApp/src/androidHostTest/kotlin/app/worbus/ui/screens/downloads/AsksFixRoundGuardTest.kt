package app.worbus.ui.screens.downloads

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * Non-admin asks, fix round 1 (lane A review): the wiring the pure tests cannot reach, read from the source.
 */
class AsksFixRoundGuardTest {
	private fun text(path: String) = sourceFile("src/commonMain/kotlin/app/worbus/$path").readText()
	private val albumVm get() = text("ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")

	/** Finding 3: the album page drops a write's answer that came back for another account or role. */
	@Test
	fun theAlbumPagesWriteIsKeyedByTheReader() {
		assertTrue(
			"if (lbBotManager.wishlistReadKey() == key) updateRequest { it.copy(wishlist = albumWishlistAfter(it.wishlist ?: held, write)) }"
				in albumVm
		)
	}

	/** Finding 12: of two reads on the album page, the one asked last wins, whichever lands last. */
	@Test
	fun theAlbumPagesLatestReadWins() {
		assertTrue("val asked = ++wishlistReadSeq" in albumVm)
		assertTrue("if (asked != wishlistReadSeq) return@launch" in albumVm)
	}

	/** Finding 4: the refusal line is announced (a live region), on the album page and the wishlist page. */
	@Test
	fun theRefusalIsAnnounced() {
		val album = text("ui/screens/external/ExternalAlbumScreen.kt")
		val page = text("ui/screens/downloads/WishlistSection.kt")
		assertTrue("liveRegion = LiveRegionMode.Polite" in album)
		assertTrue("liveRegion = LiveRegionMode.Polite" in page)
	}

	/** Finding 6: a rotation keeps the row's sheet and the Decline dialog (and so its typed note). */
	@Test
	fun theDeclineDialogSurvivesARotation() {
		val page = text("ui/screens/downloads/WishlistSection.kt")
		assertTrue("var sheetOpen by rememberSaveable { mutableStateOf(false) }" in page)
		assertTrue("var declining by rememberSaveable { mutableStateOf(false) }" in page)
	}

	/** Finding 11: a stale row says so, the fold's button names what it folds, the capsule grows with the font. */
	@Test
	fun theAccessibilityNotesAreDone() {
		val page = text("ui/screens/downloads/WishlistSection.kt")
		assertTrue("Res.string.wishlist_stale_state" in page)
		assertTrue("Res.string.wishlist_declined_show_label" in page)
		assertTrue("Res.string.wishlist_declined_hide_label" in page)
		val album = text("ui/screens/external/ExternalAlbumScreen.kt")
		assertFalse("TextAutoSize.StepBased(minFontSize = 1.sp" in album, "the capsule's words shrank instead of growing")
		assertTrue("heightIn(min = 44.dp)" in album)
	}

	/** Residual N1: a pull's `load` keeps the placement, so the rows stay on screen until lb-bot answers. */
	@Test
	fun aPullKeepsTheRowsOnScreen() {
		val vm = text("ui/screens/downloads/viewmodels/WishlistViewModel.kt")
		val load = vm.substringAfter("fun load(newVisit: Boolean = false): Job {").substringBefore("}.also { loadJob = it }")
		assertTrue("if (newVisit) placeAfresh = true" in load)
		assertFalse("placement = null" in load, "a pull must not clear the rows it is refreshing")
	}

	/** Residual: the live-region lines are always composed (no early return), and the stale words are on the row. */
	@Test
	fun theLiveRegionLinesAreAlwaysThere() {
		val album = text("ui/screens/external/ExternalAlbumScreen.kt")
		val line = album.substringAfter("private fun WishlistLine(").substringBefore("\n}\n")
		assertFalse("&& !withdraw) return" in line, "the line returned early, so a refusal appeared rather than changed")
		val page = text("ui/screens/downloads/WishlistSection.kt")
		assertFalse("state.notice?.let { notice ->\n\t\t\t\titem(" in page, "the notice item came and went")
		assertTrue("modifier = if (stale) Modifier.semantics { stateDescription = staleWords } else Modifier" in page)
		assertFalse("maxLines = 2," in album.substringAfter("private fun ExternalAlbumButtons(").substringBefore("private fun WishlistLine("))
	}
}
