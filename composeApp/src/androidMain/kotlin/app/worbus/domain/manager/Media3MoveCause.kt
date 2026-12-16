package app.worbus.domain.manager

import androidx.media3.common.Player

/**
 * B-391: what a media3 media-item transition says about why the index moved. media3 reports next,
 * previous, a row tap and every media-session, notification and headset control as a SEEK (the user's);
 * a track that ended is AUTO. A repeat of the same item and a playlist edit are no move to explain
 * (null: the tracker is told the queue was replaced).
 */
internal fun causeNoteFor(reason: Int): MoveCause? = when (reason) {
	Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> MoveCause.User
	Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> MoveCause.End
	else -> null // REPEAT, PLAYLIST_CHANGED
}
