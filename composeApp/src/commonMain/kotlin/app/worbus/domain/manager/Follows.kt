package app.worbus.domain.manager

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/*
 * Discovery stage 3, follow an artist (I-007; PROTOCOL §15 "Follows"). `GET /lb/follows` answers the caller's
 * own follows and what lb-bot's watcher recorded for them; `POST /lb/follows` and `/lb/follows/remove` answer
 * the same body plus `ok`. Never cached here or on disk: the answer is the caller's own (LbBotManager drops it
 * on an account switch). These types only read what lb-bot says; the rules about a Fresh row are FollowRules.kt.
 */

/** A recorded release's state. Missing or unknown reads [OUT] ([followReleaseStateOf]). */
enum class FollowReleaseState { UPCOMING, OUT, WAITING, ADDED, REMOVED, OWNED }

fun followReleaseStateOf(raw: String): FollowReleaseState = when (raw) {
	"upcoming" -> FollowReleaseState.UPCOMING
	"waiting" -> FollowReleaseState.WAITING
	"added" -> FollowReleaseState.ADDED
	"removed" -> FollowReleaseState.REMOVED
	"owned" -> FollowReleaseState.OWNED
	else -> FollowReleaseState.OUT
}

/** What turning adding on would do for this caller now. Absent or unknown reads [ADD]. */
enum class FollowAutoMeans { ADD, ASK, LIST }

fun followAutoMeansOf(raw: String): FollowAutoMeans = when (raw) {
	"ask" -> FollowAutoMeans.ASK
	"list" -> FollowAutoMeans.LIST
	else -> FollowAutoMeans.ADD
}

/** lb-bot's type words, in the sheet's order ("Albums", "EPs", "Singles"). */
val FOLLOW_TYPES = listOf("Album", "EP", "Single")

/** The types a new follow gets (lb-bot's default). */
val FOLLOW_DEFAULT_TYPES = listOf("Album", "EP")

/** lb-bot keeps at most this many characters of a follow's name. */
const val FOLLOW_NAME_MAX = 200

/** A follow's newest recorded release (`last`), in any state; no note. */
@Serializable
data class LbFollowLast(
	val rgid: String = "",
	val title: String = "",
	val releaseDate: String = "",
	val type: String = "",
	val state: String = ""
) {
	val releaseState: FollowReleaseState get() = followReleaseStateOf(state)
}

@Serializable
data class LbFollow(
	val mbid: String = "",
	val name: String = "",
	val types: List<String> = FOLLOW_DEFAULT_TYPES,
	val auto: Boolean = false,
	val followedAt: Double = 0.0,
	/** The Navidrome artist id for [mbid], "" when the library has none. */
	val artistId: String = "",
	val last: LbFollowLast? = null
)

/** One release the watcher recorded for one of the caller's follows. */
@Serializable
data class LbFollowRelease(
	val rgid: String = "",
	val artistMbid: String = "",
	val title: String = "",
	val artist: String = "",
	val releaseDate: String = "",
	val type: String = "",
	val coverUrl: String = "",
	val state: String = "",
	/** One of lb-bot's fixed sentences; shown for `waiting` and `owned` only (contract change). */
	val note: String = ""
) {
	val releaseState: FollowReleaseState get() = followReleaseStateOf(state)
}

/** `GET /lb/follows`'s body; a write's answer is the same plus `ok` and `followed` / `removed`. */
@Serializable
data class LbFollows(
	val follows: List<LbFollow> = emptyList(),
	val releases: List<LbFollowRelease> = emptyList(),
	val max: Int = 500,
	/** The end of the last pass that read a fresh feed (seconds); null before the first since lb-bot started. */
	val checkedAt: Double? = null,
	val lastError: String = "",
	/** When the last failed pass happened (seconds); null when [lastError] is "". */
	val lastErrorAt: Double? = null,
	/** The server-wide stop (`followsAutoAdd`); absent reads on. */
	val autoAddOn: Boolean = true,
	@SerialName("autoMeans") val autoMeans: String = "",
	val intervalSeconds: Int = 86400,
	val ok: Boolean = false,
	val followed: String = "",
	val removed: Boolean = false
) {
	val autoMeansOf: FollowAutoMeans get() = followAutoMeansOf(autoMeans)
}

/** One write's body: only the keys given are sent ([lbWireJson] leaves a null out). */
@Serializable
data class LbFollowRequest(
	val mbid: String,
	val name: String? = null,
	val types: List<String>? = null,
	val auto: Boolean? = null
)

@Serializable
data class LbFollowRemoveRequest(val mbid: String)

/** Follow with lb-bot's defaults (types Album and EP, adding off). */
fun followRequest(mbid: String, name: String): LbFollowRequest =
	LbFollowRequest(mbid = mbid, name = name.take(FOLLOW_NAME_MAX).ifBlank { null })

/** Change only the keys given. */
fun updateFollowRequest(mbid: String, types: List<String>? = null, auto: Boolean? = null): LbFollowRequest =
	LbFollowRequest(mbid = mbid, types = types, auto = auto)

/** What one read of the follows came to. */
sealed interface FollowsRead {
	data class Answer(val follows: LbFollows) : FollowsRead

	/** An lb-bot or a hub without the routes (a code-less 404, a 405): no control until the next advert. */
	data object Older : FollowsRead

	/** No answer this time (busy, unreachable, a refusal): the last answer stays. */
	data object Unavailable : FollowsRead
}

fun followsReadOf(result: LbBotManager.LbResult<LbFollows>): FollowsRead = when (result) {
	is LbBotManager.LbResult.Ok -> FollowsRead.Answer(result.value)
	is LbBotManager.LbResult.Failed ->
		if (result.error == LbBotManager.LbError.RouteUnknown) FollowsRead.Older else FollowsRead.Unavailable
}

/** What a follow write came to (like [WishlistWrite]). */
sealed interface FollowWrite {
	data class Done(val follows: LbFollows) : FollowWrite

	/** lb-bot said no, with its code and sentence (`follows_limit`, `bad_types`, `nameless`, …). */
	data class Refused(val status: Int, val code: String, val message: String) : FollowWrite

	/** No answer, or an older server ([LbBotManager.LbError.RouteUnknown]), or a refusal about who asks. */
	data class Failed(val error: LbBotManager.LbError) : FollowWrite
}

fun followWriteOf(result: LbBotManager.LbResult<LbFollows>): FollowWrite = when (result) {
	is LbBotManager.LbResult.Ok -> FollowWrite.Done(result.value)
	is LbBotManager.LbResult.Failed -> when (val e = result.error) {
		is LbBotManager.LbError.Rejected -> FollowWrite.Refused(e.status, e.code, e.message)
		else -> FollowWrite.Failed(e)
	}
}

/**
 * The follow routes' own reading of a failure, before the general one: a 405 (lb-bot's GET-only catch-all) or a
 * 404 with no `code` is a server without the routes; a 404 WITH a code is lb-bot's own refusal (kept, not read as
 * "older"). Null for everything else, which goes the general way (502/504 busy, 4xx rejected with its code).
 */
fun followFailureOf(status: Int, raw: String): LbBotManager.LbError? {
	if (status == 405) return LbBotManager.LbError.RouteUnknown
	if (status != 404) return null
	val rejected = lbFailureOf(400, raw) as? LbBotManager.LbError.Rejected
	return if (rejected == null || rejected.code.isBlank()) LbBotManager.LbError.RouteUnknown else null
}

/** [followFailureOf]'s 404 with a code, as lb-bot's refusal. */
internal fun followCodedNotFound(raw: String): LbBotManager.LbError.Rejected? =
	(lbFailureOf(400, raw) as? LbBotManager.LbError.Rejected)?.takeIf { it.code.isNotBlank() }?.copy(status = 404)

/** The follows routes' path on the hub. */
const val ROUTE_FOLLOWS_PATH = "/lb/follows"

/** A 2xx body read as the follows answer; null when it is not one (no `follows` list at all). */
fun followsAnswerOf(text: String): LbFollows? = try {
	val element = lbWireJson.parseToJsonElement(text)
	if (element is kotlinx.serialization.json.JsonObject && "follows" in element) {
		lbWireJson.decodeFromJsonElement(LbFollows.serializer(), element)
	} else null
} catch (e: Exception) {
	null
}
