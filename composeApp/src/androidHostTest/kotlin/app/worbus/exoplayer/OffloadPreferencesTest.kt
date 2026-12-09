package app.worbus.exoplayer

import androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OffloadPreferencesTest {
	@Test
	fun gaplessSupportIsRequiredWithOffloadOn() {
		val p = offloadPreferences(audioOffload = true)
		assertTrue(p.isGaplessSupportRequired)
		assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED, p.audioOffloadMode)
	}

	@Test
	fun gaplessSupportIsRequiredWithOffloadOff() {
		val p = offloadPreferences(audioOffload = false)
		assertTrue(p.isGaplessSupportRequired)
		assertEquals(AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED, p.audioOffloadMode)
	}
}
