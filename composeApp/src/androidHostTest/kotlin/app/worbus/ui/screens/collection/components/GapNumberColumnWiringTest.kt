package app.worbus.ui.screens.collection.components

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/*
 * B-532: the missing rows' position column is sized by `GapRowLayout.numberColumnWidth` from the labels as the
 * font draws them, not a fixed 40/28 dp. The width needs a font, which only a device has; this pins that
 * `MissingTracks` still asks for it and the label does not wrap, so going back to the fixed room fails here.
 */
class GapNumberColumnWiringTest {
	private val source = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/collection/components/GapBox.kt").readText()

	private fun missingTracks(): String {
		val from = source.indexOf("private fun MissingTracks(")
		assertTrue(from >= 0, "MissingTracks not found")
		return source.substring(from, source.indexOf("\n}\n", from))
	}

	@Test
	fun theColumnIsMeasuredNotFixed() {
		val body = missingTracks()
		assertTrue("GapRowLayout.numberColumnWidth(" in body, "the width comes from the measured labels")
		assertTrue("Modifier.width(numberWidth)" in body)
		assertFalse("40.dp" in body || "28.dp" in body, "no fixed width in the row code")
	}

	@Test
	fun theLabelIsMeasuredInItsOwnStyleAndNeverWraps() {
		val body = missingTracks()
		assertTrue("val labelStyle = MaterialTheme.typography.bodySmall" in body)
		assertTrue("style = labelStyle" in body)
		assertTrue("softWrap = false" in body)
	}
}
