package app.worbus.ui.screens.clips

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.worbus.icons.Icons
import app.worbus.icons.filled.Play
import app.worbus.ui.screens.external.ClipPhase
import app.worbus.ui.theme.defaultFont
import app.worbus.ui.util.Fold
import com.kyant.capsule.ContinuousCapsule
import org.jetbrains.compose.resources.stringResource
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.clip_could_not_check
import worbus.composeapp.generated.resources.clip_failed
import worbus.composeapp.generated.resources.clip_none
import worbus.composeapp.generated.resources.clips_play_all
import worbus.composeapp.generated.resources.clips_stop_all

/*
 * Clips (stage B): the screen-side parts both album pages draw (gaps and clips, 2026-11-17), moved out of
 * `ExternalAlbumScreen` unchanged: Play clips at the head of the rows it plays, and under a row's title the
 * outcome of its clip, said once.
 */

/**
 * What a tap came to ("No clip of this track", "Couldn't check for a clip", "This clip couldn't be played"),
 * under the row's title, folded in and out so the rows below move rather than jump, and read out by a screen
 * reader as it appears.
 *
 * Review finding 1 (the asks lane's Ruling 24) and Ruling 20 R1: what TalkBack is told is one always-composed,
 * polite live node holding the outcome alone, "" with none. It empties while a clip loads, so a retry that ends
 * the same way is announced again, and an outcome clearing (another row, Play clips, a reset) says nothing. The
 * row's title is the row's own text, read as any row's.
 */
@Composable
fun ClipOutcomeLines(phase: ClipPhase) {
	val outcome = when (phase) {
		ClipPhase.NONE -> Res.string.clip_none
		ClipPhase.COULD_NOT_CHECK -> Res.string.clip_could_not_check
		ClipPhase.FAILED -> Res.string.clip_failed
		else -> null
	}
	// Kept while the line folds away, so it does not empty first.
	var said by remember { mutableStateOf(outcome) }
	if (outcome != null) said = outcome
	val outcomeText = outcome?.let { stringResource(it) }
	Fold(visible = outcome != null) {
		said?.let { line ->
			// Silent: the live node below says it, once.
			Text(stringResource(line), style = MaterialTheme.typography.bodySmall, modifier = Modifier.clearAndSetSemantics {})
		}
	}
	// One dp tall so it has bounds to be announced from; nothing is drawn.
	Box(
		Modifier.fillMaxWidth().height(1.dp).semantics {
			liveRegion = LiveRegionMode.Polite
			contentDescription = outcomeText.orEmpty()
		}
	)
}

/**
 * Play clips / Stop clips, at the head of the rows it plays (design §4.1): every row's clip in order,
 * skipping rows with none and stopping on the first that could not be checked. Its label wraps rather
 * than shrinks at a large font scale.
 */
@Composable
fun PlayClipsButton(running: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
	Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
		OutlinedButton(
			modifier = Modifier.heightIn(min = 44.dp),
			onClick = onClick,
			shape = ContinuousCapsule,
			colors = ButtonDefaults.outlinedButtonColors(
				containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f)
			)
		) {
			if (running) {
				Box(Modifier.padding(end = 8.dp).size(10.dp).background(LocalContentColor.current, RoundedCornerShape(2.dp)))
			} else {
				Icon(Icons.Filled.Play, null, modifier = Modifier.size(22.dp).padding(end = 4.dp))
			}
			Text(
				stringResource(if (running) Res.string.clips_stop_all else Res.string.clips_play_all),
				fontFamily = defaultFont(round = 100f)
			)
		}
	}
}
