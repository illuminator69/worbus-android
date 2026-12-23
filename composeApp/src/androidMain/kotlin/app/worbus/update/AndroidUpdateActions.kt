package app.worbus.update

import android.content.Context
import android.content.pm.ApplicationInfo
import app.worbus.domain.manager.PreferenceManager
import app.worbus.generated.BuildInfo
import app.worbus.util.Logger
import app.worbus.util.userAgent
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.UserAgent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Download, the three checks and the installer, for the update sheet (I-086). */
class AndroidUpdateActions(private val context: Context) : UpdateActions {
	private val downloader = ApkDownloader(context.cacheDir)

	override suspend fun clear() = withContext(Dispatchers.IO) { downloader.clear() }

	override fun resumePendingInstall(): Boolean = ApkInstaller.resumePending(context)

	override suspend fun fetchVerified(
		release: GitHubRelease,
		onPercent: (Int) -> Unit,
		onVerifying: () -> Unit
	): String {
		val apk = apkAssetOf(release) ?: throw UpdateProblem("no APK in this release", retry = false)
		val got = try {
			downloader.download(apk, onPercent)
		} catch (e: DownloadFailed) {
			throw UpdateProblem(e.reason, retry = true)
		}
		onVerifying()
		try {
			val sums = sumsAssetOf(release)?.let { asset ->
				try {
					fetchText(asset.url)
				} catch (e: DownloadFailed) {
					throw UpdateProblem(e.reason, retry = true)
				}
			}
			val verdict = verifyDownload(apk.size, got.file.length(), sums?.let { sha256For(it, apk.name) }, got.sha256)
			if (verdict is Verdict.Bad) throw UpdateProblem(verdict.reason, retry = verdict.reason == "incomplete download")
			val certs = withContext(Dispatchers.IO) { signingCertsOf(context, got.file) }
			if (certs == null || certs != installedSigningCerts(context)) {
				throw UpdateProblem("signed with a different key", retry = false)
			}
			return got.file.path
		} catch (e: Throwable) {
			got.file.delete()
			throw e
		}
	}

	override fun canInstall() = ApkInstaller.canInstall(context)

	override fun openPermissionPage() = ApkInstaller.openPermissionPage(context)

	override suspend fun install(path: String) = ApkInstaller.install(context, java.io.File(path))

	/** SHA256SUMS: a few lines, read whole with the same timeouts as the APK. */
	private suspend fun fetchText(url: String): String = withContext(Dispatchers.IO) {
		val connection = try {
			(URL(url).openConnection() as HttpURLConnection).apply {
				connectTimeout = 15_000
				readTimeout = 30_000
				setRequestProperty("Accept-Encoding", "identity")
			}
		} catch (e: IOException) {
			throw DownloadFailed("no network", e)
		}
		try {
			val status = try {
				connection.responseCode
			} catch (e: IOException) {
				throw DownloadFailed("no network", e)
			}
			if (status != 200) throw DownloadFailed("GitHub answered $status")
			try {
				connection.inputStream.use { input ->
					val out = java.io.ByteArrayOutputStream()
					val buffer = ByteArray(8 * 1024)
					while (true) {
						val n = input.read(buffer)
						if (n < 0) break
						out.write(buffer, 0, n)
						if (out.size() > MAX_SUMS_BYTES) throw DownloadFailed("checksum file too large")
					}
					out.toByteArray().decodeToString()
				}
			} catch (e: DownloadFailed) {
				throw e
			} catch (e: IOException) {
				throw DownloadFailed("incomplete download", e)
			}
		} finally {
			connection.disconnect()
		}
	}

	private companion object {
		const val MAX_SUMS_BYTES = 64 * 1024
	}
}

/** The checked-for-updates switch, the skipped version and the last automatic check, in PreferenceManager. */
class PreferenceUpdatePrefs(private val preferences: PreferenceManager) : UpdatePrefs {
	override var popups: Boolean
		get() = preferences.checkForUpdates
		set(value) { preferences.checkForUpdates = value }
	override var skipped: String
		get() = preferences.updateSkippedVersion
		set(value) { preferences.updateSkippedVersion = value }
	override var lastCheckMs: Long
		get() = preferences.updateLastCheckMs
		set(value) { preferences.updateLastCheckMs = value }
	override var pending: String
		get() = preferences.updatePendingVersion
		set(value) { preferences.updatePendingVersion = value }
}

fun isDebuggable(context: Context): Boolean =
	(context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

/** The one update controller: the fork's feed (or a debug build's stand-in), 15 s per check, installer events wired. */
fun androidUpdateController(context: Context, preferences: PreferenceManager): UpdateController {
	val debug = isDebuggable(context)
	val client = HttpClient {
		expectSuccess = false
		install(UserAgent) { agent = userAgent() }
		install(HttpTimeout) {
			requestTimeoutMillis = 15_000
			connectTimeoutMillis = 15_000
			socketTimeoutMillis = 15_000
		}
	}
	val url = latestReleaseUrl(updateFeedBase(debug, BuildInfo.UPDATE_FEED))
	val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
	val current = runCatching {
		context.packageManager.getPackageInfo(context.packageName, 0).versionName
	}.getOrNull() ?: BuildInfo.VERSION_NAME
	val controller = UpdateController(
		prefs = PreferenceUpdatePrefs(preferences),
		actions = AndroidUpdateActions(context),
		checker = UpdateChecker(
			offered = updateChecksOffered(BuildInfo.FDROID, debug, BuildInfo.UPDATE_FEED),
			onError = { Logger.w("Update", "update check failed", it) }
		) {
			val response = client.get(url) { header("Accept", "application/vnd.github+json") }
			response.status.value to response.bodyAsText()
		},
		current = current,
		scope = scope,
		now = { System.currentTimeMillis() },
		log = { Logger.i("Update", it) }
	)
	scope.launch { ApkInstaller.events.collect { controller.onInstallEvent(it) } }
	return controller
}
