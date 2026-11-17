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

	/** Gaps and clips (2026-11-17): the gaps ask's copy, verbatim in both apps and lb-bot's page. */
	@Test
	fun gaps_ask_copy_is_the_contracts_word_for_word() {
		val contract = mapOf(
			"action_ask_fill_gaps" to "Ask to fill the gaps",
			"gap_ask_sentence_wanted" to "On the list. The server is looking for the missing tracks.",
			"wishlist_label_missing_tracks" to "Missing tracks"
		)
		contract.forEach { (key, text) -> assertTrue(strings[key] == text, "$key is \"${strings[key]}\", not \"$text\"") }
		// The asked line is the existing one: "Asked. An admin of this server decides."
		assertTrue(strings["wishlist_sentence_asked"] == "Asked. An admin of this server decides.")
	}

	@Test
	fun gaps_asks_are_drawn_where_the_contract_puts_them() {
		val row = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/downloads/WishlistSection.kt").readText()
			.substringAfter("private fun WishlistRow(")
		assertTrue("wishlistRowSaysMissingTracks(item)" in row && "Res.string.wishlist_label_missing_tracks" in row, "a gaps row says Missing tracks")
		// Ruling 4: a pill beside the state words, never in their place (Asked and Declined stay visible).
		assertTrue(
			Regex("""StatePill\(\s*Pill\(\s*FillText\.Res\(Res\.string\.wishlist_label_missing_tracks""").containsMatchIn(row),
			"Missing tracks is a pill"
		)
		assertTrue("askLineText(it)" in row.substringAfter("Res.string.wishlist_label_missing_tracks"), "the state words are still said after it")
		val box = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/collection/components/GapBox.kt").readText()
		// Fix round 1, finding 1: the ask has a line of its own under the title, so the title keeps the header row at
		// any font scale; its line is always composed, a polite live region (Ruling 24), and what arrives fades in.
		val fold = box.substringAfter("private fun FoldContent(").substringBefore("\n}\n")
		assertTrue("Res.string.action_ask_fill_gaps" !in fold, "no ask in the header row")
		val line = box.substringAfter("private fun GapAskLine(").substringBefore("\n}\n")
		assertTrue("Res.string.action_ask_fill_gaps" in line, "Ask to fill the gaps on the line under the title")
		assertTrue("Fold(visible = ask.state.askOffered)" in line, "the ask folds in")
		assertTrue("liveRegion = LiveRegionMode.Polite" in line, "the ask's line is a live region")
		assertTrue(Regex("""liveRegion = LiveRegionMode\.Polite[\s\S]*Fold\(visible = lines\.isNotEmpty\(\)\)""").containsMatchIn(line), "its words fold in inside the live node")
		assertTrue("Res.string.action_withdraw" in line, "Withdraw beside it")
		assertTrue("GapAskLine(" in fold, "the line is composed with the box's line, folded or open")
		val vm = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt").readText()
		assertTrue("wishlistRefusalRereadsGap(write)" in vm, "no_gaps / owned_in_part re-read the gap")
		// Desktop review: lb-bot's wishlistChanged re-reads the gap, so no stale ask is offered for gaps filled elsewhere.
		val notice = vm.substringAfter("lbBotManager.wishlistRevision.drop(1).collect {").substringBefore("\n\t\t\t}")
		assertTrue("lbBotManager.refreshGap(" in notice, "the wishlist notice re-reads the gap")
		assertTrue("HUB_FEATURE_WISHLIST_KIND" in vm || "hubPassesWishlistKind(" in vm, "the ask waits for the hub's wishlistKind")
		val external = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt").readText()
		assertTrue("wishlistRefusalRereadsGap(write)" in external, "an album add lb-bot refuses as owned_in_part re-reads the page's gap")
		// Finding 6 (Ruling 9): lb-bot's sentence is kept in the page's live line BEFORE the page follows the mirror.
		val act = external.substringAfter("fun wishlistAct(")
		assertTrue(act.indexOf("albumWishlistAfter(it.wishlist ?: held, write)") in 0 until act.indexOf("rereadGap()"))
		assertTrue("refused" in sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt").readText()
			.substringAfter("private fun WishlistLine("))
		// Finding 4: a no_gaps whose re-read still shows gaps says "try again".
		assertTrue("gapAskRefusalAfterReread(write" in vm)
		// Ruling 8: no Find sources on a gaps row (the pure gate, WishlistSectionsTest).
		// Finding 11: the request box keeps no dead admin-only branch, and the comment no longer quotes the sentence.
		val box2 = sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/components/RequestBox.kt").readText()
		assertTrue(!Regex("""(?m)^\s*RequestStage\.AdminOnly ->""").containsMatchIn(box2), "no AdminOnly branch of its own")
		assertTrue("Only an admin" !in sourceFile("src/commonMain/kotlin/app/worbus/ui/screens/external/WishlistControl.kt").readText())
	}
}

