package app.worbus.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.layout.SubcomposeLayout

/**
 * B-689: a sheet composed at the app's root that has to stay above the pages' own sheets (the player, a
 * chooser) after a rotation. Call it after the pages.
 *
 * Every sheet is a window, and the last one opened is in front. When Android rebuilds the activity they are all
 * opened again, and not in the old order:
 * - the root's open as the root is composed;
 * - a page's own (a chooser) in the first layout, because a Scaffold composes its content there. So [content] is
 *   composed in that layout too, after the pages;
 * - a page that IS a sheet (the player, the queue) one frame later still: NavDisplay adds those from an effect.
 *   Only then ([sheetPageOnTop], read once) does [content] wait for it. Waiting always would do as well, but the
 *   rotation would then start without the sheet and it would pop in.
 */
@Composable
fun AbovePages(sheetPageOnTop: () -> Boolean, content: @Composable () -> Unit) {
	SubcomposeLayout { constraints ->
		// Sheets are windows of their own: nothing here takes room or touches.
		val nothing = subcompose(Unit) {
			var pagesOpen by remember { mutableStateOf(!sheetPageOnTop()) }
			if (pagesOpen) content() else LaunchedEffect(Unit) {
				// NavDisplay's effect began in this same layout: the next frame opens the page's sheet, and
				// the one after it comes after that window.
				withFrameNanos { }
				withFrameNanos { }
				pagesOpen = true
			}
		}.map { it.measure(constraints) }
		layout(0, 0) { nothing.forEach { it.place(0, 0) } }
	}
}
