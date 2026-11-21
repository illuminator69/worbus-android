package app.worbus.ui.screens.collection

import androidx.compose.ui.unit.dp
import app.worbus.domain.manager.ClipOutcome
import app.worbus.domain.manager.LbGap
import app.worbus.domain.manager.LbGapTrack
import app.worbus.domain.manager.LbTrack
import app.worbus.ui.screens.collection.components.GapRowLayout
import app.worbus.ui.screens.external.ClipEvent
import app.worbus.ui.screens.external.ClipPhase
import app.worbus.ui.screens.external.ClipState
import app.worbus.ui.screens.external.ClipTrack
import app.worbus.ui.screens.external.nextClipState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Gaps and clips (2026-11-17, Task A1): the gaps box's missing tracks get clips. Each row is a track the
 * box lists, its length read from the release the gap is measured against; the rows follow their tracks
 * across polls, and a track that lands while its clip plays stops that clip and no other.
 */
class GapClipsTest {
	private fun t(position: Int, title: String, state: String = "missing", disc: Int = 0, artist: String = "") =
		LbGapTrack(position = position, disc = disc, title = title, artist = artist, state = state)

	private fun gap(vararg tracks: LbGapTrack) =
		LbGap(id = "g-1", artist = "Aphex Twin", album = "Drukqs", total = tracks.size, tracks = tracks.toList(), canonicalMbid = "rel-1")

	private val tracklist = listOf(
		LbTrack(position = 1, title = "Jynweythek", duration = 135.0),
		LbTrack(position = 2, title = "Vordhosbn", duration = 281.4),
		LbTrack(position = 3, title = "Kladfvgbung Micshk", duration = 108.0)
	)

	// ---- gapClipTracks ------------------------------------------------------------------------------- //

	@Test
	fun theRowsAreTheMissingTracksInTheBoxsOrder() {
		val g = gap(t(1, "Jynweythek", "present"), t(2, "Vordhosbn"), t(3, "Kladfvgbung Micshk", "failed"))
		val rows = gapClipTracks(g, tracklist)
		assertEquals(listOf("Vordhosbn", "Kladfvgbung Micshk"), rows.map { it.title })
		assertEquals(gapTracksToFetch(g).map { it.title }, rows.map { it.title }, "the rows are the ones the box lists")
	}

	@Test
	fun theAlbumIsTheGapsAndTheArtistTheTracksElseTheAlbums() {
		val g = gap(t(2, "Vordhosbn", artist = "AFX"), t(3, "Kladfvgbung Micshk"))
		val rows = gapClipTracks(g, tracklist)
		// Re-pointed (clips by identity): every row also names the gap's release ("rel-1", its canonicalMbid) now.
		assertEquals(ClipTrack(artist = "AFX", title = "Vordhosbn", album = "Drukqs", durationMs = 281_400, release = "rel-1", position = 2), rows[0])
		assertEquals(ClipTrack(artist = "Aphex Twin", title = "Kladfvgbung Micshk", album = "Drukqs", durationMs = 108_000, release = "rel-1", position = 3), rows[1])
	}

	@Test
	fun theLengthComesByPosition() {
		// The tracklist's title may be spelt otherwise (lb-bot's gap row and MusicBrainz agree on the slot).
		val g = gap(t(2, "Vordhosbn (remaster)"))
		assertEquals(281_400L, gapClipTracks(g, tracklist).single().durationMs)
	}

	@Test
	fun noTracklistOrNoMatchIsNoLength() {
		val g = gap(t(2, "Vordhosbn"), t(9, "Not on this release"))
		assertEquals(listOf<Long?>(null, null), gapClipTracks(g, emptyList()).map { it.durationMs })
		assertEquals(listOf(281_400L, null), gapClipTracks(g, tracklist).map { it.durationMs })
	}

	@Test
	fun aMultiDiscGapMatchesByTitle() {
		// Positions start again on each disc, so position 1 of disc 2 is not the tracklist's position 1.
		val list = listOf(
			LbTrack(position = 1, title = "Intro", duration = 60.0),
			LbTrack(position = 2, title = "Alpha", duration = 200.0),
			LbTrack(position = 1, title = "Beta", duration = 300.0),
			LbTrack(position = 2, title = "Intro", duration = 90.0)
		)
		val g = gap(t(2, "Alpha", disc = 1), t(1, "Beta", disc = 2), t(2, "Intro", disc = 2), t(3, "Gamma", disc = 2))
		assertEquals(listOf(200_000L, 300_000L, 90_000L, null), gapClipTracks(g, list).map { it.durationMs })
	}

	// ---- clips by identity: the five fields -------------------------------------------------------- //

	private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

	@Test
	fun aGapAnswerWithIdentityGivesEachRowItsFiveFields() {
		val g = json.decodeFromString<LbGap>(
			"""{"id":"g-1","artist":"Aphex Twin","album":"Drukqs","rgid":"rg-9","canonicalMbid":"rel-1","total":3,"tracks":[
			{"position":1,"disc":1,"title":"Jynweythek","state":"present","recordingMbid":"rec-1"},
			{"position":2,"disc":1,"title":"Vordhosbn","state":"missing","recordingMbid":"rec-2"},
			{"position":1,"disc":2,"title":"Kladfvgbung Micshk","state":"missing","recordingMbid":"rec-3"}]}"""
		)
		val rows = gapClipTracks(g, tracklist)
		assertEquals(listOf("rec-2", "rec-3"), rows.map { it.recording })
		assertEquals(listOf("rg-9", "rg-9"), rows.map { it.rgid })
		assertEquals(listOf("rel-1", "rel-1"), rows.map { it.release })
		assertEquals(listOf(1, 2), rows.map { it.disc })
		assertEquals(listOf(2, 1), rows.map { it.position })
	}

	@Test
	fun aGapAnswerWithoutIdentityGivesTodaysRows() {
		// An lb-bot from before: no rgid, no canonicalMbid, no recordingMbid, no disc on a row.
		val g = json.decodeFromString<LbGap>(
			"""{"id":"g-1","artist":"Aphex Twin","album":"Drukqs","total":2,"tracks":[
			{"position":1,"title":"Jynweythek","state":"missing"},{"position":2,"title":"Vordhosbn","state":"missing"}]}"""
		)
		val rows = gapClipTracks(g, tracklist)
		assertEquals(listOf("", ""), rows.map { it.rgid })
		assertEquals(listOf("", ""), rows.map { it.release })
		assertEquals(listOf("", ""), rows.map { it.recording })
		assertEquals(listOf(0, 0), rows.map { it.disc })
		assertEquals(135_000L, rows[0].durationMs, "the length still comes by position")
		// The request is exactly today's: the rows carry their position, but no MBID is there to go beside it.
		rows.forEach { assertEquals(todaysQuery(it), query(it)) }
	}

	private fun query(t: ClipTrack) =
		app.worbus.domain.manager.clipFindParams(t.artist, t.title, t.album, t.durationMs, t.rgid, t.release, t.recording, t.disc, t.position)

	private fun todaysQuery(t: ClipTrack) =
		listOf("artist" to t.artist, "title" to t.title, "album" to t.album, "durationMs" to (t.durationMs?.toString() ?: ""))

	@Test
	fun theRowsReleaseGroupIsTheGapsOwnElseThePagesFromTheMirror() {
		val blank = json.decodeFromString<LbGap>(
			"""{"id":"g-1","artist":"A","album":"Al","canonicalMbid":"rel-1","total":1,"tracks":[{"position":1,"title":"T","state":"missing","recordingMbid":"rec-1"}]}"""
		)
		// A group a library scan made: lb-bot's answer has no rgid, the page's index row has one.
		assertEquals(listOf("rg-mirror"), gapClipTracks(blank, tracklist, rgid = "rg-mirror").map { it.rgid })
		assertEquals(listOf(""), gapClipTracks(blank, tracklist).map { it.rgid }, "none anywhere is none")
		// The gap's own wins.
		val own = blank.copy(rgid = "rg-gap")
		assertEquals(listOf("rg-gap"), gapClipTracks(own, tracklist, rgid = "rg-mirror").map { it.rgid })
		assertEquals(listOf("rg-mirror"), gapClipRows(blank, GapTracklistRead(settled = true), rgid = "rg-mirror").tracks.map { it.rgid })
	}

	@Test
	fun theRowsOfTwoReadsDifferingOnlyInIdentityShareTheirKeys() {
		val before = gap(t(2, "Vordhosbn"), t(3, "Kladfvgbung Micshk"))
		val after = before.copy(
			rgid = "rg-9",
			tracks = before.tracks.mapIndexed { i, tr -> tr.copy(recordingMbid = "rec-$i") }
		)
		val a = gapClipRows(before, GapTracklistRead(settled = true, tracks = tracklist))
		val b = gapClipRows(after, GapTracklistRead(settled = true, tracks = tracklist), rgid = "rg-page")
		assertEquals(a.keys, b.keys, "`follow` moves rows only when the keys differ")
		assertTrue(a.tracks != b.tracks, "the tracks themselves do carry the identity")
	}

	@Test
	fun identityArrivingLaterDoesNotMoveTheKeys() {
		val before = gap(t(2, "Vordhosbn"))
		val after = before.copy(rgid = "rg-9", tracks = before.tracks.map { it.copy(recordingMbid = "rec-2") })
		assertEquals(gapClipKeys(before), gapClipKeys(after), "a row's key is disc, position and title only")
	}

	// ---- the keys ------------------------------------------------------------------------------------ //

	@Test
	fun theKeyIsStableAcrossPolls() {
		val first = gap(t(2, "Vordhosbn"), t(3, "Kladfvgbung Micshk"))
		// The next poll: a track moves from missing to failed and back, an error line comes and goes.
		val second = gap(t(2, "Vordhosbn", "failed"), t(3, "Kladfvgbung Micshk", "missing").copy(downloadError = "gone"))
		assertEquals(gapClipKeys(first), gapClipKeys(second))
		assertEquals(2, gapClipKeys(first).toSet().size)
		// Discs tell repeated positions apart.
		assertTrue(gapClipKey(t(1, "Intro", disc = 1)) != gapClipKey(t(1, "Intro", disc = 2)))
	}

	// ---- a track landing mid-clip ---------------------------------------------------------------------- //

	private val before = listOf("a", "b", "c", "d")

	@Test
	fun aTrackLandingElsewhereKeepsThePlayingClip() {
		val playing = ClipState(phase = ClipPhase.PLAYING, row = 2, token = 4, pausedMain = true)
		val step = nextClipState(playing, ClipEvent.RowsMoved(before, listOf("a", "c", "d")))
		assertEquals(playing.copy(row = 1), step.state, "the clip follows its row")
		assertFalse(step.stopAudio)
		assertFalse(step.resumeMain)
		assertNull(step.load)
	}

	@Test
	fun theTrackOfThePlayingClipLandingStopsItCleanly() {
		val playing = ClipState(phase = ClipPhase.PLAYING, row = 1, token = 4, pausedMain = true)
		val step = nextClipState(playing, ClipEvent.RowsMoved(before, listOf("a", "c", "d")))
		assertEquals(ClipPhase.IDLE, step.state.phase)
		assertNull(step.state.row)
		assertTrue(step.stopAudio)
		assertTrue(step.resumeMain, "the music comes back, as on a stop")
	}

	@Test
	fun aWalkFollowsTheRowsAsTheyNowStand() {
		val walking = ClipState(phase = ClipPhase.LOADING, row = 2, token = 7, walkCount = 4)
		val step = nextClipState(walking, ClipEvent.RowsMoved(before, listOf("b", "c", "d")))
		assertEquals(walking.copy(row = 1, walkCount = 3), step.state)
		assertFalse(step.stopAudio)
	}

	@Test
	fun anOutcomeFollowsItsRowOrGoesWithIt() {
		val none = ClipState(phase = ClipPhase.NONE, row = 3, token = 2)
		assertEquals(none.copy(row = 2), nextClipState(none, ClipEvent.RowsMoved(before, listOf("a", "c", "d"))).state)
		val gone = nextClipState(none, ClipEvent.RowsMoved(before, listOf("a", "b", "c")))
		assertEquals(ClipState(phase = ClipPhase.IDLE, row = null, token = 2), gone.state)
		assertFalse(gone.stopAudio)
	}

	@Test
	fun theSameRowsChangeNothing() {
		val playing = ClipState(phase = ClipPhase.PLAYING, row = 1, token = 4)
		assertEquals(playing, nextClipState(playing, ClipEvent.RowsMoved(before, before)).state)
		val idle = ClipState()
		assertEquals(idle, nextClipState(idle, ClipEvent.RowsMoved(before, listOf("a"))).state)
		// An answer for a loading row that moved still lands: the token is the row's, kept, and the row follows.
		val loading = ClipState(phase = ClipPhase.LOADING, row = 1, token = 4)
		val moved = nextClipState(loading, ClipEvent.RowsMoved(before, listOf("b", "c"))).state
		assertEquals(4, moved.token)
		val answered = nextClipState(moved, ClipEvent.Answer(4, ClipOutcome.PLAY, true))
		assertEquals(4, answered.play, "the clip fetched for the row plays")
		assertTrue(answered.pauseMain)
		assertEquals(0, answered.state.row, "on the row where its track now stands")
	}

	// ---- the rows' room -------------------------------------------------------------------------------- //

	@Test
	fun theMissingRowsHaveRoom() {
		// The owner, 2026-11-17: "on mobile the title rows should be expanded a bit to not make it look clunky".
		assertEquals(48.dp, GapRowLayout.MinHeight)
		assertEquals(10.dp, GapRowLayout.VerticalPadding)
		assertEquals(2, GapRowLayout.TITLE_MAX_LINES)
	}

	@Test
	fun thePositionColumnFitsItsWidestLabelAtAnyFontSize() {
		// B-532: at font scale 2.0 "1-13" was wider than the 40 dp it was given and wrapped to "1-1 / 3", and the
		// widest label sat against its title. The column is the widest label plus an 8 dp gap, never less than before.
		assertEquals(8.dp, GapRowLayout.NumberGap)
		// Font scale 1.0: the labels (a disc-position about 27 dp, a bare "13" about 14 dp) plus the gap are under the
		// old room, so the column is exactly 40 / 28 dp as it was.
		assertEquals(40.dp, GapRowLayout.numberWidth(showDisc = true, widestLabel = 28.dp))
		assertEquals(40.dp, GapRowLayout.numberWidth(showDisc = true, widestLabel = 32.dp))
		assertEquals(28.dp, GapRowLayout.numberWidth(showDisc = false, widestLabel = 14.dp))
		assertEquals(28.dp, GapRowLayout.numberWidth(showDisc = false, widestLabel = 20.dp))
		// A larger font grows it, with the gap beside the widest label.
		assertEquals(60.dp, GapRowLayout.numberWidth(showDisc = true, widestLabel = 52.dp))
		assertEquals(34.dp, GapRowLayout.numberWidth(showDisc = false, widestLabel = 26.dp))
	}

	@Test
	fun theColumnIsSizedFromTheWidestLabelOfTheRowsShown() {
		// A fake measure: 10 px a character, 1 px = 1 dp. A two-disc gap prints "1-13" and "2-6" and "2-15".
		fun gapTrack(disc: Int, position: Int) = LbGapTrack(title = "t$position", position = position, disc = disc)
		val measured = mutableListOf<String>()
		val measure = { label: String -> measured += label; label.length * 10 }
		val toDp = { px: Int -> px.dp }
		val tracks = listOf(gapTrack(1, 13), gapTrack(2, 6), gapTrack(2, 15))
		// widest is "1-13" / "2-15" (4 chars = 40) + 8 = 48 > the 40 floor; "2-6" is not the one that counts
		assertEquals(48.dp, GapRowLayout.numberColumnWidth(tracks, true, measure, toDp))
		assertEquals(listOf("1-13", "2-6", "2-15"), measured, "every label is measured, as printed")
		// one disc: bare positions, measured as such
		assertEquals(28.dp, GapRowLayout.numberColumnWidth(listOf(gapTrack(1, 3), gapTrack(1, 13)), false, measure, toDp))
		// a track whose disc is not known prints its bare position even in a disc gap
		assertEquals(40.dp, GapRowLayout.numberColumnWidth(listOf(gapTrack(0, 3), gapTrack(2, 1)), true, measure, toDp))
		// three digits at the default size overflow the 28 dp floor and get their gap
		assertEquals(38.dp, GapRowLayout.numberColumnWidth(listOf(gapTrack(1, 100)), false, measure, toDp))
		// nothing to measure: the floor
		assertEquals(28.dp, GapRowLayout.numberColumnWidth(emptyList(), false, measure, toDp))
	}

	// ---- the lengths arrive before the controls (desktop review, finding 8's sibling) --------------- //

	@Test
	fun theControlsWaitForTheTracklistReadToSettle() {
		val g = gap(t(2, "Vordhosbn"), t(3, "Kladfvgbung Micshk"))
		assertFalse(gapClipRows(g, GapTracklistRead(settled = false)).ready, "no clip goes without its length while it is on the way")
		val read = gapClipRows(g, GapTracklistRead(settled = true, tracks = tracklist))
		assertTrue(read.ready)
		assertEquals(listOf(281_400L, 108_000L), read.tracks.map { it.durationMs })
		assertEquals(gapClipKeys(g), read.keys)
		// The read failed (or the gap names no release): the clips go without a length.
		val failed = gapClipRows(g, GapTracklistRead(settled = true))
		assertTrue(failed.ready)
		assertEquals(listOf<Long?>(null, null), failed.tracks.map { it.durationMs })
		// No gap: no rows.
		assertEquals(0, gapClipRows(null, GapTracklistRead(settled = true)).tracks.size)
	}
}

