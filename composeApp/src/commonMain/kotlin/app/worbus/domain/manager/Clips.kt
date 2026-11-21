package app.worbus.domain.manager

import app.worbus.domain.manager.LbBotManager.LbError
import app.worbus.domain.manager.LbBotManager.LbResult
import kotlinx.serialization.Serializable
import kotlin.math.roundToLong

/*
 * Clips, stage B (design §4, PROTOCOL §19): a 30-second clip of a track the library lacks, played on
 * this device outside the queue. Stage A's two routes, through the hub:
 *
 * - `GET /lb/clip?artist&title&album&durationMs`: `{found, id, title, artist, album, seconds, mime,
 *   source}` or `{found: false}`; 400 without artist or title; 502 when Deezer did not answer. A 404
 *   is an lb-bot without the route: no clips on this server for the rest of the session.
 * - `GET /lb/clip/audio?id`: 200 `audio/mpeg` (about half a megabyte), 404 `{"error": "no clip"}`, 502.
 *
 * Every decision about those answers is here, pure (`ClipsTest`); Worbus for desktop's
 * `clip-logic.ts` and `clip-audio-read.ts` are the twins, kept in step by hand.
 */

/** The hub's advert names for the two routes. */
const val CLIP_FIND_ROUTE = "GET /lb/clip"
const val CLIP_AUDIO_ROUTE = "GET /lb/clip/audio"

/** A clip is about half a megabyte (30 s at 128 kbps); anything over this is not one. lb-bot's own cap. */
const val CLIP_MAX_BYTES = 2 * 1024 * 1024

/** Either clip route's own timeout: the hub gives lb-bot 20 s, and this side gives up just after it. */
const val CLIP_TIMEOUT_MS = 22_000L

/** The `code` of an audio answer that arrived but cannot be played (cut short, too large). */
const val CLIP_UNPLAYABLE = "clip_unplayable"

/** `GET /lb/clip`'s answer. `found: false` leaves every other field empty; `id` (`dz:<digits>`) is all
 *  the audio route takes, and the clip's own address never leaves lb-bot. `seconds` is the clip's length. */
@Serializable
data class LbClip(
	val found: Boolean = false,
	val id: String = "",
	val title: String = "",
	val artist: String = "",
	val album: String = "",
	val seconds: Double = 0.0,
	val mime: String = "",
	val source: String = ""
)

/** A clip's bytes, held in memory by the album page's clip player and dropped with it. */
class ClipAudio(val bytes: ByteArray, val mime: String)

/** What a row says after a tap. [FAILED] is a clip that arrived but cannot be played. */
enum class ClipOutcome { PLAY, NONE, COULD_NOT_CHECK, FAILED, NO_CLIPS_HERE }

/** An audio answer that arrived but cannot be played, as an [LbError] with lb-bot's shape. */
fun clipUnplayable(why: String): LbError = LbError.Rejected(200, why, CLIP_UNPLAYABLE)

/** The find's answer alone: null when it found a clip and its audio is the next ask. */
fun clipFindOutcome(find: LbResult<LbClip>): ClipOutcome? = when (find) {
	is LbResult.Ok -> if (find.value.found && find.value.id.isNotBlank()) null else ClipOutcome.NONE
	is LbResult.Failed -> when (val error = find.error) {
		LbError.RouteUnknown -> ClipOutcome.NO_CLIPS_HERE
		// A find without artist or title: lb-bot will never find one, asking again does not help.
		is LbError.Rejected -> if (error.status == 400) ClipOutcome.NONE else ClipOutcome.COULD_NOT_CHECK
		else -> ClipOutcome.COULD_NOT_CHECK
	}
}

/** Both answers. [audio] is null when it was not asked for (or has not answered). */
fun clipOutcome(find: LbResult<LbClip>, audio: LbResult<ClipAudio>?): ClipOutcome {
	clipFindOutcome(find)?.let { return it }
	return when (audio) {
		null -> ClipOutcome.COULD_NOT_CHECK
		// The desktop's R3: a 200 with nothing in it is the server not delivering; the tap is the retry.
		is LbResult.Ok -> if (audio.value.bytes.isNotEmpty()) ClipOutcome.PLAY else ClipOutcome.COULD_NOT_CHECK
		is LbResult.Failed -> when (val error = audio.error) {
			LbError.RouteUnknown -> ClipOutcome.NONE
			is LbError.Rejected -> when {
				error.code == CLIP_UNPLAYABLE -> ClipOutcome.FAILED
				error.status == 400 || error.status == 404 -> ClipOutcome.NONE
				else -> ClipOutcome.COULD_NOT_CHECK
			}
			else -> ClipOutcome.COULD_NOT_CHECK
		}
	}
}

/**
 * Whether a row's control is a clip: never where the full-length preview is (it wins), only when the
 * hub announces both clip routes, and not after a find answered 404 in this session.
 */
fun clipOffered(fullPreview: Boolean, findRoute: Boolean, audioRoute: Boolean, noClipsHere: Boolean): Boolean =
	!fullPreview && findRoute && audioRoute && !noClipsHere

/**
 * The hub NAMES both routes (design §4.2 MEANING). Unlike [LbBotManager.advertisesRoute], an empty advert
 * is not "an older hub, assume yes": clips are newer than every hub that does not advertise, and the
 * control would only 404. A hub with its lb-bot proxy off offers none.
 */
fun clipRoutesAnnounced(routes: List<String>, proxyOff: Boolean): Boolean =
	!proxyOff && CLIP_FIND_ROUTE in routes && CLIP_AUDIO_ROUTE in routes

/** The track's MusicBrainz length (seconds, lb-bot's tracklist) as the find's `durationMs`; null when none. */
fun durationMsOf(seconds: Double?): Long? =
	seconds?.takeIf { it.isFinite() && it > 0 }?.let { (it * 1000).roundToLong() }

/**
 * The query of a clip find (`GET /lb/clip`). Today's four are always sent (`durationMs` empty when the length
 * is not known); each identity field is added only when it has a value (a non-blank MBID, a positive disc or
 * position), and disc and position only beside at least one MBID, so a find with none is exactly the request an
 * older app made.
 */
fun clipFindParams(
	artist: String,
	title: String,
	album: String,
	durationMs: Long?,
	rgid: String = "",
	release: String = "",
	recording: String = "",
	disc: Int = 0,
	position: Int = 0
): List<Pair<String, String>> = buildList {
	add("artist" to artist)
	add("title" to title)
	add("album" to album)
	add("durationMs" to (durationMs?.toString() ?: ""))
	if (rgid.isNotBlank()) add("rgid" to rgid)
	if (release.isNotBlank()) add("release" to release)
	if (recording.isNotBlank()) add("recording" to recording)
	// Ruling D-1 (the desktop's, shared): the place is a tiebreak inside an identity, so it goes only beside one.
	if (rgid.isNotBlank() || release.isNotBlank() || recording.isNotBlank()) {
		if (disc > 0) add("disc" to disc.toString())
		if (position > 0) add("position" to position.toString())
	}
}

/** How a clip's body read ended: whole, broken off by an error, or stalled until the timeout. */
enum class ClipBodyEnd { COMPLETE, BROKE_OFF, STALLED }

/** What a 2xx audio body was. */
enum class ClipBody { WHOLE, TOO_LARGE, TRUNCATED, STALLED, EMPTY }

/**
 * A 2xx audio body: over [CLIP_MAX_BYTES] declared or read is too large; short of its Content-Length, or
 * broken off while read, arrived in part (the desktop's Ruling 8); a stall until the request's timeout is
 * the server not answering (the desktop's Q3), so "Couldn't check" and the tap is the retry; nothing at
 * all is empty.
 */
fun clipBodyRead(declaredLength: Long?, received: Long, end: ClipBodyEnd): ClipBody {
	val declared = declaredLength?.takeIf { it > 0 }
	if ((declared ?: 0) > CLIP_MAX_BYTES || received > CLIP_MAX_BYTES) return ClipBody.TOO_LARGE
	return when (end) {
		ClipBodyEnd.STALLED -> ClipBody.STALLED
		ClipBodyEnd.BROKE_OFF -> ClipBody.TRUNCATED
		ClipBodyEnd.COMPLETE -> when {
			declared != null && received < declared -> ClipBody.TRUNCATED
			received == 0L -> ClipBody.EMPTY
			else -> ClipBody.WHOLE
		}
	}
}

/**
 * Whether a 2xx clip answer's `Content-Type` can be a clip: an `audio/` type, or none at all (lb-bot always says
 * `audio/mpeg`; a proxy that drops the header is not a reason to refuse). JSON or an HTML error page served
 * with a 200 is not a clip (Ruling 20 R3): it is refused at the fetch, before the main player is paused.
 */
fun clipTypeIsAudio(contentType: String): Boolean {
	val type = contentType.substringBefore(';').trim().lowercase()
	return type.isEmpty() || type.startsWith("audio/")
}

/** [clipBodyRead]'s verdict as the audio route's answer. [contentType] is the response's header. */
fun clipAudioOf(body: ClipBody, bytes: ByteArray, contentType: String): LbResult<ClipAudio> = when (body) {
	ClipBody.WHOLE ->
		if (!clipTypeIsAudio(contentType)) LbResult.Failed(clipUnplayable("not audio: ${contentType.substringBefore(';').trim()}"))
		else LbResult.Ok(ClipAudio(bytes, contentType.substringBefore(';').trim().ifBlank { "audio/mpeg" }))
	ClipBody.TOO_LARGE -> LbResult.Failed(clipUnplayable("too large"))
	ClipBody.TRUNCATED -> LbResult.Failed(clipUnplayable("cut short"))
	ClipBody.STALLED -> LbResult.Failed(LbError.Unreachable("clip body stalled"))
	ClipBody.EMPTY -> LbResult.Failed(LbError.Unreachable("clip body empty"))
}

/**
 * A clip whose decoded length is under 80 % of the find's `seconds` (lb-bot says 30) arrived in part: a
 * truncated MP3 plays its first second and ends cleanly. An unknown length, or a find without `seconds`,
 * is not judged. (The desktop's `clipTooShort`, Ruling 8 there.)
 */
fun clipTooShort(loadedMs: Long?, findSeconds: Double): Boolean =
	findSeconds > 0 && loadedMs != null && loadedMs > 0 && loadedMs < 0.8 * findSeconds * 1000
