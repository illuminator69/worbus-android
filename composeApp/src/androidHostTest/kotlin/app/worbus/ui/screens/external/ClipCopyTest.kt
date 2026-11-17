package app.worbus.ui.screens.external

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Clips, stage B, fix round 1 (review finding 8): the plan's copy, verbatim. A later edit to any of the
 * eight strings fails here, as `WishlistCopyTest` holds the asks copy. The desktop's `naviConnect.clips`
 * says the same words.
 */
class ClipCopyTest {
	private val strings: Map<String, String> = Regex("""<string name="([^"]+)">([^<]*)</string>""")
		.findAll(sourceFile("src/commonMain/composeResources/values/strings.xml").readText())
		.associate { it.groupValues[1] to it.groupValues[2] }

	@Test
	fun theEightStringsAreThePlansWords() {
		assertEquals(
			mapOf(
				"clip_play_of" to "Play a 30-second clip of %1\$s",
				"clip_stop" to "Stop the clip",
				"clip_none" to "No clip of this track",
				"clip_could_not_check" to "Couldn't check for a clip",
				"clip_failed" to "This clip couldn't be played",
				"clips_play_all" to "Play clips",
				"clips_stop_all" to "Stop clips",
				"clips_source" to "Clips come from Deezer, through your server."
			),
			strings.filterKeys { it.startsWith("clip_") || it.startsWith("clips_") }
		)
	}
}
