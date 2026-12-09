package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals

class NetworkFoldTest {
	private val wifi = NetworkCaps(1, validated = true, cellular = false)
	private val cell = NetworkCaps(2, validated = true, cellular = true)

	@Test
	fun cellularLostAfterWifiTookOverStaysOnline() {
		val f = NetworkFold()
		f.caps(cell)
		f.caps(wifi)
		assertEquals(NetworkState(true, false), f.lost(cell.id))
	}

	@Test
	fun wifiLostAfterCellularTookOverStaysOnlineOnCellular() {
		val f = NetworkFold()
		f.caps(wifi)
		f.caps(cell)
		assertEquals(NetworkState(true, true), f.lost(wifi.id))
	}

	@Test
	fun losingTheOnlyNetworkReadsOffline() {
		val f = NetworkFold()
		f.caps(wifi)
		assertEquals(NetworkState(false, false), f.lost(wifi.id))
	}

	@Test
	fun staleLostChangesNothing() {
		val f = NetworkFold()
		f.caps(cell)
		f.caps(wifi)
		f.lost(cell.id)
		assertEquals(NetworkState(true, false), f.lost(cell.id))
	}
}
