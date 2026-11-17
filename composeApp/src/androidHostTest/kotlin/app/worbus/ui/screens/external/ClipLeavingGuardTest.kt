package app.worbus.ui.screens.external

import app.worbus.sourceFile
import kotlin.test.Test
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
}
