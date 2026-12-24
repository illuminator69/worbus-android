package app.worbus.ui.util

import android.os.Bundle
import android.os.Looper
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.scene.OverlayScene
import androidx.navigation3.scene.Scene
import androidx.navigation3.scene.SceneStrategy
import androidx.navigation3.scene.SceneStrategyScope
import androidx.navigation3.scene.SinglePaneSceneStrategy
import androidx.navigation3.ui.NavDisplay
import app.worbus.ui.navigation.BottomSheetSceneStrategy
import app.worbus.ui.navigation.NowPlayingSceneStrategy
import app.worbus.ui.navigation.isSheetPage
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.Duration
import kotlin.test.assertEquals

/*
 * B-689: the update popup went behind the full-screen player on a rotation. A real activity, real Compose windows
 * (Robolectric) and the real NavDisplay, in a Scaffold with the root's window after it, as App.kt has them. All
 * are there from the first composition on, which is what a rotation is.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class AbovePagesTest {
	/** The app's sheet scenes without their theme and player: an overlay whose content is a window. */
	private class SheetScene(
		override val key: Any,
		override val previousEntries: List<NavEntry<String>>,
		private val entry: NavEntry<String>
	) : OverlayScene<String> {
		override val overlaidEntries = previousEntries
		override val entries = listOf(entry)
		override val content: @Composable () -> Unit = { entry.Content() }
	}

	private class SheetStrategy : SceneStrategy<String> {
		override fun SceneStrategyScope<String>.calculateScene(entries: List<NavEntry<String>>): Scene<String>? =
			entries.lastOrNull()?.takeIf { isSheetPage(it) }
				?.let { SheetScene(it.contentKey, entries.dropLast(1), it) }
	}

	class RotatedActivity : ComponentActivity() {
		val windows = mutableMapOf<Window, String>()

		@Composable
		private fun Named(name: String) = Dialog(onDismissRequest = {}) {
			val window = (LocalView.current.parent as DialogWindowProvider).window
			SideEffect { windows[window] = name }
			Box(Modifier)
		}

		@OptIn(ExperimentalMaterial3Api::class)
		private fun entry(key: String): NavEntry<String> = when (key) {
			"player" -> NavEntry(key, metadata = NowPlayingSceneStrategy.bottomSheet()) { Named(key) }
			"queue" -> NavEntry(key, metadata = BottomSheetSceneStrategy.bottomSheet()) { Named(key) }
			else -> NavEntry(key) { Scaffold { Named("chooser"); Box(Modifier.padding(it)) } }
		}

		override fun onCreate(savedInstanceState: Bundle?) {
			super.onCreate(savedInstanceState)
			setContent {
				Scaffold(Modifier.fillMaxSize()) {
					NavDisplay(
						backStack = stack,
						modifier = Modifier.padding(it),
						sceneStrategies = listOf(SheetStrategy(), SinglePaneSceneStrategy()),
						onBack = {},
						entryProvider = ::entry
					)
				}
				AbovePages(sheetPageOnTop = { isSheetPage(entry(stack.last())) }) { Named("popup") }
			}
		}
	}

	private fun opened(vararg pages: String): List<String?> {
		stack = pages.toList()
		val activity = Robolectric.buildActivity(RotatedActivity::class.java).setup().get()
		shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
		return ShadowDialog.getShownDialogs().filter { it.isShowing }.map { activity.windows[it.window] }
	}

	@Test
	fun itIsInFrontOfAPagesOwnSheet() = assertEquals(listOf<String?>("chooser", "popup"), opened("page"))

	@Test
	fun itIsInFrontOfThePlayer() =
		assertEquals(listOf<String?>("chooser", "player", "popup"), opened("page", "player"))

	@Test
	fun itIsInFrontOfTheQueueOverThePlayer() =
		assertEquals("popup", opened("page", "player", "queue").last())

	@Test
	fun theUpdateSheetUsesItAfterThePages() {
		val app = File("src/commonMain/kotlin/app/worbus/App.kt").readLines().map { it.trim() }
		val popup = app.indexOf("UpdateSheet()")
		assertEquals(1, app.count { "UpdateSheet()" in it })
		assertEquals(true, app[popup - 1].startsWith("AbovePages(sheetPageOnTop = { backStack.lastOrNull()"))
		assertEquals(true, app.indexOf("NavDisplay(") in 0 until popup)
	}

	private companion object {
		var stack = listOf<String>()
	}
}
