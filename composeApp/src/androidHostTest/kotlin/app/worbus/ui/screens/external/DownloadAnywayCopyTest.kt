package app.worbus.ui.screens.external

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * B-650 / S-161, review N-4: contract C-8's words, verbatim (PLAN-lbbot-download-anyway-2026-12-17.md,
 * "The contract, second version"). The lane's other tests compare resource ids, so without this one no
 * word of the eight strings was held. Worbus for desktop and lb-bot's page say the same words.
 */
class DownloadAnywayCopyTest {
	private val strings: Map<String, String> = Regex("""<string name="([^"]+)">([^<]*)</string>""")
		.findAll(sourceFile("src/commonMain/composeResources/values/strings.xml").readText())
		.associate { it.groupValues[1] to unescape(it.groupValues[2]) }

	/** What the resource reads as: Android-style `\'` / `\"` escapes and XML entities undone. */
	private fun unescape(raw: String): String = raw
		.replace("\\'", "'").replace("\\\"", "\"")
		.replace("&apos;", "'").replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">")
		.replace("&#8230;", "…").replace("&amp;", "&")

	@Test
	fun theEightStringsAreTheContractsWords() {
		val expected = mapOf(
			"action_download_anyway" to "Download it anyway…",
			"download_anyway_title" to "Download it anyway?",
			"download_anyway_body" to "These files' names say they are other versions of the album's tracks. " +
				"They will be filed in this album under their own titles, and the album's own tracks may still count as missing.",
			"download_anyway_confirm" to "Download anyway",
			"lbbot_fail_other_versions" to "This source's files are named as other versions",
			"lbbot_fill_own_titles" to "Filed under their own titles.",
			"info_anyway_already_running" to "This album is already downloading. That download was not changed.",
			"info_anyway_not_taken" to "This server did not take the request to download it anyway."
		)
		assertEquals(expected, strings.filterKeys { it in expected.keys })
	}

	@Test
	fun theConfirmationsCancelIsTheSharedCancel() {
		assertEquals("Cancel", strings["action_cancel"])
		val dialog = sourceFile(
			"src/commonMain/kotlin/app/worbus/ui/screens/external/components/DownloadAnywayDialog.kt"
		).readText()
		assertTrue("Res.string.action_cancel" in dialog, "the dialog's second button is the shared Cancel")
		assertTrue("Res.string.download_anyway_confirm" in dialog)
		assertTrue("Res.string.download_anyway_title" in dialog)
		assertTrue("Res.string.download_anyway_body" in dialog)
	}
}
