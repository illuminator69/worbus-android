package app.worbus.shared

import android.content.Context
import android.media.MediaRoute2Info
import android.media.MediaRoute2ProviderService
import android.media.MediaRouter2
import android.media.RouteDiscoveryPreference
import android.media.RoutingSessionInfo
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.annotation.RequiresApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import app.worbus.domain.manager.HubManager
import app.worbus.domain.manager.HubRoute
import app.worbus.domain.manager.PENDING_ROUTE_MS
import app.worbus.domain.manager.PendingRoute
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.manager.PreviewManager
import app.worbus.domain.manager.castRefused
import app.worbus.domain.manager.hubRoutes
import app.worbus.domain.manager.routedDeviceId
import app.worbus.util.Logger

/*
 * I-014 (the owner, 2026-12-17: "the device picker in the android media notification player needs to be
 * wired and show the actual device that's playing"). The hub's devices are published as system media
 * routes, the way the Cast provider in Play services publishes a speaker:
 *
 * - The shade's switcher (the chip on the media controls) lists them beside the phone and its headphones.
 *   Picking one is a hub transfer; picking the phone or headphones while another device plays is "Play here".
 * - While another device plays, a routing session names it, and `RemoteSessionPlayer` declares the media
 *   session remote with that session's id (`DeviceInfo.routingControllerId`). SystemUI matches the two
 *   (`MediaRouter2Manager.getRoutingSessionForMediaController`: the media session's volume control id
 *   against the routing session's original id, from the same package) and the chip names the device.
 * - Because the remote media session now has a real route behind it, the volume buttons get Android's own
 *   cast slider, with the phone's under it, as when casting. Before this the session was remote with no
 *   route, the owner's phone drew no slider, and B-119 handed the buttons back to the phone outside the app.
 *
 * Read from AOSP main (MediaRoute2ProviderService, MediaRouter2Manager, SystemUI's MediaDeviceManager,
 * MediaSessionRecord) and media3 1.11's MediaSessionLegacyStub, 2026-12-17.
 */

/** The one feature the provider publishes and the app asks for: nothing else lists these routes. */
const val HUB_ROUTE_FEATURE = "app.worbus.feature.HUB_DEVICE"

/**
 * The routing session the provider has published, if any: its id is what `RemoteSessionPlayer` hands
 * media3 as the routing controller id. A Koin single, so the service and the player share it in-process.
 */
class HubRouteSession {
	private val _id = MutableStateFlow<String?>(null)
	val id: StateFlow<String?> = _id.asStateFlow()

	internal fun set(id: String?) {
		_id.value = id
	}
}

/**
 * Asks the system for the hub's routes for as long as it is held. The system binds route providers only
 * while some app's discovery preference names their features, and SystemUI's switcher lists a provider's
 * routes for an app only when that app asked for those features. Held by `PlaybackService`, which exists
 * whenever there are media controls to tap.
 */
class HubRouteDiscovery private constructor(private val close: () -> Unit) : AutoCloseable {
	override fun close() = close.invoke()

	companion object {
		fun start(context: Context): HubRouteDiscovery? {
			if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
			return runCatching { register(context) }
				.onFailure { Logger.w(TAG, "route discovery not registered", it) }
				.getOrNull()
		}

		@RequiresApi(Build.VERSION_CODES.R)
		private fun register(context: Context): HubRouteDiscovery {
			val router = MediaRouter2.getInstance(context)
			val callback = object : MediaRouter2.RouteCallback() {}
			router.registerRouteCallback(
				context.mainExecutor,
				callback,
				RouteDiscoveryPreference.Builder(listOf(HUB_ROUTE_FEATURE), false).build()
			)
			return HubRouteDiscovery { router.unregisterRouteCallback(callback) }
		}
	}
}

private const val TAG = "HubRoutes"

/**
 * Bound by the system only (its binder answers no other uid). Every callback arrives on the main thread,
 * and so does every collector here, so the fields need no lock.
 */
@RequiresApi(Build.VERSION_CODES.R)
class HubRouteProviderService : MediaRoute2ProviderService(), KoinComponent {
	private val hubManager: HubManager by inject()
	private val preferenceManager: PreferenceManager by inject()
	private val previewManager: PreviewManager by inject()
	private val routeSession: HubRouteSession by inject()

	private val scope = MainScope()

	private var routes: List<HubRoute> = emptyList()
	private var sessionId: String? = null
	private var sessionDevice: String? = null
	private var lastSession: RoutingSessionInfo? = null
	private var lastRoutes: List<MediaRoute2Info>? = null
	private var pending: PendingRoute? = null
	private var released: PendingRoute? = null
	private var holdTimer: Job? = null
	private var sessionCount = 0

	override fun onCreate() {
		super.onCreate()
		scope.launch {
			combine(
				hubManager.devices,
				hubManager.myDeviceId,
				hubManager.activeDeviceId,
				hubManager.isRemoteActive,
				hubManager.volumePins
			) { _, _, _, _, _ -> }.collect { publish() }
		}
	}

	override fun onDestroy() {
		scope.cancel()
		// Unbound: the system has dropped what this provider published.
		sessionId = null
		sessionDevice = null
		routeSession.set(null)
		super.onDestroy()
	}

	private fun now() = SystemClock.elapsedRealtime()

	private fun hiddenIds(): Set<String> =
		preferenceManager.hubHiddenDeviceIds.split(",").filter { it.isNotBlank() }.toSet()

	private fun volumeOf(route: HubRoute): Int =
		(hubManager.pinnedVolume(route.id) ?: route.volume).coerceIn(0, 100)

	private fun routeInfo(route: HubRoute): MediaRoute2Info =
		MediaRoute2Info.Builder(route.id, route.name)
			.addFeature(HUB_ROUTE_FEATURE)
			.setDescription("Worbus")
			.setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
			.setVolumeMax(100)
			.setVolume(volumeOf(route))
			.setConnectionState(
				if (route.id == sessionDevice) MediaRoute2Info.CONNECTION_STATE_CONNECTED
				else MediaRoute2Info.CONNECTION_STATE_DISCONNECTED
			)
			.apply { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) setType(routeType(route)) }
			.build()

	@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
	private fun routeType(route: HubRoute): Int = when (route.kind) {
		"speaker" -> MediaRoute2Info.TYPE_REMOTE_SPEAKER
		"tv" -> MediaRoute2Info.TYPE_REMOTE_TV
		"group" -> MediaRoute2Info.TYPE_GROUP
		"computer" -> MediaRoute2Info.TYPE_REMOTE_COMPUTER
		"phone" -> MediaRoute2Info.TYPE_REMOTE_SMARTPHONE
		"tablet" -> MediaRoute2Info.TYPE_REMOTE_TABLET
		else -> if (route.platform == "chromecast") MediaRoute2Info.TYPE_REMOTE_SPEAKER else MediaRoute2Info.TYPE_UNKNOWN
	}

	private fun sessionInfo(id: String, deviceId: String): RoutingSessionInfo {
		val route = routes.firstOrNull { it.id == deviceId }
		return RoutingSessionInfo.Builder(id, packageName)
			.addSelectedRoute(deviceId)
			.apply { routes.filter { it.id != deviceId }.forEach { addTransferableRoute(it.id) } }
			.setName(route?.name ?: deviceId)
			.setVolumeHandling(MediaRoute2Info.PLAYBACK_VOLUME_VARIABLE)
			.setVolumeMax(100)
			.setVolume(route?.let(::volumeOf) ?: 0)
			.build()
	}

	/** Brings what the system holds in line with the hub: the route list, then the one session. */
	private fun publish() {
		val my = hubManager.myDeviceId.value
		val active = hubManager.activeDeviceId.value
		val remote = hubManager.isRemoteActive.value
		val nowMs = now()
		pending = pending?.takeIf { nowMs < it.untilMs && it.deviceId != active }
		released = released?.takeIf { nowMs < it.untilMs && it.deviceId == active }

		routes = hubRoutes(hubManager.devices.value, my, active, hiddenIds())
		val target = routedDeviceId(remote, active, my, pending, nowMs, released)
		sessionDevice = target

		val infos = routes.map(::routeInfo)
		if (infos != lastRoutes) {
			lastRoutes = infos
			notifyRoutes(infos)
		}

		val id = sessionId
		if (target == null) {
			if (id != null) {
				Logger.i(TAG, "session $id released (nothing else plays)")
				endSession(id)
			}
		} else if (id == null) {
			val newId = nextSessionId()
			startSession(newId, target, MediaRoute2ProviderService.REQUEST_ID_NONE)
		} else {
			val info = sessionInfo(id, target)
			if (info != lastSession) {
				lastSession = info
				notifySessionUpdated(info)
			}
		}
		armHoldTimer(nowMs)
	}

	/** Re-reads once a hold runs out, since nothing else may change by then. */
	private fun armHoldTimer(nowMs: Long) {
		val until = listOfNotNull(pending?.untilMs, released?.untilMs).minOrNull()
		holdTimer?.cancel()
		holdTimer = until?.let {
			scope.launch {
				delay((it - nowMs).coerceAtLeast(0) + 50)
				publish()
			}
		}
	}

	private fun nextSessionId(): String = "worbus-${++sessionCount}"

	private fun startSession(id: String, deviceId: String, requestId: Long) {
		sessionId = id
		sessionDevice = deviceId
		val info = sessionInfo(id, deviceId)
		lastSession = info
		notifySessionCreated(requestId, info)
		routeSession.set(id)
		Logger.i(TAG, "session $id names $deviceId (request $requestId)")
	}

	private fun endSession(id: String) {
		sessionId = null
		lastSession = null
		routeSession.set(null)
		notifySessionReleased(id)
	}

	/** The queue the transfer would carry: the session's while another device plays, else this phone's. */
	private fun queueIds(): List<String> =
		if (hubManager.isRemoteActive.value) hubManager.remoteSession.value.tracks.map { it.id }
		else runCatching { getKoin().get<MediaPlayerViewModel>().steadyState.value.queue.map { it.id } }
			.getOrDefault(emptyList())

	/** A transfer the switcher asked for, or a reason it cannot be one. */
	private fun refusal(routeId: String): Int? {
		val route = routes.firstOrNull { it.id == routeId } ?: return MediaRoute2ProviderService.REASON_ROUTE_NOT_AVAILABLE
		if (!hubManager.connected.value) return MediaRoute2ProviderService.REASON_NETWORK_ERROR
		if (castRefused(route.platform, queueIds(), previewManager.previewCastable)) return MediaRoute2ProviderService.REASON_REJECTED
		return null
	}

	private fun transferTo(routeId: String) {
		if (routeId != hubManager.activeDeviceId.value) {
			pending = PendingRoute(routeId, now() + PENDING_ROUTE_MS)
			hubManager.transfer(routeId)
		}
		released = null
	}

	override fun onCreateSession(requestId: Long, packageName: String, routeId: String, sessionHints: Bundle?) {
		refusal(routeId)?.let { reason ->
			Logger.i(TAG, "switcher asked for $routeId: refused ($reason)")
			notifyRequestFailed(requestId, reason)
			return
		}
		Logger.i(TAG, "switcher asked for $routeId")
		transferTo(routeId)
		// One session at a time: a second request replaces the first.
		sessionId?.let(::endSession)
		startSession(nextSessionId(), routeId, requestId)
		armHoldTimer(now())
	}

	override fun onTransferToRoute(requestId: Long, sessionId: String, routeId: String) {
		refusal(routeId)?.let { reason ->
			notifyRequestFailed(requestId, reason)
			return
		}
		Logger.i(TAG, "switcher moved $sessionId to $routeId")
		transferTo(routeId)
		publish()
	}

	/**
	 * The switcher took playback to this phone or its headphones (a transfer to a system route releases
	 * the remote session), so playback comes here, as the picker's "Play here".
	 */
	override fun onReleaseSession(requestId: Long, sessionId: String) {
		if (sessionId != this.sessionId) return
		val playing = hubManager.activeDeviceId.value
		val my = hubManager.myDeviceId.value
		Logger.i(TAG, "switcher released $sessionId (request $requestId); playing on $playing")
		endSession(sessionId)
		pending = null
		if (playing != null && my != null && playing != my && hubManager.isRemoteActive.value) {
			released = PendingRoute(playing, now() + PENDING_ROUTE_MS)
			hubManager.transfer(my)
		}
		armHoldTimer(now())
	}

	// One device plays at a time: no grouping.
	override fun onSelectRoute(requestId: Long, sessionId: String, routeId: String) =
		notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_INVALID_COMMAND)

	override fun onDeselectRoute(requestId: Long, sessionId: String, routeId: String) =
		notifyRequestFailed(requestId, MediaRoute2ProviderService.REASON_INVALID_COMMAND)

	override fun onSetRouteVolume(requestId: Long, routeId: String, volume: Int) {
		hubManager.actSetVolume(volume, routeId)
	}

	override fun onSetSessionVolume(requestId: Long, sessionId: String, volume: Int) {
		if (sessionId != this.sessionId) return
		hubManager.actSetVolume(volume, sessionDevice)
	}
}
