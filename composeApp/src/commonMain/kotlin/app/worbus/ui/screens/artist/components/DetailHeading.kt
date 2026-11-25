package app.worbus.ui.screens.artist.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_more
import org.jetbrains.compose.resources.stringResource
import app.worbus.ui.components.common.CoverArt
import app.worbus.ui.components.common.MarqueeText
import app.worbus.ui.util.onAmbientColor
import app.worbus.ui.util.teaserText

/** Three lines of prose in the photo header. The old value was 200 characters
 *  of raw HTML, which is a different thing entirely.
 *
 *  Not private: the screen decides whether an About sheet is worth offering,
 *  and "is this bio truncated" has to be the same question there as here — two
 *  copies of the limit is two chances for the affordance and the truncation to
 *  disagree. */
const val ARTIST_TEASER_LIMIT = 220

@Composable
fun ArtistDetailScreenHeading(
	artistName: String,
	coverArtId: String?,
	subtitle: String?,
	lastfm: String?,
	innerPadding: PaddingValues,
	scrolled: Boolean,
	ambientColor: Color,
	/** Opens the full About section. Null when there is nothing more to show, in
	 *  which case the teaser falls back to the Last.fm link as the only route out. */
	onAboutClick: (() -> Unit)? = null,
	/** Follow an artist (I-007): the Follow control under the name (`FollowChip`), or none. */
	follow: (@Composable () -> Unit)? = null
) {
	val layoutDirection = LocalLayoutDirection.current
	val density = LocalDensity.current
	val progress by animateFloatAsState(if (scrolled) 0f else 1f)
	val lineStyle = MaterialTheme.typography.bodySmall
	val nameStyle = MaterialTheme.typography.displaySmall
	BoxWithConstraints(
		modifier = Modifier.fillMaxWidth()
	) {
		// Review I1: the text must fit under the top bar whatever the width and the font scale.
		val heroSpace = artistHeroHeight(maxWidth, innerPadding) - innerPadding.calculateTopPadding()
		val teaser = subtitle?.let { teaserText(it, ARTIST_TEASER_LIMIT) }
		val hasMore = teaser?.endsWith("\u2026") == true && (onAboutClick != null || lastfm != null)
		val budget = with(density) {
			heroBudget(
				spaceDp = heroSpace.value,
				lineDp = lineDp(lineStyle),
				nameDp = lineDp(nameStyle),
				pillDp = 0f,
				teaser = teaser != null,
				more = hasMore
			)
		}
		Box(
			modifier = Modifier
				.fillMaxWidth()
				.height(artistHeroHeight(maxWidth, innerPadding))
				.background(MaterialTheme.colorScheme.surfaceContainer)
		) {
			CoverArt(
				coverArtId = coverArtId,
				modifier = Modifier.fillMaxSize(),
				shape = RectangleShape,
				square = false
			)
			Box(
				modifier = Modifier
					.fillMaxSize()
					.background(
						Brush.linearGradient(
							0.025f to ambientColor,
							1.0f to Color.Transparent,
							start = Offset(0f, Float.POSITIVE_INFINITY),
							end = Offset(0f, 0f)
						)
					)
			)

			Column(
				modifier = Modifier
					.align(Alignment.BottomStart)
					.padding(horizontal = 20.dp)
					.padding(start = innerPadding.calculateStartPadding(layoutDirection))
					.padding(end = innerPadding.calculateEndPadding(layoutDirection)),
				verticalArrangement = Arrangement.spacedBy(8.dp)
			) {
				teaser?.takeIf { budget.teaserLines > 0 }?.let { teaser ->
					// HTML is stripped and the cut lands on a word boundary. Both matter:
					// the old `take(200)` rendered a *short* Last.fm bio as the literal
					// `<a href="https://www.last.fm/...">` markup, because nothing here
					// ever stripped it, and cut a long one mid-word.
					val truncated = budget.more
					Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
						Text(
							text = teaser,
							style = MaterialTheme.typography.bodySmall,
							color = onAmbientColor(ambientColor, MaterialTheme.colorScheme),
							maxLines = budget.teaserLines,
							overflow = TextOverflow.Ellipsis,
							modifier = Modifier.widthIn(max = 500.dp)
						)
						// The affordance is its OWN line, not appended to the teaser.
						// Appending it put it inside a `maxLines = 3` + Ellipsis Text that
						// the 220-character teaser already fills, so it was laid out and
						// then clipped — present in the string, invisible on the phone.
						// Measured on a device; it is exactly the kind of thing that reads
						// as correct in the source.
						//
						// WHICH way out it offers is decided by the bio alone, never by
						// whether lb-bot has answered — deciding that on `meta` is what
						// made the link appear and then silently vanish a second later.
						// An in-app About beats a link that leaves the app, and a truncated
						// bio always has one worth opening: the rest of itself. Last.fm is
						// the fallback for when there is no sheet at all.
						if (truncated) {
							val more = stringResource(Res.string.action_more)
							if (onAboutClick != null) {
								Text(
									text = more,
									style = MaterialTheme.typography.bodySmall,
									fontWeight = FontWeight.Medium,
									color = MaterialTheme.colorScheme.primary,
									modifier = Modifier.clickable(
										onClickLabel = more,
										role = Role.Button,
										onClick = onAboutClick
									)
								)
							} else if (lastfm != null) {
								Text(
									text = buildAnnotatedString {
										withLink(LinkAnnotation.Url(lastfm)) { append(more) }
									},
									style = MaterialTheme.typography.bodySmall
								)
							}
						}
					}
				}
				// The name's row: the Follow control at its end, the row's height held (review I1).
				Row(
					modifier = Modifier.fillMaxWidth().heightIn(min = HERO_NAME_ROW_MIN_DP.dp),
					verticalAlignment = Alignment.CenterVertically
				) {
					MarqueeText(
						text = artistName,
						style = nameStyle.copy(
							fontWeight = FontWeight.Bold,
							color = MaterialTheme.colorScheme.primary,
						),
						modifier = Modifier
							.weight(1f)
							.alpha(progress)
							.scale(progress)
					)
					follow?.let { control ->
						Box(Modifier.padding(start = 8.dp).alpha(progress)) { control() }
					}
				}
			}
		}
	}
}

/**
 * What the artist heroes' text may hold (follow an artist, review I1). Both heroes are a fixed height with their
 * text anchored at the bottom, so nothing may push the name up under the top bar: the name's row (the name, and the
 * Follow control at its end) is always at least [HERO_NAME_ROW_MIN_DP] tall, so the control coming, going or
 * changing never moves the name; the teaser gives up lines (and, cut short, its "More" goes with it, so a teaser
 * never ends without the way to the rest), and the not-owned page's pill goes, before the text outgrows the hero.
 */
data class HeroBudget(val teaserLines: Int, val more: Boolean, val pill: Boolean) {
	/** The text's height (dp) for these choices: the name's row, the teaser block and the pill, 8 dp apart. */
	fun heightDp(lineDp: Float, nameRowDp: Float, pillDp: Float): Float {
		var h = nameRowDp
		if (teaserLines > 0) h += HERO_GAP_DP + teaserLines * lineDp + if (more) HERO_MORE_GAP_DP + lineDp else 0f
		if (pill) h += HERO_GAP_DP + pillDp
		return h
	}
}

/** The name's row is never shorter than the control's 48 dp target, so the control never changes its height. */
const val HERO_NAME_ROW_MIN_DP = 48f
private const val HERO_GAP_DP = 8f
private const val HERO_MORE_GAP_DP = 2f
private const val HERO_TEASER_LINES = 3

/**
 * The most the hero's [spaceDp] (its height under the top bar) holds: [teaser] lines of [lineDp] with "More" when
 * [more], or a pill of [pillDp] (0: none), under a name of [nameDp]. Never more than three teaser lines.
 */
fun heroBudget(spaceDp: Float, lineDp: Float, nameDp: Float, pillDp: Float, teaser: Boolean, more: Boolean): HeroBudget {
	val nameRow = maxOf(nameDp, HERO_NAME_ROW_MIN_DP)
	val lines = if (!teaser) 0 else (HERO_TEASER_LINES downTo 1).firstOrNull { n ->
		HeroBudget(n, more, pill = false).heightDp(lineDp, nameRow, 0f) <= spaceDp
	} ?: 0
	val shownMore = more && lines > 0
	val pill = pillDp > 0f && HeroBudget(lines, shownMore, pill = true).heightDp(lineDp, nameRow, pillDp) <= spaceDp
	return HeroBudget(lines, shownMore, pill)
}

/** A style's line height in dp at this density and font scale (its size × 1.2 when it names none). */
internal fun Density.lineDp(style: TextStyle): Float =
	(if (style.lineHeight.isSpecified) style.lineHeight else style.fontSize * 1.2f).toDp().value
