package app.worbus.ui.screens.external.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.worbus.icons.Icons
import app.worbus.icons.filled.Play
import app.worbus.icons.outlined.Refresh
import app.worbus.ui.screens.external.ClipPhase
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.compose.resources.stringResource
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.clip_play_of
import worbus.composeapp.generated.resources.clip_stop

/**
 * Clips, stage B: a track row's clip control (design §4.2 UI), the row's trailing 48 dp node carrying
 * its click, role and spoken label. Play when idle; a spinner while the clip is found and fetched; a
 * stop square in a ring that fills with the clip while it plays; a retry glyph after "Couldn't check";
 * a dimmed play after "No clip" or "couldn't be played" (a tap asks again). Never disabled, so it keeps
 * focus through every state. A tap on a loading or playing row stops it.
 */
@Composable
fun ClipControl(
	phase: ClipPhase,
	progress: StateFlow<Float>,
	title: String,
	onClick: () -> Unit,
	modifier: Modifier = Modifier
) {
	val active = phase == ClipPhase.LOADING || phase == ClipPhase.PLAYING
	val label = if (active) stringResource(Res.string.clip_stop) else stringResource(Res.string.clip_play_of, title)
	Box(
		modifier = modifier
			.size(48.dp)
			.clip(CircleShape)
			.clickable(role = Role.Button, onClick = onClick)
			// B-525: one node, role Button, labelled. Merging alone was not enough: the spinner and the ring are
			// progress indicators with a semantics node of their own, so while a clip played the tree held the
			// labelled text on a child and an unlabelled Button beside it. The glyphs below say nothing.
			.semantics(mergeDescendants = true) { contentDescription = label },
		contentAlignment = Alignment.Center
	) {
		Box(Modifier.matchParentSize().clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
			when (phase) {
				ClipPhase.LOADING -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
				ClipPhase.PLAYING -> {
					ClipRing(progress)
					Box(Modifier.size(10.dp).background(LocalContentColor.current, RoundedCornerShape(2.dp)))
				}
				ClipPhase.COULD_NOT_CHECK -> Icon(Icons.Outlined.Refresh, null, Modifier.size(20.dp))
				ClipPhase.NONE, ClipPhase.FAILED -> Icon(Icons.Filled.Play, null, Modifier.size(20.dp).alpha(0.38f))
				ClipPhase.IDLE -> Icon(Icons.Filled.Play, null, Modifier.size(20.dp))
			}
		}
	}
}

/** The playing clip's ring: the only part of the page that follows the clip's progress (the desktop's Q5). */
@Composable
private fun ClipRing(progress: StateFlow<Float>) {
	val value by progress.collectAsStateWithLifecycle()
	CircularProgressIndicator(
		progress = { value },
		modifier = Modifier.size(30.dp),
		strokeWidth = 2.5.dp,
		trackColor = LocalContentColor.current.copy(alpha = 0.2f)
	)
}
