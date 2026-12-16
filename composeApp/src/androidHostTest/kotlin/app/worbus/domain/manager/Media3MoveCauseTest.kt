package app.worbus.domain.manager

import androidx.media3.common.Player
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** B-391: the media3 transition reasons, as the tracker reads them. */
class Media3MoveCauseTest {
	@Test
	fun aSeekIsTheUsersAndAnAutoTransitionIsTheTrackEnding() {
		assertEquals(MoveCause.User, causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK))
		assertEquals(MoveCause.End, causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO))
	}

	@Test
	fun aRepeatAndAPlaylistEditAreNoMoveToExplain() {
		assertNull(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT))
		assertNull(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED))
		assertNull(causeNoteFor(-1))
	}

	@Test
	fun theWholeListenerPathPerReason() {
		val tracker = MoveCauseTracker { 0L }
		tracker.transition(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK), 1)
		assertEquals(MoveCause.User, tracker.causeFor(1))
		tracker.transition(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_AUTO), 2)
		assertEquals(MoveCause.End, tracker.causeFor(2))
		tracker.transition(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED), 2)
		assertNull(tracker.causeFor(2))
		// the availability skip notes error first; the SEEK media3 reports for it does not overwrite it
		tracker.note(MoveCause.Error)
		tracker.transition(causeNoteFor(Player.MEDIA_ITEM_TRANSITION_REASON_SEEK), 3)
		assertEquals(MoveCause.Error, tracker.causeFor(3))
	}
}
