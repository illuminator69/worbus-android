package app.worbus.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Update popups (I-086). Pure rules, the same as the desktop's update-rules.ts, so a host test runs
// them without a device. The fork is the only feed: upstream's releases carry another key.

const val FORK_RELEASES_PATH = "/repos/illuminator69/worbus-android/releases/latest"
const val GITHUB_API = "https://api.github.com"

/** The fork's latest release, as release builds ask for it. */
const val UPDATE_CHECK_URL = GITHUB_API + FORK_RELEASES_PATH

const val CHECK_INTERVAL_MS = 24L * 60 * 60 * 1000

@Serializable
data class ReleaseAsset(
	val name: String,
	val size: Long,
	@SerialName("browser_download_url") val url: String
)

@Serializable
data class GitHubRelease(
	@SerialName("tag_name") val tag: String,
	@SerialName("html_url") val url: String,
	val body: String = "",
	val draft: Boolean = false,
	val prerelease: Boolean = false,
	val assets: List<ReleaseAsset> = emptyList()
)

sealed interface UpdateAnswer {
	data class Available(val release: GitHubRelease, val current: String) : UpdateAnswer
	data class None(val current: String) : UpdateAnswer
	data class Failed(val reason: String) : UpdateAnswer
	data object Off : UpdateAnswer
}

private val VERSION = Regex("""^v?(\d+)\.(\d+)\.(\d+)$""")
private val APK = Regex("""^Worbus-v\d+\.\d+\.\d+\.apk$""")
private val SUM_LINE = Regex("""^([0-9a-fA-F]{64}) [ *](.+)$""")
private val json = Json { ignoreUnknownKeys = true }

/** `v1.2.3` or `1.2.3`; anything else (a `-rc1`, two parts, spaces, an overflow) is null and never offered. */
fun parseVersion(tag: String): Triple<Int, Int, Int>? {
	val m = VERSION.matchEntire(tag) ?: return null
	val (a, b, c) = m.destructured
	return Triple(a.toIntOrNull() ?: return null, b.toIntOrNull() ?: return null, c.toIntOrNull() ?: return null)
}

fun isNewer(latest: String, current: String): Boolean {
	val a = parseVersion(latest) ?: return false
	val b = parseVersion(current) ?: return false
	return compareValuesBy(a, b, { it.first }, { it.second }, { it.third }) > 0
}

/** Release builds ask; F-Droid never; a debug build only when built with a stand-in feed. */
fun updateChecksOffered(fdroid: Boolean, debugBuild: Boolean, feedOverride: String): Boolean =
	!fdroid && (!debugBuild || feedOverride.isNotEmpty())

/** GitHub, or a debug build's stand-in (`-Pworbus.updateFeed`). A release build ignores the override. */
fun updateFeedBase(debugBuild: Boolean, feedOverride: String): String =
	if (debugBuild && feedOverride.isNotEmpty()) feedOverride.trimEnd('/') else GITHUB_API

fun latestReleaseUrl(feedBase: String): String = feedBase + FORK_RELEASES_PATH

fun apkAssetOf(release: GitHubRelease): ReleaseAsset? = release.assets.firstOrNull { APK.matches(it.name) }

fun sumsAssetOf(release: GitHubRelease): ReleaseAsset? = release.assets.firstOrNull { it.name == "SHA256SUMS" }

/** The lower-cased SHA-256 that a `sha256sum` file gives [fileName], or null when it names none. */
fun sha256For(sums: String, fileName: String): String? =
	sums.lineSequence()
		.mapNotNull { SUM_LINE.matchEntire(it.trim()) }
		.firstOrNull { it.groupValues[2] == fileName }
		?.groupValues?.get(1)?.lowercase()

/** GitHub's `releases/latest` answer, turned into what the sheet may offer. Skip holds for automatic checks only. */
fun updateAnswerOf(status: Int, body: String, current: String, skipped: String, manual: Boolean): UpdateAnswer {
	if (status == 403 || status == 429) return UpdateAnswer.Failed("GitHub rate limit, try later")
	if (status != 200) return UpdateAnswer.Failed("GitHub answered $status")
	val release = try {
		json.decodeFromString<GitHubRelease>(body)
	} catch (_: Exception) {
		return UpdateAnswer.Failed("Unreadable answer from GitHub")
	}
	if (release.draft || release.prerelease) return UpdateAnswer.None(current)
	if (parseVersion(release.tag) == null) return UpdateAnswer.Failed("Unreadable version ${release.tag}")
	if (!isNewer(release.tag, current)) return UpdateAnswer.None(current)
	if (!manual && skipped == release.tag.removePrefix("v")) return UpdateAnswer.None(current)
	return UpdateAnswer.Available(release, current)
}

/** 0 = never checked. */
fun dueForCheck(lastCheckMs: Long, nowMs: Long): Boolean =
	lastCheckMs == 0L || nowMs - lastCheckMs >= CHECK_INTERVAL_MS

sealed interface Verdict {
	data object Ok : Verdict
	data class Bad(val reason: String) : Verdict
}

/**
 * Whether a downloaded APK may go on to the signing-key check: the release's size, then a published
 * SHA256SUMS line that matches. A release without one is refused, never installed unverified.
 */
fun verifyDownload(expectedSize: Long, gotSize: Long, expectedSha: String?, gotSha: String): Verdict = when {
	gotSize != expectedSize -> Verdict.Bad("incomplete download")
	expectedSha == null -> Verdict.Bad("no checksum published")
	!expectedSha.equals(gotSha, ignoreCase = true) -> Verdict.Bad("checksum does not match")
	else -> Verdict.Ok
}
