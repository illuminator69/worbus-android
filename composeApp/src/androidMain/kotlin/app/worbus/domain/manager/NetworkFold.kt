package app.worbus.domain.manager

/** What the online flag knows about one network: plain values, so a JVM test needs no NetworkCapabilities. */
internal data class NetworkCaps(val id: Int, val validated: Boolean, val cellular: Boolean)

internal data class NetworkState(val isOnline: Boolean = false, val isCellular: Boolean = false)

/**
 * B-575: a reducer keyed by network. The callback it feeds is the DEFAULT network's, but a
 * handover still delivers the old network's `lost` after the new one's caps; that stale `lost`
 * must not clear the status of the network now in use.
 */
internal class NetworkFold {
	var state = NetworkState()
		private set
	private var current: Int? = null

	fun caps(c: NetworkCaps): NetworkState {
		current = c.id
		state = NetworkState(c.validated, c.cellular)
		return state
	}

	fun lost(id: Int): NetworkState {
		if (id == current) {
			current = null
			state = NetworkState()
		}
		return state
	}
}
