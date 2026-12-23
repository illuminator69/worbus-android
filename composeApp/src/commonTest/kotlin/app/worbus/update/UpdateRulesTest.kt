package app.worbus.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Update popups (I-086): the same rules and reasons as the desktop's update-rules.ts. */
class UpdateRulesTest {

	private fun releaseJson(
		tag: String = "v0.9.1",
		draft: Boolean = false,
		prerelease: Boolean = false
	) = """{"tag_name":"$tag","html_url":"https://example.test/r","body":"notes","draft":$draft,""" +
		""""prerelease":$prerelease,"assets":[{"name":"Worbus-v0.9.1.apk","size":38000000,""" +
		""""browser_download_url":"https://example.test/a.apk"}],"author":{"login":"x"}}"""

	private fun answer(
		status: Int = 200,
		body: String = releaseJson(),
		current: String = "0.9.0",
		skipped: String = "",
		manual: Boolean = false
	) = updateAnswerOf(status, body, current, skipped, manual)

	@Test
	fun versionsCompareNumericallyPerPart() {
		assertTrue(isNewer("v0.10.0", "0.9.0"))
		assertTrue(isNewer("1.0.0", "0.99.99"))
		assertFalse(isNewer("0.9.0", "v0.9.0"))
		assertFalse(isNewer("0.9.0", "0.9.1"))
	}

	@Test
	fun oddTagsAreUnparseableAndNeverNewer() {
		assertNull(parseVersion("0.9.1-rc1"))
		assertNull(parseVersion("0.9"))
		assertNull(parseVersion("v 0.9.1"))
		assertNull(parseVersion("0.9.1.2"))
		assertNull(parseVersion("99999999999.0.0"))
		assertEquals(Triple(0, 10, 0), parseVersion("v0.10.0"))
		assertFalse(isNewer("0.9.1-rc1", "0.9.0"))
	}

	@Test
	fun rateLimitedAndOtherStatusesFailInWords() {
		assertEquals(UpdateAnswer.Failed("GitHub rate limit, try later"), answer(status = 403))
		assertEquals(UpdateAnswer.Failed("GitHub rate limit, try later"), answer(status = 429))
		assertEquals(UpdateAnswer.Failed("GitHub answered 404"), answer(status = 404))
		assertEquals(UpdateAnswer.Failed("GitHub answered 500"), answer(status = 500))
	}

	@Test
	fun unreadableBodiesFailNeverSayLatest() {
		for (body in listOf("[]", "{}", "null", "", "<html>", """{"tag_name":5}""")) {
			assertEquals(UpdateAnswer.Failed("Unreadable answer from GitHub"), answer(body = body), body)
		}
	}

	@Test
	fun aBadTagFailsWithTheTag() {
		assertEquals(UpdateAnswer.Failed("Unreadable version 0.9.1-rc1"), answer(body = releaseJson(tag = "0.9.1-rc1")))
	}

	@Test
	fun draftsAndPrereleasesAreNotOffered() {
		assertEquals(UpdateAnswer.None("0.9.0"), answer(body = releaseJson(draft = true)))
		assertEquals(UpdateAnswer.None("0.9.0"), answer(body = releaseJson(prerelease = true)))
	}

	@Test
	fun aNewerReleaseIsAvailableWithItsAssets() {
		val a = assertIs<UpdateAnswer.Available>(answer())
		assertEquals("v0.9.1", a.release.tag)
		assertEquals("0.9.0", a.current)
		assertEquals(38_000_000L, a.release.assets.single().size)
		assertEquals(UpdateAnswer.None("0.9.1"), answer(current = "0.9.1"))
	}

	@Test
	fun skipHoldsOnlyForAutomaticChecks() {
		assertEquals(UpdateAnswer.None("0.9.0"), answer(skipped = "0.9.1"))
		assertIs<UpdateAnswer.Available>(answer(skipped = "0.9.1", manual = true))
		assertIs<UpdateAnswer.Available>(answer(skipped = "0.9.0"))
	}

	@Test
	fun theApkAssetIsTheVersionedApkOnly() {
		val release = GitHubRelease(
			tag = "v0.9.1", url = "u", assets = listOf(
				ReleaseAsset("Worbus-v0.9.1.apk.sig", 10, "s"),
				ReleaseAsset("SHA256SUMS", 100, "sums"),
				ReleaseAsset("Worbus-v0.9.1.apk", 38_000_000, "apk")
			)
		)
		assertEquals("apk", apkAssetOf(release)?.url)
		assertEquals("sums", sumsAssetOf(release)?.url)
		assertNull(apkAssetOf(release.copy(assets = listOf(ReleaseAsset("Worbus.apk", 1, "x")))))
		assertNull(sumsAssetOf(release.copy(assets = emptyList())))
	}

	@Test
	fun sha256ForFindsTheNamedLine() {
		val hex = "AB".repeat(32)
		val sums = "${"0".repeat(64)}  Worbus-v0.9.1.apk.sig\n$hex  Worbus-v0.9.1.apk\n"
		assertEquals("ab".repeat(32), sha256For(sums, "Worbus-v0.9.1.apk"))
		assertEquals("ab".repeat(32), sha256For("$hex *Worbus-v0.9.1.apk", "Worbus-v0.9.1.apk"))
		assertNull(sha256For(sums, "Worbus-v0.9.2.apk"))
		assertNull(sha256For("xyz  Worbus-v0.9.1.apk", "Worbus-v0.9.1.apk"))
	}

	@Test
	fun dueOnceADay() {
		val day = 24L * 60 * 60 * 1000
		assertTrue(dueForCheck(0L, 5 * day))
		assertFalse(dueForCheck(5 * day, 5 * day + 23 * 60 * 60 * 1000))
		assertTrue(dueForCheck(5 * day, 6 * day))
	}

	@Test
	fun theFeedIsTheForkUnlessADebugBuildHasAnOverride() {
		assertEquals("https://api.github.com", updateFeedBase(debugBuild = false, feedOverride = "http://127.0.0.1:4891"))
		assertEquals("https://api.github.com", updateFeedBase(debugBuild = true, feedOverride = ""))
		assertEquals("http://127.0.0.1:4891", updateFeedBase(debugBuild = true, feedOverride = "http://127.0.0.1:4891/"))
		assertEquals(
			"https://api.github.com/repos/illuminator69/worbus-android/releases/latest",
			latestReleaseUrl(updateFeedBase(debugBuild = false, feedOverride = ""))
		)
	}
	private val sha = "ab".repeat(32)

	@Test
	fun sizeMismatchIsIncomplete() {
		assertEquals(Verdict.Bad("incomplete download"), verifyDownload(38_000_000, 37_999_999, sha, sha))
		// The size is checked before the sum: a short file with no sum published is still "incomplete".
		assertEquals(Verdict.Bad("incomplete download"), verifyDownload(38_000_000, 10, null, sha))
	}

	@Test
	fun missingSumIsRefused() {
		assertEquals(Verdict.Bad("no checksum published"), verifyDownload(38_000_000, 38_000_000, null, sha))
	}

	@Test
	fun wrongSumIsRefused() {
		assertEquals(Verdict.Bad("checksum does not match"), verifyDownload(38_000_000, 38_000_000, "cd".repeat(32), sha))
	}

	@Test
	fun allGoodIsOk() {
		assertEquals(Verdict.Ok, verifyDownload(38_000_000, 38_000_000, sha, sha))
		assertEquals(Verdict.Ok, verifyDownload(38_000_000, 38_000_000, sha.uppercase(), sha))
	}
}
