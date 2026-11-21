package app.worbus.ui.screens.collection

import app.worbus.domain.manager.LbGap
import app.worbus.domain.manager.LbGapTrack
import app.worbus.domain.manager.LbTrack
import app.worbus.domain.manager.durationMsOf
import app.worbus.ui.components.common.gapShowsDisc
import app.worbus.ui.screens.clips.ClipRows
import app.worbus.ui.screens.external.ClipTrack

/*
 * Gaps and clips (2026-11-17, Task A1): the gaps box's missing tracks as clip rows, pure (`GapClipsTest`).
 * The rows are the ones the box lists ([gapTracksToFetch]), in its order; a row's index is its place in
 * that list, and its key ([gapClipKey]) is what follows it from one read of the gap to the next.
 */

/** A gap row's identity across reads: its disc, its position and its title (never its state). */
fun gapClipKey(track: LbGapTrack): String = "${track.disc}-${track.position}|${track.title}"

/** The keys of the rows the box lists, in its order. */
fun gapClipKeys(gap: LbGap): List<String> = gapTracksToFetch(gap).map(::gapClipKey)

/**
 * The box's missing tracks as clip finds ask for them. The artist is the track's, else the album's; the
 * album is the gap's. The length comes from the release the gap is measured against ([LbGap.canonicalMbid]'s
 * tracklist): by position, and by title where the disc makes the position ambiguous; none when nothing fits.
 * The identity (release group, release, the row's recording, disc and position) is what lb-bot's gap answer
 * gives, "" and 0 where it gives none. The release group is the gap's own, else [rgid], the page's (the index
 * mirror's row: lb-bot's gap answer has none for a group a library scan made).
 */
fun gapClipTracks(gap: LbGap, tracklist: List<LbTrack>, rgid: String = ""): List<ClipTrack> {
	// B-071: a multi-disc gap's positions start again on every disc; lb-bot's tracklist has no disc.
	val discs = gapShowsDisc(gap.tracks)
	return gapTracksToFetch(gap).map { track ->
		val match = if (discs) byTitle(track, tracklist) else tracklist.singleOrNull { it.position == track.position }
		ClipTrack(
			artist = track.artist.ifBlank { gap.artist },
			title = track.title,
			album = gap.album,
			durationMs = durationMsOf(match?.duration),
			// Clips by identity: the gap's release group and the release it is measured against, and the row's own.
			rgid = gap.rgid.ifBlank { rgid },
			release = gap.canonicalMbid,
			recording = track.recordingMbid,
			disc = track.disc,
			position = track.position
		)
	}
}

/** The one tracklist row titled as [track] is, or, of several, the one at its position; else none. */
private fun byTitle(track: LbGapTrack, tracklist: List<LbTrack>): LbTrack? {
	val titled = tracklist.filter { sameTitle(it.title, track.title) }
	return titled.singleOrNull() ?: titled.singleOrNull { it.position == track.position }
}

private fun sameTitle(a: String, b: String): Boolean = a.trim().equals(b.trim(), ignoreCase = true)

/** The tracklist read behind the lengths: [settled] once it has answered, from the cache, lb-bot, or not at all. */
data class GapTracklistRead(val settled: Boolean, val tracks: List<LbTrack> = emptyList())

/**
 * The box's clip rows from the gap and the tracklist read. Not [ClipRows.ready] until the read has settled, so a
 * clip never goes without its length while the length is on the way; a read that failed settles with no lengths.
 */
fun gapClipRows(gap: LbGap?, read: GapTracklistRead, rgid: String = ""): ClipRows =
	gap?.let { ClipRows(gapClipTracks(it, read.tracks, rgid), gapClipKeys(it), ready = read.settled) }
		?: ClipRows(emptyList(), emptyList(), ready = read.settled)
