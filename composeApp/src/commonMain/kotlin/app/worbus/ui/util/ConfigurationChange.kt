package app.worbus.ui.util

import androidx.compose.runtime.Composable

/**
 * Asks, when called, whether the activity is going away only to come back in a new configuration (a
 * rotation). Work tied to a page's STARTED lifecycle that must survive that (a playing clip, review
 * finding 5 of clips stage B) checks it in its `finally`.
 */
@Composable
expect fun rememberChangingConfigurations(): () -> Boolean
