package app.worbus.update

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** A download that did not finish, in the words the sheet shows after "Couldn't download this update". */
class DownloadFailed(val reason: String, cause: Throwable? = null) : IOException(reason, cause)

class DownloadedApk(val file: File, val sha256: String)

/**
 * Fetches the release's APK into `cacheDir/updates/`. Not the app's Ktor client: its 120 s
 * requestTimeout ends a slow body as a clean end of file (I-086 design). Here a stall is 30 s with no
 * byte read, and there is no limit on the whole download.
 */
class ApkDownloader(private val cacheDir: File) {
	private val dir get() = File(cacheDir, "updates")

	suspend fun download(asset: ReleaseAsset, onPercent: (Int) -> Unit): DownloadedApk = withContext(Dispatchers.IO) {
		require(asset.name.matches(Regex("""^[A-Za-z0-9._-]+$""")) && !asset.name.startsWith(".")) { "bad asset name" }
		dir.mkdirs()
		val part = File(dir, "${asset.name}.part")
		val done = File(dir, asset.name)
		part.delete()
		done.delete()
		val connection = try {
			(URL(asset.url).openConnection() as HttpURLConnection).apply {
				connectTimeout = 15_000
				readTimeout = 30_000
				instanceFollowRedirects = true
				// Without it the body may arrive gzipped and Content-Length counts other bytes.
				setRequestProperty("Accept-Encoding", "identity")
				connect()
			}
		} catch (e: IOException) {
			throw DownloadFailed("no network", e)
		}
		try {
			val status = try {
				connection.responseCode
			} catch (e: IOException) {
				throw DownloadFailed("no answer", e)
			}
			// A redirect HttpURLConnection does not follow (https to http) lands here, not as an empty file.
			if (status != 200) throw DownloadFailed("GitHub answered $status")
			val total = connection.contentLengthLong.takeIf { it > 0 } ?: asset.size
			val digest = MessageDigest.getInstance("SHA-256")
			var read = 0L
			var lastPercent = -1
			try {
				connection.inputStream.use { input ->
					part.outputStream().use { output ->
						val buffer = ByteArray(64 * 1024)
						while (true) {
							currentCoroutineContext().ensureActive()
							val n = input.read(buffer)
							if (n < 0) break
							output.write(buffer, 0, n)
							digest.update(buffer, 0, n)
							read += n
							val percent = if (total > 0) (read * 100 / total).toInt().coerceIn(0, 100) else 0
							if (percent != lastPercent) {
								lastPercent = percent
								onPercent(percent)
							}
						}
					}
				}
			} catch (e: IOException) {
				throw DownloadFailed("incomplete download", e)
			}
			val announced = connection.contentLengthLong
			if (announced > 0 && read != announced) throw DownloadFailed("incomplete download")
			if (!part.renameTo(done)) throw DownloadFailed("couldn't save the file")
			DownloadedApk(done, digest.digest().joinToString("") { "%02x".format(it) })
		} catch (e: Throwable) {
			part.delete()
			done.delete()
			throw e
		} finally {
			connection.disconnect()
		}
	}

	/** Deletes every file a download or an install left behind. */
	fun clear() {
		dir.listFiles()?.forEach { it.delete() }
	}
}
