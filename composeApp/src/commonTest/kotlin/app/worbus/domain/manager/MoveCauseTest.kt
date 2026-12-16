package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** B-391 (C3): the tracker that says why the index moved. */
class MoveCauseTest {
	private var now = 1_000L
	private val tracker = MoveCauseTracker { now }

	@Test
	fun an_error_noted_before_the_move_belongs_to_that_index_only() {
		tracker.note(MoveCause.Error)
		tracker.moved(4)
		assertEquals(MoveCause.Error, tracker.causeFor(4))
		assertNull(tracker.causeFor(5))
	}

	@Test
	fun a_move_with_nothing_noted_has_no_cause() {
		tracker.note(MoveCause.Error)
		tracker.moved(4)
		tracker.moved(5)
		assertNull(tracker.causeFor(5))
		assertNull(tracker.causeFor(4))
	}

	@Test
	fun the_last_word_before_the_move_wins() {
		tracker.note(MoveCause.End)
		tracker.note(MoveCause.User)
		tracker.moved(2)
		assertEquals(MoveCause.User, tracker.causeFor(2))
	}

	@Test
	fun a_default_never_overwrites_a_noted_cause() {
		tracker.note(MoveCause.Error)
		tracker.noteIfNone(MoveCause.User)
		tracker.moved(1)
		assertEquals(MoveCause.Error, tracker.causeFor(1))
		tracker.noteIfNone(MoveCause.End)
		tracker.moved(2)
		assertEquals(MoveCause.End, tracker.causeFor(2))
	}

	@Test
	fun a_hub_ordered_move_is_never_overwritten_by_a_users_note() {
		tracker.ordered()
		tracker.note(MoveCause.User) // media3 reports the directive's seek as a SEEK
		tracker.noteIfNone(MoveCause.User)
		tracker.moved(3)
		assertNull(tracker.causeFor(3))
		// and the mark is spent: the next user move is the user's
		tracker.note(MoveCause.User)
		tracker.moved(4)
		assertEquals(MoveCause.User, tracker.causeFor(4))
	}

	@Test
	fun an_ordered_move_that_never_changes_the_index_does_not_swallow_a_later_user_move() {
		tracker.ordered()
		now += MoveCauseTracker.ORDERED_WINDOW_MS + 1
		tracker.note(MoveCause.User)
		tracker.moved(7)
		assertEquals(MoveCause.User, tracker.causeFor(7))
	}

	@Test
	fun a_note_made_before_a_directive_is_dropped() {
		tracker.note(MoveCause.End)
		tracker.ordered()
		tracker.moved(9)
		assertNull(tracker.causeFor(9))
	}

	@Test
	fun a_failure_after_an_automatic_arrival_turns_end_into_error_but_never_a_users_choice() {
		tracker.note(MoveCause.End)
		tracker.moved(2)
		tracker.playerFailed(2)
		assertEquals(MoveCause.Error, tracker.causeFor(2))
		tracker.note(MoveCause.User)
		tracker.moved(3)
		tracker.playerFailed(3)
		assertEquals(MoveCause.User, tracker.causeFor(3))
		tracker.playerFailed(8) // another index: nothing
		assertNull(tracker.causeFor(8))
	}

	@Test
	fun a_player_error_long_after_an_automatic_arrival_leaves_end_alone() {
		tracker.note(MoveCause.End)
		tracker.moved(2)
		now += 1_000
		tracker.playerFailed(2) // the track would not play: the arrival was a failure
		assertEquals(MoveCause.Error, tracker.causeFor(2))
		tracker.note(MoveCause.End)
		tracker.moved(3)
		now += 3 * 60_000
		tracker.playerFailed(3) // a network drop three minutes in is not why we arrived here
		assertEquals(MoveCause.End, tracker.causeFor(3))
	}

	@Test
	fun a_note_no_index_change_followed_does_not_label_a_later_move() {
		tracker.note(MoveCause.User) // Next at the end of a queue: nothing moved
		now += MoveCauseTracker.NOTE_TTL_MS + 1
		tracker.moved(5)
		assertNull(tracker.causeFor(5))
		tracker.note(MoveCause.User)
		now += MoveCauseTracker.NOTE_TTL_MS - 1
		tracker.moved(6)
		assertEquals(MoveCause.User, tracker.causeFor(6))
	}

	@Test
	fun a_stale_note_does_not_block_a_default() {
		tracker.note(MoveCause.Error)
		now += MoveCauseTracker.NOTE_TTL_MS + 1
		tracker.noteIfNone(MoveCause.End)
		tracker.moved(1)
		assertEquals(MoveCause.End, tracker.causeFor(1))
	}

	@Test
	fun a_queue_edit_that_keeps_the_index_keeps_its_cause() {
		tracker.note(MoveCause.End)
		tracker.moved(4)
		tracker.queueChanged(4, sameTrack = true)
		assertEquals(MoveCause.End, tracker.causeFor(4))
		// the edit moved the index, or took the track away: the cause is gone, and it was the hub's doing
		tracker.queueChanged(3, sameTrack = true)
		assertNull(tracker.causeFor(3))
		assertNull(tracker.causeFor(4))
		tracker.note(MoveCause.End)
		tracker.moved(3)
		tracker.queueChanged(3, sameTrack = false)
		assertNull(tracker.causeFor(3))
	}

	@Test
	fun a_queue_edit_does_not_swallow_a_later_user_move() {
		tracker.queueChanged(1, sameTrack = true)
		now += MoveCauseTracker.ORDERED_WINDOW_MS + 1
		tracker.note(MoveCause.User)
		tracker.moved(2)
		assertEquals(MoveCause.User, tracker.causeFor(2))
	}

	@Test
	fun a_transition_gives_its_cause_as_a_default_and_a_replaced_queue_none() {
		tracker.transition(MoveCause.User, 1)
		assertEquals(MoveCause.User, tracker.causeFor(1))
		tracker.note(MoveCause.Error) // the availability skip noted it before the seek
		tracker.transition(MoveCause.User, 2)
		assertEquals(MoveCause.Error, tracker.causeFor(2))
		tracker.transition(MoveCause.End, 3)
		assertEquals(MoveCause.End, tracker.causeFor(3))
		tracker.transition(null, 4)
		assertNull(tracker.causeFor(4))
		assertNull(tracker.causeFor(3))
	}

	@Test
	fun a_directive_then_a_user_next_walk() {
		tracker.ordered()
		tracker.moved(1) // do:jump applied, report: no cause
		assertNull(tracker.causeFor(1))
		tracker.note(MoveCause.User)
		tracker.moved(2) // Next pressed, report: user
		assertEquals("user", tracker.causeFor(2)?.wire)
	}
}

/** B-391 (C3): the report frame carries the cause, and only when there is one. */
class HubReportFrameTest {
	@Test
	fun the_frame_carries_the_cause_it_is_given() {
		val frame = hubReportFrame(1200L, 4, true, 7, MoveCause.Error)
		assertEquals("error", frame["moveCause"]?.toString()?.trim('"'))
		assertEquals("report", frame["t"]?.toString()?.trim('"'))
	}

	@Test
	fun the_frame_has_no_such_key_when_nothing_is_known() {
		val frame = hubReportFrame(0L, 0, false, 0, null)
		assertEquals(false, frame.containsKey("moveCause"))
	}
}
