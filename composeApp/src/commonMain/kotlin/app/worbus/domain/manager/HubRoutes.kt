package app.worbus.domain.manager

/*
 * I-014 (the owner, 2026-12-17): the hub's devices as system media routes, so the shade's output chip
 * names the device that plays and its switcher can move playback. The Android half is
 * `HubRouteProviderService`; what is published, and which device the routing session names, is
 * decided here so that it can be tested without a phone.
 */

/** One hub device as Android's output switcher lists it. [id] is the hub's device id. */
data class HubRoute(
	val id: String,
	val name: String,
	/** What the device said it is in `hello`, for the route's type (`DeviceRows.kt`). */
	val kind: String?,
	val platform: String,
	val volume: Int
)

/**
 * The routes to publish: what the in-app picker lists for a transfer (online, reachable, not hidden by
 * the user), in the picker's order, never this phone (Android lists the phone itself as its own route).
 * The playing device is always listed, whatever else is true of it, because the routing session names it
 * and the switcher marks it from this list. A Chromecast the queue cannot be sent to is listed and
 * refused when picked ([castRefused]), as the picker shows it and says why.
 */
fun hubRoutes(
	devices: List<HubDevice>,
	myDeviceId: String?,
	activeDeviceId: String?,
	hiddenIds: Set<String>
): List<HubRoute> =
	pickerOrder(devices, myDeviceId)
		.filter { device ->
			device.id != myDeviceId &&
				(device.id == activeDeviceId || (device.transferable && device.id !in hiddenIds))
		}
		.map { HubRoute(it.id, it.name, it.kind, it.platform, it.volume) }

/**
 * The picker's preview rule (`DevicePickerSheet`): a Chromecast fetches the stream itself, so a queue
 * holding a preview can go to one only while the hub mints public preview URLs.
 */
fun castRefused(platform: String, queueIds: List<String>, previewCastable: Boolean): Boolean =
	platform == "chromecast" && !previewCastable && queueIds.any { PreviewManager.isPreviewId(it) }

/** A transfer the switcher asked for, which the hub has not confirmed yet. */
data class PendingRoute(val deviceId: String, val untilMs: Long)

/** How long a switcher's transfer is waited for before the session is given up. */
const val PENDING_ROUTE_MS = 10_000L

/**
 * The device the routing session should name right now, or null for no session.
 *
 * Another device playing (the hub's `isRemoteActive`) names it. A transfer the switcher asked for
 * names its target until the hub confirms it or [PendingRoute.untilMs] passes: without that, the
 * session would be released in the moment between the request and the hub's answer, and the chip
 * would flick back to "This phone". [released] is the opposite: the switcher took playback back to
 * this phone (or its headphones), so the device that was playing is not named again while the hub
 * catches up, or the session would come straight back.
 */
fun routedDeviceId(
	isRemoteActive: Boolean,
	activeDeviceId: String?,
	myDeviceId: String?,
	pending: PendingRoute?,
	nowMs: Long,
	released: PendingRoute? = null
): String? {
	if (pending != null && nowMs < pending.untilMs && pending.deviceId != activeDeviceId) return pending.deviceId
	val playing = activeDeviceId?.takeIf { isRemoteActive && it != myDeviceId } ?: return null
	if (released != null && nowMs < released.untilMs && released.deviceId == playing) return null
	return playing
}
