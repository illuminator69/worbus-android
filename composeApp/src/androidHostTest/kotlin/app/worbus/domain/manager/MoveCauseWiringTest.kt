package app.worbus.domain.manager

import app.worbus.domain.manager.cast.castReportFrame
import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertTrue

/*
 * B-391 (C3): the places that must tell the tracker why the index moved. The player, the hub socket and
 * the cast bridge need a device or a network, so these read the source, as RemoteFacadeGuardTest does.
 */
class MoveCauseWiringTest {
	private val hub = sourceFile("src/commonMain/kotlin/app/worbus/domain/manager/HubManager.kt").readText()
	private val player = sourceFile("src/androidMain/kotlin/app/worbus/shared/MediaPlayer.android.kt").readText()
	private val bridge = sourceFile("src/androidMain/kotlin/app/worbus/domain/manager/cast/CastDeviceBridge.kt").readText()

	@Test
	fun aDirectiveIsMarkedOrderedBeforeAnyPlayerCall() {
		val handle = hub.substringAfter("private suspend fun handleDo(msg: JsonObject)")
		val mark = handle.indexOf("mediaPlayer.moveCauses.ordered()")
		val firstPlayerCall = handle.indexOf("mediaPlayer.await")
		assertTrue(mark in 0 until firstPlayerCall, "ordered() at $mark, the first player call at $firstPlayerCall")
		val marked = handle.substring(mark - 200, mark)
		assertTrue("load" in marked, marked)
	}

	@Test
	fun theReportAsksTheTrackerForItsIndex() {
		assertTrue("moveCauses.causeFor(index)" in hub, "reportOf reads the cause for the index it reports")
	}

	@Test
	fun theLocalPlayersTransitionsAndErrorsFeedTheTracker() {
		for (needle in listOf(
			"moveCauses.transition(causeNoteFor(reason), currentMediaItemIndex)",
			"moveCauses.playerFailed(currentMediaItemIndex)",
			"moveCauses.note(MoveCause.Error)"
		)) assertTrue(needle in player, needle)
		// bound before updatePlaybackState publishes the new index
		val transition = player.substringAfter("override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {")
		assertTrue(transition.indexOf("moveCauses.transition(") in 0 until transition.indexOf("updatePlaybackState()"))
	}

	@Test
	fun theBridgeNotesEndWhereItAdvancesByItself() {
		val finished = bridge.substringAfter("status.finished ->").substringBefore("report(ended = true)")
		assertTrue(finished.indexOf("moveCauses.note(MoveCause.End)") in 0 until finished.indexOf("index += 1"), finished)
		assertTrue(finished.indexOf("moveCauses.moved(index)") > finished.indexOf("index += 1"), finished)
	}

	@Test
	fun theBridgeMarksEveryHubOrderedMoveBeforeItChangesTheIndex() {
		val ends = mapOf("\"load\" ->" to "\"jump\" ->", "\"jump\" ->" to "\"play\" ->", "\"queueChanged\" ->" to "\"setVolume\" ->")
		for ((cmd, next) in ends) {
			val body = bridge.substringAfter(cmd).substringBefore(next)
			assertTrue("moveCauses.ordered()" in body || "moveCauses.queueChanged(" in body, cmd)
		}
	}

	@Test
	fun aReportAtTheNewIndexCarriesEndAndTheQueueEndingCarriesNone() {
		val frame = castReportFrame(3, true, 0L, ended = false, cause = MoveCause.End)
		assertTrue(frame["moveCause"].toString() == "\"end\"")
		val ended = castReportFrame(3, false, 0L, ended = true, cause = MoveCause.End)
		assertTrue(!ended.containsKey("moveCause") && ended["ended"].toString() == "true")
		assertTrue(!castReportFrame(3, true, 0L, ended = false, cause = null).containsKey("moveCause"))
	}
}
