package app.worbus.ui.screens.collection

import app.worbus.domain.manager.LbGap
import app.worbus.domain.manager.LbGapTrack
import app.worbus.domain.manager.LbTrack
import app.worbus.domain.manager.durationMsOf
import app.worbus.ui.components.common.gapShowsDisc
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
 */
fun gapClipTracks(gap: LbGap, tracklist: List<LbTrack>): List<ClipTrack> {
	// B-071: a multi-disc gap's positions start again on every disc; lb-bot's tracklist has no disc.
	val discs = gapShowsDisc(gap.tracks)
	return gapTracksToFetch(gap).map { track ->
		val match = if (discs) byTitle(track, tracklist) else tracklist.singleOrNull { it.position == track.position }
		ClipTrack(
			artist = track.artist.ifBlank { gap.artist },
			title = track.title,
			album = gap.album,
			durationMs = durationMsOf(match?.duration)
		)
	}
}

/** The one tracklist row titled as [track] is, or, of several, the one at its position; else none. */
private fun byTitle(track: LbGapTrack, tracklist: List<LbTrack>): LbTrack? {
	val titled = tracklist.filter { sameTitle(it.title, track.title) }
	return titled.singleOrNull() ?: titled.singleOrNull { it.position == track.position }
}

private fun sameTitle(a: String, b: String): Boolean = a.trim().equals(b.trim(), ignoreCase = true)
