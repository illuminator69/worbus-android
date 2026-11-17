package app.worbus.shared

import android.content.Intent
import android.media.AudioManager
import android.os.Looper
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import app.worbus.domain.manager.ClipAudio
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLog
import java.nio.ByteBuffer
import java.time.Duration
import java.nio.ByteOrder
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/*
 * Clips, stage B, fix round 1 (review finding 3): the Android clip player's own paths, on media3's real
 * ExoPlayer under Robolectric (as PlayOrderPlayerTest), with Robolectric's AudioManager for the focus.
 * The clips are WAV (PCM needs no decoder here); a garbage body is the decode failure. Each test pins one
 * of the review's mutations: an error that never fails, the too-short check, LOSS_TRANSIENT, a refused
 * request, focus given back; plus audio becoming noisy (finding 4), screen-off (Ruling 16) and the
 * API 24-25 duck (finding 9).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@UnstableApi
class AndroidClipPlayerTest {
	private val app = RuntimeEnvironment.getApplication()
	private val audioManager = app.getSystemService(AudioManager::class.java)
	private val shadowAudio = shadowOf(audioManager)
	private val presence = AppPresence(app)
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
	private val players = mutableListOf<AndroidClipPlayer>()
	private val events = mutableListOf<ClipPlayerEvent>()

	init {
		ShadowLog.stream = System.out
	}

	@After
	fun end() {
		players.forEach { it.release() }
		scope.cancel()
	}

	private fun newPlayer(sdkInt: Int = 35, startTimeoutMs: Long = AndroidClipPlayer.START_TIMEOUT_MS) =
		AndroidClipPlayer(app, presence, sdkInt, startTimeoutMs).also { player ->
		players += player
		scope.launch { player.events.collect { events += it } }
	}

	/**
	 * Runs the main looper until [done] holds, at most [ms] of real time. ExoPlayer loads on its own
	 * threads, and its delayed work (and the player's start deadline) waits on Robolectric's clock, which
	 * does not move by itself: each turn moves it 10 ms.
	 */
	private fun waitFor(ms: Long = 10_000, done: () -> Boolean): Boolean {
		val until = System.currentTimeMillis() + ms
		while (System.currentTimeMillis() < until) {
			shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10))
			if (done()) return true
			Thread.sleep(10)
		}
		return done()
	}

	/** A mono 16-bit 8 kHz WAV of silence, [seconds] long; [formatTag] 1 is PCM. */
	private fun wav(seconds: Int, formatTag: Int = 1): ClipAudio {
		val rate = 8_000
		val data = rate * 2 * seconds
		val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
		b.put("RIFF".toByteArray()).putInt(36 + data).put("WAVE".toByteArray())
		b.put("fmt ".toByteArray()).putInt(16).putShort(formatTag.toShort()).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
		b.put("data".toByteArray()).putInt(data)
		return ClipAudio(b.array(), "audio/wav")
	}

	/** A wrong body: the hub's JSON refusal served where the clip was expected. */
	private val garbage = ClipAudio("{\"error\": \"no clip\"}\n".repeat(200).toByteArray(), "audio/mpeg")

	/** The clip player's ExoPlayer, for a failure message only. */
	private fun AndroidClipPlayer.exo(): androidx.media3.exoplayer.ExoPlayer? =
		AndroidClipPlayer::class.java.getDeclaredField("player").apply { isAccessible = true }.get(this) as androidx.media3.exoplayer.ExoPlayer?

	@Test
	fun aPlayerErrorIsReportedFailed() {
		// A WAV of an encoding ExoPlayer refuses: onPlayerError, well before the start deadline.
		val player = newPlayer()
		val from = SystemClock.uptimeMillis()
		player.play(1, wav(30, formatTag = 0x1234), 30.0)
		assertTrue(waitFor(3_000) { events.isNotEmpty() }, "an event arrives: state ${player.exo()?.playbackState}")
		assertEquals(ClipPlayerEvent.Failed(1), events.first())
		// On Robolectric's clock, long before the start deadline: it came through onPlayerError.
		assertTrue(SystemClock.uptimeMillis() - from < AndroidClipPlayer.START_TIMEOUT_MS / 2)
	}

	@Test
	fun aBodyThatNeverStartsIsReportedFailedAtTheDeadline() {
		// The hub's JSON refusal as the body leaves ExoPlayer buffering with no error.
		val player = newPlayer(startTimeoutMs = 500)
		player.play(13, garbage, 30.0)
		assertTrue(waitFor(5_000) { events.isNotEmpty() }, "an event arrives: state ${player.exo()?.playbackState}")
		assertEquals(ClipPlayerEvent.Failed(13), events.first())
	}

	@Test
	fun aClipThatStartsIsNotFailedAtTheDeadline() {
		val player = newPlayer(startTimeoutMs = 300)
		player.play(14, wav(30), 30.0)
		assertTrue(waitFor { events.any { it is ClipPlayerEvent.Started } }, "$events")
		waitFor(600) { false }
		assertTrue(events.none { it is ClipPlayerEvent.Failed }, "$events")
	}

	@Test
	fun aClipShorterThanItsFindSaysIsReportedFailed() {
		newPlayer().play(2, wav(1), 30.0)
		assertTrue(waitFor { events.isNotEmpty() }, "an event arrives")
		assertEquals(ClipPlayerEvent.Failed(2), events.first())
	}

	@Test
	fun aWholeClipIsNotJudgedTooShort() {
		val player = newPlayer()
		player.play(3, wav(30), 30.0)
		assertTrue(waitFor { player.loadedDurationMs() != null }, "the clip's length is known")
		assertTrue(events.none { it is ClipPlayerEvent.Failed }, "$events")
	}

	@Test
	fun focusIsAskedForAsTransientAndAnyLossStopsTheClip() {
		for (loss in listOf(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS)) {
			events.clear()
			val player = newPlayer()
			player.play(4, wav(30), 30.0)
			val request = assertNotNull(shadowAudio.lastAudioFocusRequest)
			assertEquals(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, request.durationHint)
			request.listener.onAudioFocusChange(loss)
			assertEquals(listOf<ClipPlayerEvent>(ClipPlayerEvent.FocusLost(4)), events, "loss $loss")
		}
	}

	@Test
	fun aDuckDoesNotStopTheClipOnApi26AndUp() {
		val player = newPlayer()
		player.play(5, wav(30), 30.0)
		shadowAudio.lastAudioFocusRequest.listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
		assertTrue(events.none { it is ClipPlayerEvent.FocusLost }, "$events")
		assertEquals(1f, player.clipVolume())
	}

	@Test
	fun onApi24And25ADuckLowersTheClipAndAGainBringsItBack() {
		val player = newPlayer(sdkInt = 25)
		player.play(6, wav(30), 30.0)
		val listener = shadowAudio.lastAudioFocusRequest.listener
		listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK)
		assertEquals(AndroidClipPlayer.DUCK_VOLUME, player.clipVolume())
		assertTrue(events.none { it is ClipPlayerEvent.FocusLost })
		listener.onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
		assertEquals(1f, player.clipVolume())
	}

	@Test
	fun aRefusedRequestIsReportedAndTheClipDoesNotPlay() {
		val player = newPlayer()
		shadowAudio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
		assertFalse(player.takeFocus(), "the controller asks before it pauses the main player")
		shadowAudio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
		player.play(7, wav(30), 30.0)
		assertEquals(listOf<ClipPlayerEvent>(ClipPlayerEvent.Failed(7)), events)
		assertEquals(null, player.loadedDurationMs())
	}

	@Test
	fun theFocusIsGivenBackOnStopAndOnRelease() {
		val player = newPlayer()
		player.play(8, wav(30), 30.0)
		val request = shadowAudio.lastAudioFocusRequest.audioFocusRequest
		player.stop()
		assertSame(request, shadowAudio.lastAbandonedAudioFocusRequest)
		player.play(9, wav(30), 30.0)
		val second = shadowAudio.lastAudioFocusRequest.audioFocusRequest
		player.release()
		assertSame(second, shadowAudio.lastAbandonedAudioFocusRequest)
	}

	@Test
	fun onApi24And25TheFocusIsGivenBackToo() {
		val player = newPlayer(sdkInt = 25)
		player.play(10, wav(30), 30.0)
		val listener = shadowAudio.lastAudioFocusRequest.listener
		player.stop()
		assertSame(listener, shadowAudio.lastAbandonedAudioFocusListener)
	}

	@Test
	fun audioBecomingNoisyStopsTheClip() {
		val player = newPlayer()
		player.play(11, wav(30), 30.0)
		// ExoPlayer registers its noisy receiver once it is preparing; wait for the clip to load.
		assertTrue(waitFor { player.loadedDurationMs() != null }, "the clip loads")
		app.sendBroadcast(Intent(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
		assertTrue(waitFor { events.any { it is ClipPlayerEvent.BecameNoisy } }, "$events")
		assertEquals(ClipPlayerEvent.BecameNoisy(11), events.last())
		assertTrue(events.none { it is ClipPlayerEvent.Ended || it is ClipPlayerEvent.Failed }, "$events")
		assertSame(shadowAudio.lastAudioFocusRequest.audioFocusRequest, shadowAudio.lastAbandonedAudioFocusRequest)
	}

	@Test
	fun theScreenGoingOffStopsAPlayingClip() {
		val player = newPlayer()
		player.play(12, wav(30), 30.0)
		app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
		assertTrue(waitFor { events.isNotEmpty() }, "an event arrives")
		assertEquals(ClipPlayerEvent.ScreenOff(12), events.first())
	}

	@Test
	fun theScreenGoingOffWithNoClipSaysNothing() {
		newPlayer()
		app.sendBroadcast(Intent(Intent.ACTION_SCREEN_OFF))
		waitFor(500) { false }
		assertTrue(events.isEmpty(), "$events")
	}
}
