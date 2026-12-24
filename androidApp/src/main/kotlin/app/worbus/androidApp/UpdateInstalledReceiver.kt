package app.worbus.androidApp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/**
 * After an update (I-086) Android starts nothing: the app that closed to update stays closed. This
 * says it happened and opens Worbus on a tap. MY_PACKAGE_REPLACED goes only to this app, so the
 * receiver is not exported. Nothing is posted when notifications are not allowed.
 */
class UpdateInstalledReceiver : BroadcastReceiver() {
	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
		val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
		if (!manager.areNotificationsEnabled()) return
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && manager.getNotificationChannel(CHANNEL_ID) == null) {
			// DEFAULT, like the fills channel: news, not a heads-up banner.
			manager.createNotificationChannel(
				NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT)
					.apply { description = CHANNEL_DESC }
			)
		}
		val version = runCatching {
			context.packageManager.getPackageInfo(context.packageName, 0).versionName
		}.getOrNull().orEmpty()
		// The launcher's own intent, not MainActivity by name: naming it opens a second one (singleTask).
		val launch = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
		val open = PendingIntent.getActivity(
			context, 0, launch, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
		)
		val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
			Notification.Builder(context, CHANNEL_ID)
		} else {
			@Suppress("DEPRECATION")
			Notification.Builder(context)
		}
		val notification = builder
			.setSmallIcon(android.R.drawable.stat_sys_download_done)
			.setContentTitle(context.getString(R.string.notif_updated_title, version))
			.setContentText(context.getString(R.string.notif_updated_text))
			.setContentIntent(open)
			.setAutoCancel(true)
			.build()
		runCatching { manager.notify(TAG, 0, notification) }
	}

	private companion object {
		const val CHANNEL_ID = "updates"
		const val CHANNEL_NAME = "Updates"
		const val CHANNEL_DESC = "When Worbus has been updated"
		const val TAG = "worbus_updated"
	}
}
