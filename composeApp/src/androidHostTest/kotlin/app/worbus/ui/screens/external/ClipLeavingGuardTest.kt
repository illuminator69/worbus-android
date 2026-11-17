package app.worbus.ui.screens.external

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Clips, stage B, Task A3: every way of leaving stops a clip. The lifecycle and the screen-off signal
 * need a device to watch, so these hold the wiring in the source (the walk is lane W's): a merge that
 * drops one of these lines compiles and leaves a clip playing on a page nobody sees.
 */
class ClipLeavingGuardTest {
	private fun text(path: String) = sourceFile(path).readText()

	@Test
	fun leavingThePageStopsTheClip() {
		val screen = text("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt")
		// The page's STARTED block: Back, another page on top, the app in the background.
		val block = screen.substringAfter("repeatOnLifecycle(Lifecycle.State.STARTED)").substringBefore("LaunchedEffect(findSources)")
		assertTrue("finally" in block && "viewModel.stopClips()" in block.substringAfter("finally"), "the STARTED block's finally stops the clip")
		// Popped for good: the view model releases the clip player.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		assertTrue("clips.release()" in vm.substringAfter("override fun onCleared()"), "onCleared releases the clips")
	}

	@Test
	fun theScreenGoingOffStopsTheClip() {
		val presence = text("src/androidMain/kotlin/app/worbus/shared/AppPresence.kt")
		assertTrue("val screenLocked: StateFlow<Boolean>" in presence, "AppPresence publishes locked")
		assertTrue("_locked.value = locked" in presence.substringAfter("private fun publish()"), "every change of locked is published")
		val player = text("src/androidMain/kotlin/app/worbus/shared/AndroidClipPlayer.kt")
		assertTrue("presence.screenLocked" in player && "ClipPlayerEvent.ScreenOff" in player, "the clip player stops on screen-off")
		val module = text("src/androidMain/kotlin/app/worbus/di/PlatformModule.android.kt")
		assertTrue("factory<ClipPlayer> { AndroidClipPlayer(androidApplication(), get()) }" in module, "one clip player per page, with AppPresence")
	}

	@Test
	fun theClipPlayerTakesTransientFocusAndHandsNoneToMedia3() {
		val player = text("src/androidMain/kotlin/app/worbus/shared/AndroidClipPlayer.kt")
		assertTrue("AUDIOFOCUS_GAIN_TRANSIENT" in player, "the clip asks for transient focus itself (Ruling 12)")
		assertTrue(Regex("""\.build\(\),\s*false\s*\)""").containsMatchIn(player), "handleAudioFocus = false on the clip's ExoPlayer")
		// Outside the queue: no media session or notification of its own.
		assertTrue("MediaSession" !in player && "Notification" !in player, "the clip has no session or notification")
	}

	// ---- Fix round 1 ------------------------------------------------------------------------- //

	private val screen get() = text("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt")

	@Test
	fun aRotationDoesNotStopTheClip() {
		// Review finding 5: the view model and its clip outlive a configuration change.
		val finallyBlock = screen.substringAfter("repeatOnLifecycle(Lifecycle.State.STARTED)").substringBefore("LaunchedEffect(findSources)")
			.substringAfter("finally")
		assertTrue(Regex("""if \(!changingConfigurations\(\)\) viewModel\.stopClips\(\)""").containsMatchIn(finallyBlock), finallyBlock)
	}

	@Test
	fun playClipsIsNotInTheCapsuleRow() {
		// Review finding 2: the capsule row stays as on the base; Play clips heads the track list.
		val buttons = screen.substringAfter("private fun ExternalAlbumButtons(").substringBefore("\n}\n")
		assertTrue("clips" !in buttons.lowercase(), "ExternalAlbumButtons names no clip")
		assertTrue("item(key = \"clips-header\")" in screen, "Play clips heads the track list")
	}

	@Test
	fun theOutcomeLineIsAnAlwaysComposedLiveRegion() {
		// Review finding 1 (the asks lane's Ruling 24), and Ruling 20 R1: TalkBack hears one always-composed,
		// polite live node holding the outcome alone, "" with none, so an outcome clearing (another row, Play
		// clips, a reset) says nothing; the row's own text stays readable as it was.
		val row = screen.substringAfter("private fun ExternalClipRow(").substringBefore("/** The request box's place")
		val fold = row.indexOf("Fold(")
		assertTrue(fold >= 0, "the visible line folds")
		val live = Regex("""semantics \{\s*liveRegion = LiveRegionMode\.Polite\s*contentDescription = outcomeText\.orEmpty\(\)""").find(row)
		assertTrue(live != null, "a live node holds the outcome alone, or \"\"")
		assertTrue(live!!.range.first > fold && "liveRegion" !in row.substring(fold, live.range.first), "the live node sits after the Fold, not in it")
		assertTrue("\${track.title}: " !in row, "the title is not in the live text")
		assertTrue(Regex("""Text\(track\.title""").containsMatchIn(row), "the title is the row's own text")
		// The visible outcome line is not read a second time beside the live node.
		assertTrue("clearAndSetSemantics {}" in row.substring(fold), "the folded line is silent")
	}

	@Test
	fun theViewModelResetsOnPositionAndTitleOnly() {
		// Ruling 20 R2: a revalidated tracklist that only gains durations must not stop a playing clip.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		val reset = Regex("""_state\.map \{ (.+?) \}\.distinctUntilChanged\(\)\.drop\(1\)\.collect \{ clips\.reset\(\) \}""").find(vm)
		assertTrue(reset != null, "the reset collector is there")
		assertEquals("clipRowsKey(it.tracklist?.tracks.orEmpty())", reset!!.groupValues[1])
	}
}
