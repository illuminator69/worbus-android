package app.worbus.domain.manager

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Discovery stage 3, follow an artist (I-007), Task A1: `GET /lb/follows` and its two writes, read the way
 * the manager reads them (lbWireJson), the route gate, and the pure "is this Fresh row followed" rule.
 * The contract is the plan's §"The contract" plus its later changes (`lastErrorAt`, `viaFollow` narrowed).
 */
class FollowsTest {
	private fun read(raw: String): LbFollows = lbWireJson.decodeFromString(LbFollows.serializer(), raw)

	private val full = """{"follows":[
		{"mbid":"aaaaaaaa-0000-0000-0000-000000000001","name":"Band A","types":["Album","EP"],"auto":true,
		 "followedAt":1764000000.5,"artistId":"nd-a",
		 "last":{"rgid":"rg-1","title":"New One","releaseDate":"2026-12-01","type":"Album","state":"upcoming"}},
		{"mbid":"aaaaaaaa-0000-0000-0000-000000000002","name":"Band B","types":["Single"],"auto":false,
		 "followedAt":1763000000,"artistId":"","last":null}],
		"releases":[
		{"rgid":"rg-1","artistMbid":"aaaaaaaa-0000-0000-0000-000000000001","title":"New One","artist":"Band A",
		 "releaseDate":"2026-12-01","type":"Album","coverUrl":"https://coverartarchive.org/release-group/rg-1/front-250",
		 "state":"upcoming","note":""},
		{"rgid":"rg-2","artistMbid":"aaaaaaaa-0000-0000-0000-000000000001","title":"Waits","artist":"Band A",
		 "releaseDate":"2026-11-20","type":"EP","coverUrl":"","state":"waiting","note":"Couldn't read the library."},
		{"rgid":"rg-3","artistMbid":"aaaaaaaa-0000-0000-0000-000000000001","title":"Odd","artist":"Band A",
		 "releaseDate":"2026-11-10","type":"Album","coverUrl":"","state":"something-new","note":""}],
		"max":500,"checkedAt":1764100000.25,"lastError":"ListenBrainz timed out","lastErrorAt":1764090000,
		"autoAddOn":false,"autoMeans":"list","intervalSeconds":86400.0}"""

	@Test
	fun aFullBodyDecodes() {
		val body = read(full)
		assertEquals(2, body.follows.size)
		val a = body.follows[0]
		assertEquals("aaaaaaaa-0000-0000-0000-000000000001", a.mbid)
		assertEquals("Band A", a.name)
		assertEquals(listOf("Album", "EP"), a.types)
		assertTrue(a.auto)
		assertEquals(1764000000.5, a.followedAt)
		assertEquals("nd-a", a.artistId)
		assertEquals(FollowReleaseState.UPCOMING, a.last?.releaseState)
		assertEquals("New One", a.last?.title)
		assertNull(body.follows[1].last)
		assertEquals(listOf("Single"), body.follows[1].types)
		assertEquals(3, body.releases.size)
		assertEquals(FollowReleaseState.WAITING, body.releases[1].releaseState)
		assertEquals("Couldn't read the library.", body.releases[1].note)
		assertEquals(500, body.limit)
		assertEquals(1764100000.25, body.checkedAt)
		assertEquals("ListenBrainz timed out", body.lastError)
		assertEquals(1764090000.0, body.lastErrorAt)
		assertFalse(body.autoAddOn)
		assertEquals(FollowAutoMeans.LIST, body.autoMeansOf)
		assertEquals(86400.0, body.intervalSeconds)
	}

	@Test
	fun everyNumberIsReadLeniently() {
		// Review C1 / Ruling 15: lb-bot is Python; an integer, a float or a quoted number all read, and a value that
		// is not a number reads as the field's absence instead of failing the whole body.
		val ints = read("""{"follows":[{"mbid":"m","followedAt":1764000000}],"max":500,"checkedAt":1764000000,
			"lastErrorAt":1764000001,"intervalSeconds":86400}""")
		assertEquals(1764000000.0, ints.follows.single().followedAt)
		assertEquals(500, ints.limit)
		assertEquals(1764000000.0, ints.checkedAt)
		assertEquals(1764000001.0, ints.lastErrorAt)
		assertEquals(86400.0, ints.intervalSeconds)
		val odd = read("""{"follows":[{"mbid":"m","followedAt":"1764000000.5"}],"max":"500.0","checkedAt":"soon",
			"lastErrorAt":null,"intervalSeconds":true}""")
		assertEquals(1764000000.5, odd.follows.single().followedAt)
		assertEquals(500, odd.limit)
		assertNull(odd.checkedAt)
		assertNull(odd.lastErrorAt)
		assertEquals(0.0, odd.intervalSeconds)
		assertEquals(500, read("""{"follows":[],"max":0}""").limit, "a cap that is not positive reads lb-bot's 500")
	}

	@Test
	fun anUnknownStateReadsOut() {
		assertEquals(FollowReleaseState.OUT, read(full).releases[2].releaseState)
		assertEquals(FollowReleaseState.OUT, followReleaseStateOf(""))
		assertEquals(
			listOf(
				FollowReleaseState.UPCOMING, FollowReleaseState.OUT, FollowReleaseState.WAITING,
				FollowReleaseState.ADDED, FollowReleaseState.REMOVED, FollowReleaseState.OWNED
			),
			listOf("upcoming", "out", "waiting", "added", "removed", "owned").map(::followReleaseStateOf)
		)
	}

	@Test
	fun aNonAdminsBodyDecodesWithItsOwnMeaning() {
		// A non-admin with approval on: turning adding on would ask. Nothing in the body names anybody else.
		val body = read(
			"""{"follows":[],"releases":[],"max":500,"checkedAt":null,"lastError":"","lastErrorAt":null,
			"autoAddOn":true,"autoMeans":"ask","intervalSeconds":86400}"""
		)
		assertEquals(FollowAutoMeans.ASK, body.autoMeansOf)
		assertNull(body.checkedAt)
		assertNull(body.lastErrorAt)
		assertTrue(body.autoAddOn)
		assertTrue(body.follows.isEmpty())
	}

	@Test
	fun absentKeysReadAsTheContractsDefaults() {
		val body = read("""{"follows":[{"mbid":"m"}]}""")
		assertTrue(body.autoAddOn, "absent autoAddOn reads on")
		assertEquals(FollowAutoMeans.ADD, body.autoMeansOf, "absent autoMeans reads add")
		assertEquals(500, body.limit)
		assertEquals(listOf("Album", "EP"), body.follows.single().types)
		assertFalse(body.follows.single().auto)
		assertEquals(FollowAutoMeans.ADD, followAutoMeansOf("whatever"))
	}

	@Test
	fun anOlderLbBotsCodeLess404IsAnOlderServer() {
		assertEquals(LbBotManager.LbError.RouteUnknown, followFailureOf(404, """{"error":"not found"}"""))
		assertEquals(LbBotManager.LbError.RouteUnknown, followFailureOf(405, ""))
		assertEquals(FollowsRead.Older, followsReadOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.RouteUnknown)))
		// A refusal with lb-bot's code is not "older": it is lb-bot saying no.
		assertNull(followFailureOf(404, """{"error":"gone","code":"not_found"}"""))
		assertNull(followFailureOf(409, """{"error":"x","code":"follows_limit"}"""))
		assertEquals(
			FollowsRead.Unavailable,
			followsReadOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.Busy))
		)
		val ok = followsReadOf(LbBotManager.LbResult.Ok(read(full)))
		assertIs<FollowsRead.Answer>(ok)
		assertEquals(2, ok.follows.follows.size)
	}

	@Test
	fun writesReadAsDoneRefusedOrFailed() {
		val done = followWriteOf(LbBotManager.LbResult.Ok(read(full)))
		assertIs<FollowWrite.Done>(done)
		val limit = followWriteOf(
			LbBotManager.LbResult.Failed(
				LbBotManager.LbError.Rejected(409, "You follow 500 artists. Unfollow one first.", "follows_limit")
			)
		)
		assertEquals(FollowWrite.Refused(409, "follows_limit", "You follow 500 artists. Unfollow one first."), limit)
		assertEquals(
			FollowWrite.Failed(LbBotManager.LbError.RouteUnknown),
			followWriteOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.RouteUnknown))
		)
		assertEquals(
			FollowWrite.Failed(LbBotManager.LbError.Busy),
			followWriteOf(LbBotManager.LbResult.Failed(LbBotManager.LbError.Busy))
		)
	}

	@Test
	fun writeBodiesSendOnlyTheKeysGiven() {
		fun enc(request: LbFollowRequest): JsonObject =
			Json.parseToJsonElement(lbWireJson.encodeToString(LbFollowRequest.serializer(), request)).jsonObject
		assertEquals(setOf("mbid", "name"), enc(followRequest("m", "Band")).keys)
		assertEquals(setOf("mbid", "types"), enc(updateFollowRequest("m", types = listOf("Album"))).keys)
		assertEquals(setOf("mbid", "auto"), enc(updateFollowRequest("m", auto = false)).keys)
		assertEquals("false", enc(updateFollowRequest("m", auto = false))["auto"].toString())
		// A name longer than lb-bot keeps is cut here too.
		assertEquals(200, followRequest("m", "x".repeat(300)).name?.length)
	}

	@Test
	fun theRoutesMustBeNamedAndNotFoundMissing() {
		val all = listOf("GET /lb/follows", "POST /lb/follows", "POST /lb/follows/remove")
		assertTrue(followRoutesAnnounced(all, proxyOff = false, missing = false))
		assertFalse(followRoutesAnnounced(emptyList(), proxyOff = false, missing = false), "an empty advert is not capable")
		assertFalse(followRoutesAnnounced(all.take(2), proxyOff = false, missing = false))
		assertFalse(followRoutesAnnounced(all, proxyOff = true, missing = false))
		assertFalse(followRoutesAnnounced(all, proxyOff = false, missing = true), "a code-less 404 hides it until the next advert")
	}

	@Test
	fun aFreshRowIsFollowedWhenAnyOfItsArtistsIs() {
		val set = followedMbids(read(full))
		assertEquals(setOf("aaaaaaaa-0000-0000-0000-000000000001", "aaaaaaaa-0000-0000-0000-000000000002"), set)
		val lead = LbFreshRelease(releaseName = "x", artistMbids = listOf("AAAAAAAA-0000-0000-0000-000000000001"))
		val coCredit = LbFreshRelease(releaseName = "y", artistMbids = listOf("other", "aaaaaaaa-0000-0000-0000-000000000002"))
		val stranger = LbFreshRelease(releaseName = "z", artistMbids = listOf("other"))
		assertTrue(isFollowed(lead, set), "case does not matter")
		assertTrue(isFollowed(coCredit, set), "a collaboration shows under Following (Ruling 6)")
		assertFalse(isFollowed(stranger, set))
		assertFalse(isFollowed(LbFreshRelease(releaseName = "none"), set))
		assertFalse(isFollowed(lead, emptySet()))
		assertEquals(emptySet(), followedMbids(null))
		assertEquals(emptySet(), followedMbids(read("""{"follows":[{"mbid":" "}]}""")))
	}

	@Test
	fun aWishlistRowSaysWhetherAFollowAddedIt() {
		val rows = lbWireJson.decodeFromString(
			LbWishlist.serializer(),
			"""{"wishlist":[{"rgid":"r1","viaFollow":true},{"rgid":"r2"}]}"""
		).wishlist
		assertTrue(rows[0].viaFollow)
		assertFalse(rows[1].viaFollow, "an older lb-bot sends nothing: false")
	}
}
