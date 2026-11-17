package app.worbus.ui.screens.external

import app.worbus.domain.manager.DownloadsAccess
import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * B-408: the album page tells "only an admin can" (the server can, this user may not) from "this server
 * isn't set up" (the server cannot) before it draws the request box, and (review m3) says neither until
 * the server has said who the user is.
 */
class AdminOnlyRequestGuardTest {
	@Test
	fun theRequestBoxSaysWhatThisUserMayDo() {
		assertEquals(Support.ABSENT, requestSupport(configured = false, access = DownloadsAccess.ON, sourcePicker = true))
		assertEquals(Support.ADMIN_ONLY, requestSupport(true, DownloadsAccess.ADMIN_ONLY, true))
		assertEquals(Support.DOWNLOADS_OFF, requestSupport(true, DownloadsAccess.SERVER_OFF, true))
		assertEquals(Support.ABSENT, requestSupport(true, DownloadsAccess.ROLE_UNKNOWN, true), "nothing before the welcome")
		assertEquals(Support.NEEDS_HUB_RESTART, requestSupport(true, DownloadsAccess.ON, false))
		assertEquals(Support.YES, requestSupport(true, DownloadsAccess.ON, true))
	}

	@Test
	fun theAlbumPageAsksIt() {
		val page = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt").readText()
		assertTrue("support = requestSupport(lbBot.isConfigured, downloadsAccess, lbBot.supportsSourcePicker)" in page)
		// Non-admin asks: once the wishlist control has a sentence ("Asked. An admin of this server decides."),
		// that one line says it and the box's admin-only line is not drawn beside it.
		assertTrue(
			"support = requestSupport(lbBot.isConfigured, downloadsAccess, lbBot.supportsSourcePicker)\n\t\t\t\t\t\t.besideWishlist(wishlistUi)" in page
		)
		// The control is read only once the server has said who the user is.
		assertTrue("state.request.wishlist?.takeIf { roles.known }" in page)
	}

	@Test
	fun theAdminOnlySentenceIsGone() {
		// Gaps and clips (2026-11-17), the owner: "The 'Only an admin...' text on an unowned album page should be
		// removed (Ask for this album already shows the admin approval warning)." The stage still tells a non-admin
		// from a server that cannot (and "In your library" stays); the box draws nothing for it, not an empty card.
		val box = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/components/RequestBox.kt").readText()
		assertTrue("request_admin_only" !in box, "the box says no admin-only sentence")
		assertTrue("if (stage == RequestStage.Absent || stage == RequestStage.AdminOnly) return" in box, "and draws no card for it")
		val strings = sourceFile("src/commonMain/composeResources/values/strings.xml").readText()
		assertTrue("name=\"request_admin_only\"" !in strings, "the string resource went with it")
		// "This server isn't set up to get albums." stays for a server with downloads off.
		assertTrue("RequestStage.DownloadsOff -> Text(" in box && "Res.string.request_downloads_off" in box)
	}

	@Test
	fun aRefusedWriteGoesThroughThePagesReducer() {
		// Review finding 1 of lane D: the view model writes a write's answer only through albumWishlistAfter,
		// so a refused ask never paints the control "asked" (WishlistControlTest holds the reducer).
		val vm = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt").readText()
		assertTrue("updateRequest { it.copy(wishlist = albumWishlistAfter(it.wishlist ?: held, write)) }" in vm)
		// Three writes and no other: the write's reducer, the read, and (A3) the drop on a reader change.
		assertEquals(3, Regex("""copy\(wishlist = """).findAll(vm).count(), "the write's reducer, the read and the drop, nothing else")
		assertTrue("updateRequest { it.copy(wishlist = null) }" in vm)
		// Fix round 1 (finding 4): an answered read clears the last refusal.
		assertTrue("updateRequest { it.copy(wishlist = AlbumWishlist(read)) }" in vm)
	}
}
