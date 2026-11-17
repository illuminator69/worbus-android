package app.worbus.shared

import android.content.Context
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ByteArrayDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import app.worbus.domain.manager.ClipAudio
import app.worbus.domain.manager.clipTooShort
import app.worbus.util.Logger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Clips, stage B: the album page's second ExoPlayer, over the clip's bytes in memory
 * (`ByteArrayDataSource`), with the main player's `USAGE_MEDIA` / music attributes and
 * `handleAudioFocus = false`: it takes `AUDIOFOCUS_GAIN_TRANSIENT` itself, with a listener (spike A0's
 * way 1, ledger Ruling 12). Without that request a clip played over another app and the resume took the
 * focus back from it (measured, run `w1n-steal`). The main player, which the controller has already
 * paused, records a transient loss and gets the focus back when this one abandons it.
 *
 * A focus loss (`LOSS`, `LOSS_TRANSIENT`: another player, a call) stops the clip and is reported as
 * [ClipPlayerEvent.FocusLost]. `LOSS_TRANSIENT_CAN_DUCK` is not delivered while `willPauseWhenDucked`
 * is false (the default): the system ducks the clip itself, so a notification's chime does not end it.
 *
 * No media session, no notification: the clip is not a thing the shade, Bluetooth or Android Auto can
 * see or drive. All calls on the main thread.
 */
@OptIn(UnstableApi::class)
class AndroidClipPlayer(
	private val context: Context,
	private val presence: AppPresence,
	/** The platform's API level; a parameter so the API 24-25 focus path is testable on one Robolectric SDK. */
	private val sdkInt: Int = Build.VERSION.SDK_INT,
	/**
	 * How long bytes already in memory may take to start before the clip is "couldn't be played". A body
	 * no extractor recognises left ExoPlayer buffering for ever with no error (seen under Robolectric with
	 * the hub's JSON refusal as the body): without this the row would spin and the music stay paused.
	 */
	private val startTimeoutMs: Long = START_TIMEOUT_MS
) : ClipPlayer {
	private val audioManager = context.getSystemService(AudioManager::class.java)
	private val main = Handler(Looper.getMainLooper())
	private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

	private val _events = MutableSharedFlow<ClipPlayerEvent>(extraBufferCapacity = 16)
	override val events: Flow<ClipPlayerEvent> = _events.asSharedFlow()

	private val _progress = MutableStateFlow(0f)
	override val progress: StateFlow<Float> = _progress.asStateFlow()

	private var player: ExoPlayer? = null
	private var token = 0
	/** A clip is loaded and not yet ended, failed or stopped. */
	private var active = false
	private var started = false
	private var findSeconds = 0.0
	private var progressJob: Job? = null
	private var startJob: Job? = null
	private var focusRequest: AudioFocusRequest? = null
	private var holdsFocus = false

	private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
		if (!active) return@OnAudioFocusChangeListener
		when (change) {
			AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
				Logger.i("Clips", "audio focus lost ($change): the clip stops")
				val lost = token
				finish()
				_events.tryEmit(ClipPlayerEvent.FocusLost(lost))
			}
			// Before API 26 the system does not duck for the app (review finding 9): the clip lowers itself.
			AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> if (sdkInt < Build.VERSION_CODES.O) player?.volume = DUCK_VOLUME
			AudioManager.AUDIOFOCUS_GAIN -> player?.volume = 1f
		}
	}

	// Ruling 16: the screen off or the phone locked mid-clip stops it, as leaving the page does.
	init {
		scope.launch {
			presence.screenLocked.drop(1).filter { it }.collect {
				if (!active) return@collect
				Logger.i("Clips", "the screen went off: the clip stops")
				val stopped = token
				finish()
				_events.tryEmit(ClipPlayerEvent.ScreenOff(stopped))
			}
		}
	}

	private val listener = object : Player.Listener {
		override fun onIsPlayingChanged(isPlaying: Boolean) {
			if (!active) return
			if (isPlaying && !started) {
				started = true
				startJob?.cancel()
				_events.tryEmit(ClipPlayerEvent.Started(token))
			}
			if (isPlaying) followProgress()
		}

		// The desktop's Ruling 8: a body cut short before the hub plays its first second and ends cleanly.
		// Judged as soon as the length is known (the timeline), and again when ready.
		override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
			if (active) judgeLength()
		}

		/** Review finding 4: ExoPlayer pauses itself on "audio becoming noisy"; the clip stops instead. */
		override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
			if (!active || playWhenReady || reason != Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) return
			Logger.i("Clips", "audio became noisy: the clip stops")
			val noisy = token
			finish()
			_events.tryEmit(ClipPlayerEvent.BecameNoisy(noisy))
		}

		override fun onPlaybackStateChanged(playbackState: Int) {
			if (!active) return
			when (playbackState) {
				Player.STATE_READY -> judgeLength()
				Player.STATE_ENDED -> {
					val ended = token
					finish()
					_events.tryEmit(ClipPlayerEvent.Ended(ended))
				}
				else -> Unit
			}
		}

		override fun onPlayerError(error: PlaybackException) {
			if (!active) return
			Logger.w("Clips", "clip did not decode: ${error.errorCodeName}")
			fail()
		}
	}

	private fun judgeLength() {
		val duration = loadedDurationMs() ?: return
		if (clipTooShort(duration, findSeconds)) {
			Logger.w("Clips", "clip shorter than its find says: $duration ms of ${findSeconds}s")
			fail()
		}
	}

	/** The loaded clip's length, once the player knows it. */
	internal fun loadedDurationMs(): Long? = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 }

	/** The clip's own volume (1, or [DUCK_VOLUME] while ducked before API 26). */
	internal fun clipVolume(): Float = player?.volume ?: 1f

	private fun build(): ExoPlayer = ExoPlayer.Builder(context)
		// The main player sets it too; the clip must not go on aloud when the headphones come out.
		.setHandleAudioBecomingNoisy(true)
		.build()
		.apply {
			setAudioAttributes(
				AudioAttributes.Builder()
					.setUsage(C.USAGE_MEDIA)
					.setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
					.build(),
				false
			)
			addListener(listener)
		}
		.also { player = it }

	override fun takeFocus(): Boolean {
		stopPlayback()
		return holdsFocus || requestFocus()
	}

	override fun play(token: Int, audio: ClipAudio, findSeconds: Double) {
		stopPlayback()
		this.token = token
		this.findSeconds = findSeconds
		started = false
		active = true
		if (!holdsFocus && !requestFocus()) {
			Logger.w("Clips", "audio focus refused: the clip does not play")
			active = false
			_events.tryEmit(ClipPlayerEvent.Failed(token))
			return
		}
		val p = player ?: build()
		val bytes = audio.bytes
		val source = ProgressiveMediaSource.Factory { ByteArrayDataSource(bytes) }
			.createMediaSource(
				MediaItem.Builder()
					.setUri("clip://$token")
					.setMimeType(audio.mime.ifBlank { MimeTypes.AUDIO_MPEG })
					.build()
			)
		p.setMediaSource(source)
		p.prepare()
		p.playWhenReady = true
		startJob = scope.launch {
			delay(startTimeoutMs)
			if (active && !started && this@AndroidClipPlayer.token == token) {
				Logger.w("Clips", "the clip did not start within ${startTimeoutMs} ms")
				fail()
			}
		}
	}

	override fun stop() = finish()

	override fun release() {
		finish()
		player?.release()
		player = null
		scope.cancel()
	}

	private fun fail() {
		val failed = token
		finish()
		_events.tryEmit(ClipPlayerEvent.Failed(failed))
	}

	/** Stop and drop the clip's bytes, keeping any focus held for the next one. Emits nothing. */
	private fun stopPlayback() {
		active = false
		progressJob?.cancel()
		progressJob = null
		startJob?.cancel()
		startJob = null
		_progress.value = 0f
		player?.let {
			it.stop()
			it.clearMediaItems()
			it.volume = 1f
		}
	}

	/** Stop, drop the clip's bytes and give the focus back. Emits nothing. */
	private fun finish() {
		stopPlayback()
		abandonFocus()
	}

	private fun followProgress() {
		if (progressJob?.isActive == true) return
		progressJob = scope.launch {
			while (isActive && active) {
				val p = player ?: break
				val length = p.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: (findSeconds * 1000).toLong()
				if (length > 0) _progress.value = (p.currentPosition.toFloat() / length).coerceIn(0f, 1f)
				delay(PROGRESS_TICK_MS)
			}
		}
	}

	private fun requestFocus(): Boolean {
		val manager = audioManager ?: return true
		val granted = if (sdkInt >= Build.VERSION_CODES.O) {
			val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
				.setAudioAttributes(
					android.media.AudioAttributes.Builder()
						.setUsage(android.media.AudioAttributes.USAGE_MEDIA)
						.setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
						.build()
				)
				.setOnAudioFocusChangeListener(focusListener, main)
				.build()
			focusRequest = request
			manager.requestAudioFocus(request)
		} else {
			@Suppress("DEPRECATION")
			manager.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
		}
		holdsFocus = granted == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
		return holdsFocus
	}

	private fun abandonFocus() {
		if (!holdsFocus) return
		holdsFocus = false
		val manager = audioManager ?: return
		if (sdkInt >= Build.VERSION_CODES.O) {
			focusRequest?.let { manager.abandonAudioFocusRequest(it) }
		} else {
			@Suppress("DEPRECATION")
			manager.abandonAudioFocus(focusListener)
		}
		focusRequest = null
	}

	internal companion object {
		const val PROGRESS_TICK_MS = 250L

		/** The clip's volume while another app ducks it before API 26. */
		const val DUCK_VOLUME = 0.2f

		/** Bytes in memory start in well under a second; eight is a clip that will not. */
		const val START_TIMEOUT_MS = 8_000L
	}
}
