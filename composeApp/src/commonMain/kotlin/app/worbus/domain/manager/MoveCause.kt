package app.worbus.domain.manager

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.time.Clock

/**
 * Why the player is at the index it reports (PROTOCOL §5.3 `moveCause`, B-391, contract C3 of the
 * 2026-12-16 round). `wire` is the report's value.
 */
enum class MoveCause(val wire: String) {
	/** Next, previous, a row tapped, a media-session, notification or headset control. */
	User("user"),

	/** The track ended and the player moved on by itself. */
	End("end"),

	/** The player could not play the track and moved on by itself (or could not play it once there). */
	Error("error")
}

/**
 * Remembers WHY the playing index changed, so a report at that index can say so ("sticky per
 * index": every report at it carries the cause until the index changes). Two rules the hub's
 * station judging relies on (a broken file skipped at 0:00 is not a skip; a move the hub ordered
 * is not the device's to explain):
 *  - the last word before a change wins ([note]), except that
 *  - nothing overwrites [ordered] until the change has happened (or its window has run out): a
 *    `do:load` / `do:jump` goes through the same player calls a tap does, and media3 reports them
 *    as a SEEK, which would otherwise be noted as the user's.
 *
 * The window exists because a directive can ask for the index the player is already at: no change
 * follows, and the mark must not swallow the next real user move for good.
 */
class MoveCauseTracker(private val nowMs: () -> Long = { Clock.System.now().toEpochMilliseconds() }) {
	private var noted: MoveCause? = null
	private var notedAtMs = 0L
	private var movedAtMs = 0L
	private var orderedUntilMs = 0L
	private var boundIndex = -1
	private var bound: MoveCause? = null

	private fun orderedActive() = orderedUntilMs != 0L && nowMs() < orderedUntilMs

	/** The note still worth binding: a note no index change followed within [NOTE_TTL_MS] explains nothing. */
	private fun freshNote(): MoveCause? = noted?.takeIf { nowMs() - notedAtMs <= NOTE_TTL_MS }

	/** Say why the NEXT index change happens; the last word before the change wins, but see [ordered]. */
	fun note(cause: MoveCause) {
		if (orderedActive()) return
		noted = cause
		notedAtMs = nowMs()
	}

	/** [note], unless a cause was noted already: what the player's own transitions say is only a default. */
	fun noteIfNone(cause: MoveCause) {
		if (orderedActive() || freshNote() != null) return
		noted = cause
		notedAtMs = nowMs()
	}

	/** The hub ordered the next change (do:load, do:jump): it will carry no cause. */
	fun ordered() {
		noted = null
		orderedUntilMs = nowMs() + ORDERED_WINDOW_MS
	}

	/** The playing index changed: bind what was noted to it (nothing, for an ordered move) and forget the note. */
	fun moved(index: Int) {
		bound = if (orderedActive()) null else freshNote()
		boundIndex = index
		movedAtMs = nowMs()
		noted = null
		orderedUntilMs = 0L
	}

	/**
	 * The queue was replaced or edited and the player is now at [index]: no move to explain, and a mark set by
	 * [ordered] stays for the move its directive is still to make.
	 */
	fun queueReplaced(index: Int) {
		bound = null
		boundIndex = index
		noted = null
	}

	/**
	 * The player could not play the track at [index]. An arrival that read as "ended" was in fact a
	 * failure (the error comes after the transition), but only when it comes right after it
	 * ([FAILURE_WINDOW_MS]): a network drop minutes into a track is not why it was reached. A user's choice
	 * of that very track stays theirs.
	 */
	fun playerFailed(index: Int) {
		if (index == boundIndex && bound == MoveCause.End && nowMs() - movedAtMs <= FAILURE_WINDOW_MS) bound = MoveCause.Error
	}

	/** What a player transition to [index] says: [cause] is the default for a move, or null where the queue was replaced. */
	fun transition(cause: MoveCause?, index: Int) {
		if (cause != null) {
			noteIfNone(cause)
			moved(index)
		} else {
			queueReplaced(index)
		}
	}

	/** The hub (or the cast receiver) edited the queue and the player is at [index]. */
	fun queueChanged(index: Int, sameTrack: Boolean) {
		// The same track at the same index is no move: the `end` bound to it stays (the desktop's `drop()` too).
		if (sameTrack && index == boundIndex) return
		ordered()
		moved(index)
	}

	/** The cause for a report at [index], or null when unknown, ordered, or another index. */
	fun causeFor(index: Int): MoveCause? = if (index == boundIndex) bound else null

	companion object {
		/** The hub-driven window HubManager already keeps for a directive. */
		const val ORDERED_WINDOW_MS = 2000L

		/** A note no index change followed within this long is stale (the desktop's `NOTE_TTL_MS`). */
		const val NOTE_TTL_MS = 3000L

		/** A player error this soon after an automatic arrival means the track never played. */
		const val FAILURE_WINDOW_MS = 3000L
	}
}

/**
 * One `report` frame (PROTOCOL §5.3). `moveCause` rides on every report at the index it explains and is
 * left out when [cause] is null: unknown, or a move the hub ordered.
 */
fun hubReportFrame(positionMs: Long, index: Int, isPlaying: Boolean, applied: Int, cause: MoveCause?): JsonObject =
	buildJsonObject {
		put("t", "report")
		put("positionMs", positionMs)
		put("index", index)
		put("isPlaying", isPlaying)
		put("applied", applied)
		if (cause != null) put("moveCause", cause.wire)
	}
