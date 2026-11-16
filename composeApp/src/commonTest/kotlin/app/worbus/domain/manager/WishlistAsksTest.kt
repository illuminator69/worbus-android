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
		assertTrue((write as WishlistWrite.Refused).isAsksLimit)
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
		assertIs<WishlistWrite.Refused>(fault)
		assertTrue(fault.tryAgain, "a server fault on decide: try again")
		// The hub's own 503 (no slot) says busy and no code: also try again.
		val busy = wishlistWriteOf(LbBotManager.LbResult.Failed(lbFailureOf(503, """{"busy":true}""")))
		assertIs<WishlistWrite.Refused>(busy)
		assertTrue(busy.tryAgain)
		assertFalse((notYours as WishlistWrite.Refused).tryAgain)
	}

	@Test
	fun nothingAnsweredIsAFailureNotARefusal() {
		val write = wishlistWriteOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.Unreachable("timeout")))
		assertEquals(WishlistWrite.Failed(LbBotManager.LbError.Unreachable("timeout")), write)
		assertIs<WishlistWrite.Failed>(wishlistWriteOf(LbBotManager.LbResult.Failed(lbFailureOf(404, "{}"))))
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
}
