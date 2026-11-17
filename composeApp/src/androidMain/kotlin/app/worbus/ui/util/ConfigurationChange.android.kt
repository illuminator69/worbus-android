package app.worbus.ui.util

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberChangingConfigurations(): () -> Boolean {
	val activity = LocalActivity.current
	return remember(activity) { { activity?.isChangingConfigurations == true } }
}
