package app.worbus.domain.manager

/*
 * Follow an artist (I-007): "followed" is this app's mark on a Fresh row, never a Fresh field (contract Ruling 2).
 * A row is followed when ANY of its credited artists is one the caller follows, so a collaboration shows under
 * "Artists you follow" (Ruling 6: lb-bot adds it by itself only when the followed artist is credited first).
 * Worbus for desktop's `renderer/features/lbbot/utils/follows.ts` is the twin.
 */

/** The followed MusicBrainz ids, lower-cased; empty for no answer. */
fun followedMbids(follows: LbFollows?): Set<String> =
	follows?.follows.orEmpty().mapNotNull { it.mbid.trim().lowercase().ifBlank { null } }.toSet()

/** Whether a Fresh row is by an artist the caller follows. */
fun isFollowed(row: LbFreshRelease, followed: Set<String>): Boolean =
	followed.isNotEmpty() && row.artistMbids.any { it.trim().lowercase() in followed }

/** Whether the caller follows [mbid]. */
fun isFollowing(mbid: String, followed: Set<String>): Boolean =
	mbid.isNotBlank() && mbid.trim().lowercase() in followed

/**
 * The follows are being read and none has answered: the hub names the routes, no answer is held and the last read
 * did not fail. A stored Following scope waits (no other scope's rows first), and the Follow control holds its
 * place. Not pending once a read failed with no earlier answer: then there is no control and the scope falls back.
 */
fun followsPendingOf(announced: Boolean, answer: LbFollows?, readFailed: Boolean): Boolean =
	announced && answer == null && !readFailed

const val ROUTE_FOLLOWS_GET = "GET /lb/follows"
const val ROUTE_FOLLOWS_SET = "POST /lb/follows"
const val ROUTE_FOLLOWS_REMOVE = "POST /lb/follows/remove"

/**
 * The hub NAMES all three follow routes and none answered as missing since the last advert. Strict, like
 * [clipRoutesAnnounced]: an empty advert is not "capable", since follows are newer than every hub that does
 * not advertise and the control would only 404. A hub with its lb-bot proxy off offers none.
 */
fun followRoutesAnnounced(routes: List<String>, proxyOff: Boolean, missing: Boolean): Boolean =
	!proxyOff && !missing &&
		ROUTE_FOLLOWS_GET in routes && ROUTE_FOLLOWS_SET in routes && ROUTE_FOLLOWS_REMOVE in routes
