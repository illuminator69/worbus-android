package app.worbus.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext
import java.io.File

sealed interface InstallEvent {
	data object NeedsPermission : InstallEvent
	data object Started : InstallEvent
	data object Aborted : InstallEvent
	data class Failed(val reason: String) : InstallEvent
}

/**
 * Hands a verified APK to Android's installer (I-086). Android shows its own confirm screen unless
 * Worbus is the installer of record (API 31+, USER_ACTION_NOT_REQUIRED); either way the app is
 * replaced and closes, which the sheet says beside Download.
 */
object ApkInstaller {
	internal const val EXTRA_APK = "app.worbus.update.APK"

	internal val mutableEvents = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 8)
	val events: SharedFlow<InstallEvent> = mutableEvents

	fun canInstall(context: Context): Boolean =
		Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

	fun openPermissionPage(context: Context) {
		context.startActivity(
			Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		)
	}

	/** Writes [apk] into an install session and commits it; the outcome arrives through [events]. */
	suspend fun install(context: Context, apk: File) = withContext(Dispatchers.IO) {
		if (!canInstall(context)) {
			mutableEvents.tryEmit(InstallEvent.NeedsPermission)
			return@withContext
		}
		val installer = context.packageManager.packageInstaller
		val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
			setAppPackageName(context.packageName)
			setSize(apk.length())
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
			}
		}
		val sessionId = installer.createSession(params)
		try {
			installer.openSession(sessionId).use { session ->
				apk.inputStream().use { input ->
					session.openWrite("base.apk", 0, apk.length()).use { output ->
						input.copyTo(output)
						session.fsync(output)
					}
				}
				// Mutable on API 31+: the system fills in EXTRA_STATUS and EXTRA_INTENT; an immutable
				// one arrives without them and the confirm screen never starts.
				val flags = PendingIntent.FLAG_UPDATE_CURRENT or
					(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
				val status = PendingIntent.getBroadcast(
					context,
					sessionId,
					Intent(context, InstallStatusReceiver::class.java).putExtra(EXTRA_APK, apk.path),
					flags
				)
				session.commit(status.intentSender)
			}
			mutableEvents.tryEmit(InstallEvent.Started)
		} catch (e: Exception) {
			runCatching { installer.abandonSession(sessionId) }
			apk.delete()
			mutableEvents.tryEmit(InstallEvent.Failed(e.message ?: "install failed"))
		}
	}
}

/**
 * The install session's status, reached only through [ApkInstaller]'s own PendingIntent (not
 * exported). Every outcome but "waiting for the user" deletes the APK.
 */
class InstallStatusReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
		if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
			@Suppress("DEPRECATION")
			val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
				intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
			else intent.getParcelableExtra(Intent.EXTRA_INTENT)
			if (confirm != null) {
				context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
				return
			}
		}
		intent.getStringExtra(ApkInstaller.EXTRA_APK)?.let { File(it).delete() }
		ApkInstaller.mutableEvents.tryEmit(
			when (status) {
				PackageInstaller.STATUS_SUCCESS -> InstallEvent.Started
				PackageInstaller.STATUS_FAILURE_ABORTED -> InstallEvent.Aborted
				else -> InstallEvent.Failed(
					intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "install failed ($status)"
				)
			}
		)
	}
}
