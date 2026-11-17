package app.worbus.ui.screens.wishlist

import app.worbus.sourceFile
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.info_external_album_index_failed_off
import worbus.composeapp.generated.resources.request_downloads_off
import worbus.composeapp.generated.resources.action_ask_for_album
import worbus.composeapp.generated.resources.action_withdraw
import worbus.composeapp.generated.resources.wishlist_label_asked
import worbus.composeapp.generated.resources.wishlist_label_declined
import worbus.composeapp.generated.resources.wishlist_sentence_admin_waiting
import worbus.composeapp.generated.resources.wishlist_sentence_asked
import worbus.composeapp.generated.resources.wishlist_write_try_again
import app.worbus.ui.screens.external.WishlistSentence
import app.worbus.ui.screens.external.wishlistSentenceRes
import app.worbus.ui.screens.downloads.WISHLIST_OFF_STRINGS
import kotlin.test.Test
import kotlin.test.assertTrue

/*
 * Worbus P1 (N3): while lb-bot cannot download, nothing the wishlist says may talk about downloading,
 * sources, Soulseek, peers or how often it looked. The strings it says then are listed in code
 * (`WISHLIST_OFF_STRINGS`) and their English text is read from the resource file, so a reworded string
 * is checked too. JVM-only (it reads the tree), as `WashedBrowsingDriftTest` is.
 */
class WishlistCopyTest {
	private val strings: Map<String, String> = Regex("""<string name="([^"]+)">(.*?)</string>""")
		.findAll(sourceFile("src/commonMain/composeResources/values/strings.xml").readText())
		.associate { it.groupValues[1] to it.groupValues[2] }

	private val banned = listOf("download", "source", "soulseek", "peer", "keeps looking", "keep looking", "looked")

	@Test
	fun wishlist_copy_off_has_no_searching_words() {
		assertTrue(WISHLIST_OFF_STRINGS.size >= 3, "the OFF list is only ${WISHLIST_OFF_STRINGS.size} long")
		for (res in WISHLIST_OFF_STRINGS) {
			val text = strings[res.key]
			assertTrue(text != null, "${res.key} is not in values/strings.xml")
			val lower = text.lowercase()
			banned.forEach { word -> assertTrue(word !in lower, "${res.key} says \"$word\": $text") }
		}
	}

	/** Non-admin asks: the contract's copy, verbatim in both apps and lb-bot's page. */
	@Test
	fun asks_copy_is_the_contracts_word_for_word() {
		val contract = mapOf(
			"action_ask_for_album" to "Ask for this album",
			"wishlist_sentence_asked" to "Asked. An admin of this server decides.",
			"wishlist_sentence_wanted" to "On the list. The server is looking for it.",
			"wishlist_label_declined" to "Declined",
			"action_withdraw" to "Withdraw",
			// Review finding 9: the admin's three words; finding 8: somebody else's row.
			"wishlist_section_asked" to "Asked for",
			"action_approve" to "Approve",
			"action_decline" to "Decline",
			"wishlist_label_listed" to "On the wishlist",
			"request_admin_only" to "Only an admin of this server can get albums.",
			"wishlist_saved_off" to "Saved for when your server can get albums"
		)
		contract.forEach { (key, text) -> assertTrue(strings[key] == text, "$key is \"${strings[key]}\", not \"$text\"") }
	}

	/** What the album page's wishlist control says while downloading is off (the "looking" line is never among it). */
	@Test
	fun asks_off_copy_has_no_searching_words() {
		val off = listOf(
			Res.string.action_ask_for_album, Res.string.wishlist_label_asked, Res.string.wishlist_label_declined,
			Res.string.wishlist_sentence_asked, Res.string.wishlist_sentence_admin_waiting, Res.string.action_withdraw,
			Res.string.wishlist_write_try_again, wishlistSentenceRes(WishlistSentence.SAVED_OFF)
		)
		for (res in off) {
			val text = strings[res.key]
			assertTrue(text != null, "${res.key} is not in values/strings.xml")
			val lower = text.lowercase()
			banned.forEach { word -> assertTrue(word !in lower, "${res.key} says \"$word\": $text") }
		}
	}

	/** The lane N review's OFF strings: Needs attention's pill and line, and the missing album's index note. */
	@Test
	fun review_off_copy_has_no_searching_words() {
		for (res in listOf(Res.string.request_downloads_off, Res.string.info_external_album_index_failed_off)) {
			val text = strings[res.key]
			assertTrue(text != null, "${res.key} is not in values/strings.xml")
			val lower = text.lowercase()
			banned.forEach { word -> assertTrue(word !in lower, "${res.key} says \"$word\": $text") }
		}
	}
}
