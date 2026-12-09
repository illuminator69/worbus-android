package app.worbus.domain.manager

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Network
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import app.worbus.domain.models.settings.OfflineMode
import android.net.ConnectivityManager as AndroidConnectivityManager

private fun NetworkCapabilities.toNetworkCaps(network: Network?) = NetworkCaps(
	id = network?.hashCode() ?: -1,
	validated = hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
		&& hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
	cellular = hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
		|| !hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
)

@SuppressLint("MissingPermission")
@OptIn(ExperimentalCoroutinesApi::class)
actual class ConnectivityManager(
	private val context: Context,
	private val preferenceManager: PreferenceManager,
	/** Q-165: online is the network AND a Navidrome that answers. */
	private val reachability: ServerReachability
) {
	private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
	private val dispatcher = Dispatchers.IO
	private val started = SharingStarted.WhileSubscribed(5000)
	private val connectivityManager =
		context.getSystemService(Context.CONNECTIVITY_SERVICE) as AndroidConnectivityManager

	private val networkStatus = callbackFlow {
		val fold = NetworkFold()
		// N-1: the initial read goes through the fold BEFORE the callback is registered, so a newer answer
		// from the callback always wins over it.
		val active = connectivityManager.activeNetwork
		trySend(
			connectivityManager
				.getNetworkCapabilities(active)
				?.let { fold.caps(it.toNetworkCaps(active)) }
				?: NetworkState()
		)
		// B-575: the DEFAULT network's callback (API 24+, our minSdk). An INTERNET request reports every
		// network, so the old one's onLost used to mark the phone offline while it was online on the new one.
		val callback = object : AndroidConnectivityManager.NetworkCallback() {
			override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
				super.onCapabilitiesChanged(network, caps)
				trySend(fold.caps(caps.toNetworkCaps(network)))
			}

			override fun onLost(network: Network) {
				super.onLost(network)
				trySend(fold.lost(network.hashCode()))
			}
		}

		connectivityManager.registerDefaultNetworkCallback(callback)

		awaitClose { connectivityManager.unregisterNetworkCallback(callback) }
	}
		.flowOn(dispatcher)
		.conflate()
		.stateIn(scope, started, NetworkState())

	/**
	 * B-580: the network as it is now, read directly, for a caller with no collector (the service started
	 * by a media button): the flows below are `WhileSubscribed` and hold only their initial guess until
	 * someone collects. No active network reads as offline.
	 */
	internal fun currentStatus(): NetworkState {
		val active = connectivityManager.activeNetwork
		val c = connectivityManager.getNetworkCapabilities(active)?.toNetworkCaps(active) ?: return NetworkState()
		return NetworkState(c.validated, c.cellular)
	}

	actual val isCellular = networkStatus
		.map { it.isCellular }
		.distinctUntilChanged()
		.flowOn(dispatcher)
		.stateIn(scope, started, false)

	actual val isOnline = combine(
		networkStatus.onEach { reachability.networkChanged() },
		reachability.reachable
	) { status, serverAnswers -> onlineFor(preferenceManager.offlineMode, status.isOnline, status.isCellular, serverAnswers) }
		.distinctUntilChanged()
		.flowOn(dispatcher)
		.stateIn(scope, started, true)

	actual val isCharging = callbackFlow {
		fun readCharging(intent: Intent?): Boolean {
			val status = intent?.getIntExtra(android.os.BatteryManager.EXTRA_STATUS, -1) ?: -1
			return status == android.os.BatteryManager.BATTERY_STATUS_CHARGING ||
				status == android.os.BatteryManager.BATTERY_STATUS_FULL
		}

		val receiver = object : BroadcastReceiver() {
			override fun onReceive(ctx: Context?, intent: Intent?) {
				trySend(readCharging(intent))
			}
		}

		// Sticky battery-changed broadcast: registering with it as the filter returns the current
		// battery Intent immediately, so we get the initial state without a separate poll.
		val sticky = context.registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
		trySend(readCharging(sticky))

		awaitClose { runCatching { context.unregisterReceiver(receiver) } }
	}
		.distinctUntilChanged()
		.flowOn(dispatcher)
		.stateIn(scope, started, false)
}
