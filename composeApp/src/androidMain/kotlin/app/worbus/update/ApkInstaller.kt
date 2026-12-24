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

/**
 * Hands a verified APK to Android's installer (I-086). Android shows its own confirm screen unless
 * Worbus is the installer of record (API 31+, USER_ACTION_NOT_REQUIRED); either way the app is
 * replaced and closes, which the sheet says beside Download.
 */
object ApkInstaller {
	internal const val EXTRA_APK = "app.worbus.update.APK"

	internal val mutableEvents = MutableSharedFlow<InstallEvent>(extraBufferCapacity = 8)
	val events: SharedFlow<InstallEvent> = mutableEvents

	/** The open session, and Android's confirm screen for it once the status receiver has it. */
	@Volatile internal var sessionId: Int = -1
	@Volatile internal var pendingConfirm: Intent? = null

	/**
	 * Back in Worbus while installing. Android may not have shown its confirm screen (an app in the
	 * background may not start activities), or it was left by Home: show it again from the
	 * foreground. False when the session is gone with no answer.
	 */
	fun resumePending(context: Context): Boolean {
		val id = sessionId
		if (id < 0 || context.packageManager.packageInstaller.getSessionInfo(id) == null) {
			pendingConfirm = null
			return false
		}
		pendingConfirm?.let { confirm ->
			runCatching { context.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
		}
		return true
	}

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
		var id = -1
		try {
			// Inside the try: a refused session (too many open, a SecurityException) is a failure
			// the sheet shows, never an exception out of a coroutine with no handler.
			id = installer.createSession(params)
			pendingConfirm = null
			sessionId = id
			installer.openSession(id).use { session ->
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
					id,
					Intent(context, InstallStatusReceiver::class.java).putExtra(EXTRA_APK, apk.path),
					flags
				)
				// No Started event after this: the controller is already Installing, and a late one could
				// overwrite a failure the receiver reported first.
				session.commit(status.intentSender)
			}
		} catch (e: Exception) {
			if (id >= 0) runCatching { installer.abandonSession(id) }
			sessionId = -1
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
				// Kept: if Worbus is in the background this start is blocked, and the sheet shows it
				// again when the user comes back (ApkInstaller.resumePending).
				ApkInstaller.pendingConfirm = confirm
				runCatching { context.startActivity(Intent(confirm).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
				return
			}
		}
		ApkInstaller.sessionId = -1
		ApkInstaller.pendingConfirm = null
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
