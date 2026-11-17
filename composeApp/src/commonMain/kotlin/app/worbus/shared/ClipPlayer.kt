package app.worbus.shared

import app.worbus.domain.manager.ClipAudio
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Clips, stage B: a second, local player for one album page's 30-second clips, outside the queue: no
 * media session, no notification, no scrobble, no hub frame. Android's is `AndroidClipPlayer` (a second
 * ExoPlayer over the bytes in memory), bound in `PlatformModule.android.kt` as a factory: one per page.
 */
interface ClipPlayer {
	val events: Flow<ClipPlayerEvent>

	/** The playing clip's position, 0 to 1; 0 while nothing plays. */
	val progress: StateFlow<Float>

	/** Take transient audio focus and play [audio]; anything playing before is dropped. */
	fun play(token: Int, audio: ClipAudio, findSeconds: Double)

	/** Stop, drop the clip and give the audio focus back. Nothing is emitted. */
	fun stop()

	/** For good: the page is gone. */
	fun release()
}

sealed interface ClipPlayerEvent {
	/** The clip is audible. */
	data class Started(val token: Int) : ClipPlayerEvent

	data class Ended(val token: Int) : ClipPlayerEvent

	/** It would not decode, was shorter than its find said, or the audio focus was refused. */
	data class Failed(val token: Int) : ClipPlayerEvent

	/** Another app took the audio focus (a call, another player): the clip stopped. */
	data class FocusLost(val token: Int) : ClipPlayerEvent

	/** The screen went off or the phone locked while a clip played (`AppPresence.screenLocked`): it stopped. */
	data class ScreenOff(val token: Int) : ClipPlayerEvent
}
