package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.test.assertNull

/* I-014: which hub devices the shade's switcher lists, and which one the routing session names. */
class HubRoutesTest {
	private fun device(
		id: String,
		name: String = id,
		online: Boolean = true,
		isActive: Boolean = false,
		reachable: Boolean? = null,
		platform: String = "desktop"
	) = HubDevice(
		id = id, name = name, platform = platform, online = online, isActive = isActive,
		volume = 40, reachable = reachable
	)

	private fun ids(routes: List<HubRoute>) = routes.map { it.id }

	@Test
	fun listsWhatThePickerOffersAndNeverThisPhone() {
		val devices = listOf(
			device("me", platform = "android"),
			device("desk"),
			device("off", online = false),
			device("silent", reachable = false),
			device("hidden")
		)
		val routes = hubRoutes(devices, myDeviceId = "me", activeDeviceId = null, hiddenIds = setOf("hidden"))
		assertEquals(listOf("desk"), ids(routes))
		assertEquals(40, routes.single().volume)
	}

	@Test
	fun thePlayingDeviceIsListedFirstEvenWhenHiddenOrUnreachable() {
		val devices = listOf(device("a"), device("tv", isActive = true, reachable = false))
		val routes = hubRoutes(devices, "me", activeDeviceId = "tv", hiddenIds = setOf("tv"))
		assertEquals(listOf("tv", "a"), ids(routes))
	}

	@Test
	fun aChromecastIsRefusedOnlyWhileThePreviewCannotReachIt() {
		val preview = "${PreviewManager.EXT_PREFIX}yt:abc"
		assertTrue(castRefused("chromecast", listOf("song1", preview), previewCastable = false))
		assertFalse(castRefused("chromecast", listOf("song1", preview), previewCastable = true))
		assertFalse(castRefused("chromecast", listOf("song1"), previewCastable = false))
		assertFalse(castRefused("desktop", listOf(preview), previewCastable = false))
	}

	@Test
	fun theSessionNamesTheOtherDeviceThatPlays() {
		assertEquals("desk", routedDeviceId(true, "desk", "me", null, nowMs = 0))
		assertNull(routedDeviceId(false, "desk", "me", null, nowMs = 0))
		assertNull(routedDeviceId(true, "me", "me", null, nowMs = 0))
		assertNull(routedDeviceId(true, null, "me", null, nowMs = 0))
	}

	@Test
	fun aSwitcherTransferHoldsItsTargetUntilTheHubAnswersOrTheWaitEnds() {
		val pending = PendingRoute("tv", untilMs = 10_000)
		// Asked, not yet confirmed: the phone still plays.
		assertEquals("tv", routedDeviceId(false, "me", "me", pending, nowMs = 500))
		// Confirmed: the hub's own answer names it.
		assertEquals("tv", routedDeviceId(true, "tv", "me", pending, nowMs = 600))
		// Never confirmed: given up.
		assertNull(routedDeviceId(false, "me", "me", pending, nowMs = 10_000))
		// Moved on to a third device meanwhile: the hub's answer wins once the wait is over.
		assertEquals("desk", routedDeviceId(true, "desk", "me", pending, nowMs = 10_001))
	}

	@Test
	fun takenBackToThePhoneTheOldDeviceIsNotNamedAgainWhileTheHubCatchesUp() {
		val released = PendingRoute("desk", untilMs = 10_000)
		assertNull(routedDeviceId(true, "desk", "me", null, nowMs = 100, released = released))
		// Another device took over meanwhile: that one is named.
		assertEquals("tv", routedDeviceId(true, "tv", "me", null, nowMs = 100, released = released))
		// The transfer back never happened: after the wait the playing device is named again.
		assertEquals("desk", routedDeviceId(true, "desk", "me", null, nowMs = 10_000, released = released))
	}
}
