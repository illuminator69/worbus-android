package app.worbus.exoplayer

import androidx.media3.common.TrackSelectionParameters

/**
 * B-576: the player's audio-offload preferences. Gapless support is ALWAYS required, so offload is
 * used only where songs still play without gaps; the "Gapless playback" switch that used to feed this
 * (and did nothing unless offload was on) is gone.
 */
internal fun offloadPreferences(audioOffload: Boolean): TrackSelectionParameters.AudioOffloadPreferences =
	TrackSelectionParameters.AudioOffloadPreferences.Builder()
		.setIsGaplessSupportRequired(true)
		.setAudioOffloadMode(
			if (audioOffload) {
				TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
			} else {
				TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
			}
		)
		.build()
