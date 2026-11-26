package app.worbus.domain.manager

import app.worbus.sourceFile
import app.worbus.ui.screens.follows.FollowLastLine
import app.worbus.ui.screens.follows.FollowReleaseText
import app.worbus.ui.screens.follows.FollowReleaseWord
import app.worbus.ui.screens.follows.FollowsStatus
import app.worbus.ui.screens.follows.followLastLine
import app.worbus.ui.screens.follows.followReleaseWords
import app.worbus.ui.screens.follows.followsStatus
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/*
 * Follow an artist, fix round 1 (review C1, controller Ruling 15): lb-bot's REAL bodies, not hand-written JSON.
 * `fixtures/lbbot-follows-bodies.json` was dumped by the reviewer from lb-bot 69f5561's own test harness
 * (`_FollowsCase`, review-scratch/dump_bodies.py): bob (a non-admin) follows A with adding on and C without, a feed
 * with an upcoming, an added (an ask), a co-credit and an owned release; dave at the asks limit; a failed pass after.
 * Python writes `86400.0` and float times; every number here is decoded leniently and reaches its UI state.
 */
class FollowsRealBodiesTest {
	private val bodies: JsonObject =
		lbWireJson.parseToJsonElement(sourceFile("src/androidHostTest/fixtures/lbbot-follows-bodies.json").readText()).jsonObject

	private fun body(name: String): String = bodies.getValue(name).toString()

	private fun read(name: String): LbFollows {
		val answer = followsAnswerOf(body(name))
		assertNotNull(answer, "lb-bot's $name body did not decode on the read path")
		return answer
	}

	@Test
	fun everyFollowsBodyDecodesOnTheReadPath() {
		for (name in listOf("bob", "dave", "admin_empty")) {
			val answer = read(name)
			assertEquals(86400.0, answer.intervalSeconds)
			assertEquals(500, answer.limit)
		}
	}

	@Test
	fun bobsBodyReachesEveryState() {
		val bob = read("bob")
		assertEquals(listOf("Band C", "Band A"), bob.follows.map { it.name }, "newest first, as lb-bot sends")
		assertTrue(bob.follows.all { it.followedAt > 1.7e9 }, "followedAt is a float of seconds")
		assertEquals(FollowAutoMeans.ASK, bob.autoMeansOf, "a non-admin with approval on")
		assertEquals(FollowSwitchLine.ASK, followSwitchLine(bob))
		// The failed pass after the good one: the status line names when.
		val failedAt = assertNotNull(bob.lastErrorAt)
		assertEquals(FollowsStatus.Failed(failedAt), followsStatus(bob))
		assertEquals("timed out", bob.lastError)
		// The follows' last lines.
		assertEquals(FollowLastLine.Out("2026-11-23", "Title rg-co"), followLastLine(bob.follows[0].last))
		assertEquals(FollowLastLine.Coming("2026-11-28", "Title rg-up"), followLastLine(bob.follows[1].last))
		// The releases, in lb-bot's order, each in its words.
		val words = bob.releases.associate { it.rgid to followReleaseWords(it, null) }
		assertEquals(FollowReleaseText(FollowReleaseWord.COMING), words["rg-up"])
		assertEquals(FollowReleaseText(FollowReleaseWord.ON_WISHLIST), words["rg-add"])
		assertEquals(FollowReleaseText(FollowReleaseWord.ASKED_FOR), followReleaseWords(bob.releases[1], WishlistState.ASKED))
		assertEquals(FollowReleaseText(FollowReleaseWord.OUT), words["rg-co"], "a co-credit is shown, not added")
		assertEquals(FollowReleaseWord.IN_LIBRARY, words["rg-held"]?.word)
		// The followed set marks a Fresh co-credit row, whatever the case of its MBIDs.
		val followed = followedMbids(bob)
		val coCredit = LbFreshRelease(
			releaseName = "Title rg-co",
			artistMbids = listOf("BBBBBBBB-2222-4222-8222-000000000002", "CCCCCCCC-3333-4333-8333-000000000003")
		)
		assertTrue(isFollowed(coCredit, followed))
		// The artist page's control finds the follow under another case.
		val chip = followChipState(true, "AAAAAAAA-1111-4111-8111-000000000001", bob, readFailed = false, available = true, reading = false)
		assertIs<FollowChipState.Shown>(chip)
		assertTrue(chip.following)
		assertTrue(chip.follow?.auto == true)
	}

	@Test
	fun anAddedReleasesCodeIsNeverShown() {
		// dave's add found the row there: lb-bot's note is the code `already_on_list`.
		val dave = read("dave")
		val added = dave.releases.single { it.rgid == "rg-add" }
		assertEquals("already_on_list", added.note)
		assertEquals(FollowReleaseText(FollowReleaseWord.ON_WISHLIST), followReleaseWords(added, null))
	}

	@Test
	fun theWriteEchoDecodes() {
		val write = followWriteOf(
			LbBotManager.LbResult.Ok(lbWireJson.decodeFromString(LbFollows.serializer(), body("write")))
		)
		assertIs<FollowWrite.Done>(write)
		assertTrue(write.follows.ok)
		assertEquals("bbbbbbbb-2222-4222-8222-000000000002", write.follows.followed)
		assertEquals(3, write.follows.follows.size)
		assertEquals(null, write.follows.follows[0].last)
	}

	@Test
	fun theWishlistBodiesSayWhyAFollowAddedARow() {
		val bob = lbWireJson.decodeFromString(LbWishlist.serializer(), body("wishlist_bob")).wishlist.single()
		assertTrue(bob.viaFollow)
		assertEquals(WishlistFollowLine.Mine, wishlistFollowLine(bob, me = "bob"))
		val admin = lbWireJson.decodeFromString(LbWishlist.serializer(), body("wishlist_admin")).wishlist
		val made = admin.single { it.rgid == "rg-add" }
		assertEquals(WishlistFollowLine.For("bob"), wishlistFollowLine(made, me = "admin"))
		assertTrue(admin.filter { it.rgid != "rg-add" }.all { wishlistFollowLine(it, me = "admin") == null })
	}
}
