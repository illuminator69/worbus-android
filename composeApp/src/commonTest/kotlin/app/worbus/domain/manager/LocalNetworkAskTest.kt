package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals

/** B-526: the first screen asks for the local-network permission once per process, not on every recreation. */
class LocalNetworkAskTest {
	@Test
	fun theFirstScreenAsksOnceWhereTheSystemHasThePermission() {
		assertEquals(true, shouldAskLocalNetwork(sdk = 37, granted = false, askedThisProcess = false))
		// "Don't allow", then a rotation: the activity and its first screen are made again, the process is not.
		assertEquals(false, shouldAskLocalNetwork(sdk = 37, granted = false, askedThisProcess = true))
	}

	@Test
	fun nothingIsAskedWhenGrantedOrWhereTheSystemHasNone() {
		assertEquals(false, shouldAskLocalNetwork(sdk = 37, granted = true, askedThisProcess = false))
		assertEquals(false, shouldAskLocalNetwork(sdk = 36, granted = false, askedThisProcess = false))
		assertEquals(false, shouldAskLocalNetwork(sdk = 0, granted = false, askedThisProcess = false))
	}
}
