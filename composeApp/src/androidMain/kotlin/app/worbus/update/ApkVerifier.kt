package app.worbus.update

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import java.io.File
import java.security.MessageDigest

// The last link of the chain (I-086): an APK signed with another key is never handed to Android's
// installer, which would refuse it as an update anyway, after the user has said yes to it.

private fun Signature.sha256(): String =
	MessageDigest.getInstance("SHA-256").digest(toByteArray()).joinToString("") { "%02x".format(it) }

@Suppress("DEPRECATION")
private fun PackageInfo.certs(): Set<String>? {
	val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
		signingInfo?.apkContentsSigners
	} else signatures
	return signatures?.takeIf { it.isNotEmpty() }?.map { it.sha256() }?.toSet()
}

@Suppress("DEPRECATION")
private val certFlags: Int
	get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
	else PackageManager.GET_SIGNATURES

/** SHA-256 hex of each certificate [apk] is signed with; null when Android cannot read it. */
fun signingCertsOf(context: Context, apk: File): Set<String>? =
	runCatching {
		context.packageManager.getPackageArchiveInfo(apk.path, certFlags)?.certs()
	}.getOrNull()

fun installedSigningCerts(context: Context): Set<String> =
	context.packageManager.getPackageInfo(context.packageName, certFlags).certs().orEmpty()
