package app.worbus.domain.manager

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertTrue

/*
 * Non-admin asks (2026-11-15), Task A3: the wiring that `WishlistSectionsTest` cannot see, read from the source.
 * The notice re-reads the wishlist (and an admin's counts) and returns before every library bump; the hub's frame
 * passes its event to the override rule; both readers follow the revision and drop their answer on a reader change
 * (lane D review findings 4, 5: a deleted return or a lost re-key passed every test there).
 */
class AsksWiringGuardTest {
	private fun text(path: String) = sourceFile("src/commonMain/kotlin/app/worbus/$path").readText()

	@Test
	fun theNoticeReturnsBeforeTheLibraryBump() {
		val manager = text("domain/manager/LbBotManager.kt")
		val body = manager.substringAfter("fun onLibraryChanged(event: LbLibraryEvent = LbLibraryEvent()) {").substringBefore("\n\t}\n")
		val branch = Regex("""if \(libraryEventIsWishlistOnly\(event\)\) \{\s*_wishlistRevision\.value \+= 1\s*requestAttentionRefresh\(force = true\)\s*return\s*\}""")
		assertTrue(branch.containsMatchIn(body), "the wishlist branch must bump, ask the counts and return")
		assertTrue(body.indexOf("libraryEventIsWishlistOnly") < body.indexOf("markLibraryStale()"), "the branch runs first")
		assertTrue("val supportsAsks: Boolean\n\t\tget() = advertisesRoute(ROUTE_WISHLIST_DECIDE)" in manager)
	}

	@Test
	fun theHubFramePassesItsEventToTheOverrideRule() {
		val hub = text("domain/manager/HubManager.kt")
		assertTrue("if (frameRereadsOverrideLists(frameType, libraryEvent)) lbBotManager.requestArtistOverridesRefreshSoon()" in hub)
		assertTrue("lbBotManager.applyAccount(_user.value?.name.orEmpty())" in hub, "the reader key needs the account")
	}

	@Test
	fun bothReadersFollowTheNoticeAndTheReader() {
		val list = text("ui/screens/downloads/viewmodels/WishlistViewModel.kt")
		assertTrue("lbBotManager.wishlistRevision.drop(1)" in list)
		assertTrue("lbBotManager.wishlistReader.drop(1).distinctUntilChanged()" in list)
		assertTrue("_state.value = WishlistUi()" in list, "a reader change keeps nothing of the last answer")
		assertTrue("if (lbBotManager.wishlistReadKey() != key)" in list)
		val album = text("ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		assertTrue("lbBotManager.wishlistRevision.drop(1).collect { if (wishlistAsked) loadWishlisted() }" in album)
		assertTrue("updateRequest { it.copy(wishlist = null) }" in album)
		assertTrue("if (lbBotManager.wishlistReadKey() != key) return@launch" in album)
	}

	/** Task A4: To fix's asks row opens the wishlist, where an admin decides them. */
	@Test
	fun theToFixAsksRowOpensTheWishlist() {
		val screen = text("ui/screens/attention/AttentionScreen.kt")
		assertTrue("onOpenWishlist = { backStack.add(Screen.Wishlist) }" in screen)
		assertTrue("onClick = ui.onOpenWishlist" in screen)
	}
}
