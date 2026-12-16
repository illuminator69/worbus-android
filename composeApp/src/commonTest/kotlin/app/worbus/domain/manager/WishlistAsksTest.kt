package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/*
 * Non-admin asks (2026-11-15), Task A1: the wishlist's state and askers, its envelope's three numbers, the
 * write answers and their refusals. An lb-bot from before asks sends no `state` (Ruling 17: today's
 * behaviour) and no `asksNeedApproval` (Ruling 14: read false, today's wording).
 */
class WishlistAsksTest {
	private fun read(raw: String): LbWishlist = lbWireJson.decodeFromString(LbWishlist.serializer(), raw)

	@Test
	fun anOldLbBotsBodyDecodesAsTodays() {
		val old = read(
			"""{"ok":true,"wishlist":[{"rgid":"r1","artist":"A","title":"T","addedAt":10.0,"lastTriedAt":0,
			"attempts":2,"lastReason":"nobody"}],"total":1,"intervalSeconds":21600.0,"cooldownSeconds":43200.0}"""
		)
		assertFalse(old.asksNeedApproval, "absent reads false: an older lb-bot keeps today's wording")
		assertEquals(20, old.asksWaitingMax)
		assertEquals(0, old.asksWaiting)
		val row = old.wishlist.single()
		assertEquals(WishlistState.WANTED, row.asksState)
		assertTrue(row.fromBeforeAsks, "no state at all is an lb-bot from before asks")
		assertFalse(row.mine)
		assertEquals("", row.note)
		assertEquals(emptyList(), row.askers)
		assertEquals(2, row.attempts)
	}

	@Test
	fun anAdminsBodyCarriesTheNames() {
		val admin = read(
			"""{"wishlist":[
			{"rgid":"a1","artist":"A","title":"Asked","addedAt":30.0,"lastTriedAt":0,"attempts":0,"lastReason":"",
			 "state":"asked","mine":false,"askedAt":0,"note":"","addedBy":"bob",
			 "askers":[{"user":"bob","askedAt":5.0},{"user":"carol","askedAt":6.5}],"decidedBy":"","decidedAt":0},
			{"rgid":"d1","artist":"B","title":"Declined","addedAt":20.0,"state":"declined","mine":true,"askedAt":4.0,
			 "note":"Already on vinyl","addedBy":"ann","askers":[],"decidedBy":"ann","decidedAt":9.0}],
			"total":2,"intervalSeconds":21600.0,"cooldownSeconds":43200.0,
			"asksNeedApproval":true,"asksWaitingMax":20,"asksWaiting":1}"""
		)
		assertTrue(admin.asksNeedApproval)
		assertEquals(1, admin.asksWaiting)
		val (asked, declined) = admin.wishlist
		assertEquals(WishlistState.ASKED, asked.asksState)
		assertFalse(asked.fromBeforeAsks)
		assertEquals(listOf(LbWishlistAsker("bob", 5.0), LbWishlistAsker("carol", 6.5)), asked.askers)
		assertEquals("bob", asked.addedBy)
		assertEquals(WishlistState.DECLINED, declined.asksState)
		assertTrue(declined.mine)
		assertEquals(4.0, declined.askedAt)
		assertEquals("Already on vinyl", declined.note)
		assertEquals("ann", declined.decidedBy)
		assertEquals(9.0, declined.decidedAt)
	}

	@Test
	fun aNonAdminsBodyHasNoNames() {
		val bob = read(
			"""{"wishlist":[{"rgid":"a1","state":"asked","mine":true,"askedAt":7.0,"note":""}],
			"asksNeedApproval":true,"asksWaitingMax":20,"asksWaiting":1}"""
		)
		val row = bob.wishlist.single()
		assertEquals(WishlistState.ASKED, row.asksState)
		assertTrue(row.mine)
		assertEquals("", row.addedBy)
		assertEquals(emptyList(), row.askers)
		assertEquals("", row.decidedBy)
	}

	@Test
	fun aStateTheAppDoesNotKnowReadsWanted() {
		val row = read("""{"wishlist":[{"rgid":"x","state":"maybe"},{"rgid":"y","state":null}]}""").wishlist
		assertEquals(WishlistState.WANTED, row[0].asksState)
		assertFalse(row[0].fromBeforeAsks, "a state was sent: this lb-bot knows asks")
		assertEquals(WishlistState.WANTED, row[1].asksState)
	}

	// --- writes -----------------------------------------------------------------------------------

	private val askedAnswer = """{"ok":true,"added":true,"rgid":"r1","state":"asked",
		"wishlist":[{"rgid":"r1","state":"asked","mine":true,"askedAt":1.0}],"total":1,
		"asksNeedApproval":true,"asksWaitingMax":20,"asksWaiting":1}"""

	private fun answer(raw: String) = lbWireJson.decodeFromString(LbWishlistWriteAnswer.serializer(), raw)

	@Test
	fun anAddAnswerIsDoneWithItsState() {
		val write = wishlistWriteOf(LbBotManager.LbResult.Ok(answer(askedAnswer)))
		assertIs<WishlistWrite.Done>(write)
		assertEquals("asked", write.answer.state)
		assertTrue(write.answer.added)
		assertEquals(listOf("r1"), write.answer.wishlist?.map { it.rgid })
	}

	@Test
	fun theAskLimitIsARefusalWithLbBotsSentence() {
		val sentence = "You have 20 albums waiting for an admin. Withdraw one or wait for an answer."
		val write = wishlistWriteOf(
			LbBotManager.LbResult.Failed(lbFailureOf(409, """{"code":"asks_limit","error":"$sentence"}"""))
		)
		assertEquals(WishlistWrite.Refused(409, "asks_limit", sentence), write)
	}

	@Test
	fun notYoursAndADecideFaultAreRefusalsWithTheirCodes() {
		val notYours = wishlistWriteOf(
			LbBotManager.LbResult.Failed(
				lbFailureOf(403, """{"code":"not_yours","error":"Only the person who asked, or an admin, can remove this."}""")
			)
		)
		assertEquals(WishlistWrite.Refused(403, "not_yours", "Only the person who asked, or an admin, can remove this."), notYours)
		val fault = wishlistWriteOf(
			LbBotManager.LbResult.Failed(lbFailureOf(503, """{"code":"wishlist_decide_failed","error":"Could not save"}"""))
		)
		assertEquals(WishlistWrite.Refused(503, "wishlist_decide_failed", "Could not save"), fault)
		// The hub's own 503 (no slot) says busy and no code: a refusal with no words, said as "try again".
		val busy = wishlistWriteOf(LbBotManager.LbResult.Failed(lbFailureOf(503, """{"busy":true}""")))
		assertEquals(WishlistWrite.Refused(503, "", ""), busy)
	}

	/**
	 * Review finding 2: a write that got no answer (no network, the hub's 502 / 504, a bare 404 from a hub without the
	 * route) is said as "try again" (a refusal with no words), never silence. Only a refusal about who asks stays silent:
	 * its gate goes ([LbRefusal]).
	 */
	@Test
	fun aWriteWithNoAnswerSaysTryAgain() {
		val noWords = WishlistWrite.Refused(0, "", "")
		assertEquals(noWords, wishlistWriteOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.Unreachable("timeout"))))
		assertEquals(noWords, wishlistWriteOf(LbBotManager.LbResult.Failed(lbFailureOf(404, "{}"))))
		assertEquals(noWords, wishlistWriteOf(LbBotManager.LbResult.Failed(lbFailureOf(502, ""))))
		val gate = LbBotManager.LbError.AccessRefused(LbRefusal.ADMIN_ONLY)
		assertEquals(WishlistWrite.Failed(gate), wishlistWriteOf(LbBotManager.LbResult.Failed(gate)))
		assertEquals(
			WishlistWrite.Failed(LbBotManager.LbError.NotConfigured),
			wishlistWriteOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.NotConfigured))
		)
	}

	/** Review finding 9: decide's 404 `not_found` is lb-bot's (the row is gone), not a hub without the route. */
	@Test
	fun decidesNotFoundIsLbBotsWordsNotAnOldHub() {
		assertEquals(
			LbBotManager.LbError.Rejected(404, "Not on the wishlist", "not_found"),
			wishlistDecideFailureOf(404, """{"code":"not_found","error":"Not on the wishlist"}""")
		)
		assertNull(wishlistDecideFailureOf(404, """{"error":"unknown route"}"""), "a bare 404: the general reading")
		assertNull(wishlistDecideFailureOf(400, """{"code":"bad_decision","error":"x"}"""))
		val write = wishlistWriteOf(LbBotManager.LbResult.Failed(wishlistDecideFailureOf(404, """{"code":"not_found","error":"Gone"}""")!!))
		assertEquals(WishlistWrite.Refused(404, "not_found", "Gone"), write)
	}

	@Test
	fun anOkFalseAnswerIsARefusalInLbBotsWords() {
		val write = wishlistWriteOf(LbBotManager.LbResult.Ok(answer("""{"ok":false,"error":"Could not add"}""")))
		assertEquals(WishlistWrite.Refused(200, "", "Could not add"), write)
	}

	// --- what the app holds after a write (review finding 1 of lane D: a refusal never paints "asked") ---

	private val before = read(
		"""{"wishlist":[{"rgid":"w1","state":"wanted"}],"total":1,"asksNeedApproval":true,"asksWaitingMax":20,"asksWaiting":20}"""
	)

	@Test
	fun aRefusedAddLeavesTheListAsItWas() {
		val refusals = listOf(
			WishlistWrite.Refused(409, "asks_limit", "You have 20 albums waiting for an admin. Withdraw one or wait for an answer."),
			WishlistWrite.Refused(403, "not_yours", "x"),
			WishlistWrite.Refused(503, "wishlist_decide_failed", "x"),
			WishlistWrite.Failed(LbBotManager.LbError.Unreachable(""))
		)
		for (refusal in refusals) {
			val after = wishlistAfterWrite(before, refusal)
			assertSame(before, after, "$refusal changed the list")
			assertNull(after?.wishlist?.firstOrNull { it.rgid == "r1" }, "$refusal painted the album asked")
		}
		assertNull(wishlistAfterWrite(null, refusals.first()))
	}

	@Test
	fun aDoneWriteTakesTheAnswersListAndKeepsTheEnvelopeItDoesNotSend() {
		val added = wishlistAfterWrite(before, WishlistWrite.Done(answer(askedAnswer)))!!
		assertEquals(listOf("r1"), added.wishlist.map { it.rgid })
		assertEquals(1, added.asksWaiting)
		// remove and decide answer `wishlist` only: the switch and the numbers are kept from before.
		val removed = wishlistAfterWrite(
			before,
			WishlistWrite.Done(answer("""{"ok":true,"removed":true,"withdrawn":true,"rgid":"w1","wishlist":[]}"""))
		)!!
		assertEquals(emptyList(), removed.wishlist)
		assertTrue(removed.asksNeedApproval, "the switch is not in a remove's answer: kept")
		assertEquals(20, removed.asksWaitingMax)
		// A Done with no list at all (an lb-bot that does not echo it) changes nothing.
		assertSame(before, wishlistAfterWrite(before, WishlistWrite.Done(answer("""{"ok":true}"""))))
	}

	@Test
	fun theDecideRequestCarriesANoteOnlyWhenThereIsOne() {
		assertEquals(
			"""{"rgid":"r","decision":"approve"}""",
			lbWireJson.encodeToString(LbWishlistDecideRequest.serializer(), wishlistDecideRequest("r", WishlistDecision.APPROVE, "  "))
		)
		val long = "x".repeat(600)
		val decline = wishlistDecideRequest("r", WishlistDecision.DECLINE, "  $long ")
		assertEquals("decline", decline.decision)
		assertEquals(500, decline.note.length)
	}

	@Test
	fun attentionCountsTheAsks() {
		val counts = lbWireJson.decodeFromString(AttentionCounts.serializer(), """{"imports":1,"asks":3}""")
		assertEquals(3, counts.asks)
		assertEquals(0, lbWireJson.decodeFromString(AttentionCounts.serializer(), """{"imports":1}""").asks)
		assertEquals(0, lbWireJson.decodeFromString(AttentionCounts.serializer(), """{"asks":-2}""").asks)
	}

	// ---- Gaps and clips (2026-11-17, Task A2): a gaps ask ------------------------------------------- //

	@Test
	fun aRowWithNoKindIsAnAlbumRow() {
		val old = read("""{"wishlist":[{"rgid":"r1","state":"asked"},{"rgid":"r2","state":"asked","kind":"gaps"}]}""")
		assertEquals(listOf(WISHLIST_KIND_ALBUM, WISHLIST_KIND_GAPS), old.wishlist.map { it.kind })
		assertFalse(old.wishlist[0].isGaps, "an lb-bot from before gaps asks: every row is an album row")
		assertTrue(old.wishlist[1].isGaps)
		// A kind this app does not know reads as an album row, as an old app reads a gaps row.
		assertFalse(read("""{"wishlist":[{"rgid":"r1","kind":"tracks"}]}""").wishlist.single().isGaps)
	}

	@Test
	fun theGapAnswerCarriesItsReleaseGroupAndAnOldOneNone() {
		assertEquals("rg-1", lbWireJson.decodeFromString(LbGap.serializer(), """{"id":"g","rgid":"rg-1"}""").rgid)
		assertEquals("", lbWireJson.decodeFromString(LbGap.serializer(), """{"id":"g"}""").rgid)
	}

	@Test
	fun aGapsAddSaysSoAndAnAlbumAddIsAsBefore() {
		val gaps = lbWireJson.encodeToString(LbWishlistAddRequest.serializer(), wishlistAddRequest("rg-1", "A", "T", WISHLIST_KIND_GAPS))
		assertEquals("""{"rgid":"rg-1","artist":"A","title":"T","kind":"gaps"}""", gaps)
		val album = lbWireJson.encodeToString(LbWishlistAddRequest.serializer(), wishlistAddRequest("rg-1", "A", "T"))
		assertEquals("""{"rgid":"rg-1","artist":"A","title":"T"}""", album, "an album add's body is today's")
	}

	@Test
	fun noGapsAndOwnedInPartReReadTheGap() {
		fun refused(code: String) = wishlistWriteOf(
			LbBotManager.LbResult.Failed(lbFailureOf(409, """{"code":"$code","error":"lb-bot's words"}"""))
		)
		assertTrue(wishlistRefusalRereadsGap(refused("no_gaps")), "the gaps were filled meanwhile")
		assertTrue(wishlistRefusalRereadsGap(refused("owned_in_part")), "an album add for an album the library partly owns")
		assertFalse(wishlistRefusalRereadsGap(refused("asks_limit")))
		assertFalse(wishlistRefusalRereadsGap(WishlistWrite.Refused(0, "", "")))
		assertFalse(wishlistRefusalRereadsGap(WishlistWrite.Done(LbWishlistWriteAnswer(ok = true))))
	}

	@Test
	fun theHubSaysItPassesTheKind() {
		// Ruling 3: offered only where `welcome.features` lists it; an older hub strips the key.
		assertEquals("wishlistKind", HUB_FEATURE_WISHLIST_KIND)
		assertFalse(hubPassesWishlistKind(connected = true, features = setOf("station", "playOrder")))
		assertFalse(hubPassesWishlistKind(connected = false, features = setOf(HUB_FEATURE_WISHLIST_KIND)))
		assertTrue(hubPassesWishlistKind(connected = true, features = setOf("station", HUB_FEATURE_WISHLIST_KIND)))
	}

	// B-507: an admin's Remove of an album other people asked for says whose asks go too.

	private fun askers(vararg names: String) = names.map { LbWishlistAsker(user = it, askedAt = 1.0) }
	private val admin = WishlistReader(admin = true, known = true, account = "Ilya")

	@Test
	fun othersAskingCountsDistinctAskersButTheAdminCaseInsensitively() {
		assertEquals(2, othersAsking(askers("bob", "Bob", "alice", "ilya"), "Ilya"))
		assertEquals(1, othersAsking(askers("  Bob ", "bob"), "ilya"))
		assertEquals(0, othersAsking(askers("ilya", "ILYA"), "Ilya"))
		assertEquals(0, othersAsking(emptyList(), "Ilya"))
		// lb-bot names an asker with no name: nobody to count.
		assertEquals(0, othersAsking(askers("", "  "), "Ilya"))
		// No account known: every named asker is somebody else.
		assertEquals(2, othersAsking(askers("bob", "alice"), ""))
	}

	@Test
	fun aPendingRemoveFollowsTheListUnderIt() {
		val row = LbWishlistItem(rgid = "rg1", title = "OK Computer", askers = askers("bob", "alice", "ilya"))
		val pending = RemoveAsk("rg1", "OK Computer", 2)
		// Nothing changed: the same ask.
		assertEquals(pending, liveRemoveAsk(pending, row, admin, admin))
		// Another person asked meanwhile: the dialog states 3, not the 2 it was opened with.
		assertEquals(RemoveAsk("rg1", "OK Computer", 3), liveRemoveAsk(pending, row.copy(askers = askers("bob", "alice", "carol", "ilya")), admin, admin))
		// One of them withdrew: 1.
		assertEquals(RemoveAsk("rg1", "OK Computer", 1), liveRemoveAsk(pending, row.copy(askers = askers("bob", "ilya")), admin, admin))
		// The row is gone, or another row sits there: dismiss.
		assertNull(liveRemoveAsk(pending, null, admin, admin))
		assertNull(liveRemoveAsk(pending, row.copy(rgid = "rg2"), admin, admin))
		// Nobody else asks any more (count 0): dismiss, never "0 other people".
		assertNull(liveRemoveAsk(pending, row.copy(askers = askers("ilya")), admin, admin))
		// Another account or a lost admin role: dismiss.
		assertNull(liveRemoveAsk(pending, row, admin.copy(account = "bob"), admin))
		assertNull(liveRemoveAsk(pending, row, admin.copy(admin = false), admin))
	}

	@Test
	fun anAdminsRemoveOfOthersAsksNeedsAConfirmThatSaysHowMany() {
		val row = LbWishlistItem(rgid = "rg1", title = "OK Computer", askers = askers("bob", "alice", "ilya"))
		assertEquals(RemoveAsk("rg1", "OK Computer", 2), removeAskFor(row, admin, withdraw = false, title = "OK Computer"))
		// The admin's own ask, nobody named, a row someone else asked for read by a non-admin, a withdraw: no confirm.
		assertNull(removeAskFor(row.copy(askers = askers("ilya")), admin, withdraw = false, title = "x"))
		assertNull(removeAskFor(row.copy(askers = emptyList()), admin, withdraw = false, title = "x"))
		assertNull(removeAskFor(row, admin.copy(admin = false), withdraw = false, title = "x"))
		assertNull(removeAskFor(row, admin, withdraw = true, title = "x"))
		assertNull(removeAskFor(null, admin, withdraw = false, title = "x"))
	}

	@Test
	fun aSwipeFiresOneRemovePerGestureAndNeverWhileTheRowIsBusy() {
		assertTrue(swipeMayFireRemove(busy = false, firedThisGesture = false))
		assertFalse(swipeMayFireRemove(busy = true, firedThisGesture = false))
		assertFalse(swipeMayFireRemove(busy = false, firedThisGesture = true))
	}
}
