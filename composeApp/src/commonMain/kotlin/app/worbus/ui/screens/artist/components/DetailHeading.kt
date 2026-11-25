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
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
	/** Follow an artist (I-007): the Follow control at the end of the name's row (`FollowChip`, Ruling 20), or none. */
	follow: (@Composable (active: Boolean) -> Unit)? = null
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
		val budget = with(density) {
			heroBudget(
				spaceDp = heroSpace.value,
				lineDp = lineDp(lineStyle),
				nameDp = lineDp(nameStyle),
				pillDp = 0f,
				teaser = teaser != null,
				truncated = teaser?.endsWith("\u2026") == true,
				about = onAboutClick != null || lastfm != null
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
					.padding(end = innerPadding.calculateEndPadding(layoutDirection))
					.heroTextScroll(heroSpace),
				verticalArrangement = Arrangement.spacedBy(8.dp)
			) {
				teaser?.takeIf { budget.teaserLines > 0 || budget.more }?.let { teaser ->
					// HTML is stripped and the cut lands on a word boundary. Both matter:
					// the old `take(200)` rendered a *short* Last.fm bio as the literal
					// `<a href="https://www.last.fm/...">` markup, because nothing here
					// ever stripped it, and cut a long one mid-word.
					val truncated = budget.more
					Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
						// Ruling 18: with no line left the More link stands alone.
						if (budget.teaserLines > 0) Text(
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
					// Re-review R-a: faded with the name once the page has scrolled, and then not live (no tap, no focus,
					// out of TalkBack). Ruling 21: the control pads itself, so no gap is left beside the name without one.
					follow?.let { control ->
						Box(Modifier.alpha(progress)) { control(!scrolled) }
					}
				}
			}
		}
	}
}

/**
 * What the artist heroes' text may hold (follow an artist, review I1, controller rulings 18 and 19). Both heroes are
 * a fixed height with their text anchored at the bottom. The name's row (the name, and the Follow control at its end)
 * is always at least [HERO_NAME_ROW_MIN_DP] tall, so the control coming, going or changing never moves the name. The
 * teaser gives up lines first. Its "More", the only way to the About sheet, is kept whenever there is a bio and a
 * sheet to open (Ruling 18): a teaser cut short keeps it, and with no line left it stands alone. The not-owned page's
 * status pill is never dropped (Ruling 19). What still does not fit is [fits] false, and the hero's text then scrolls
 * inside the hero (`heroTextScroll`), never under the top bar.
 */
data class HeroBudget(val teaserLines: Int, val more: Boolean, val pill: Boolean, val fits: Boolean = true) {
	/** The text's height (dp) for these choices: the name's row, the teaser block and the pill, 8 dp apart. */
	fun heightDp(lineDp: Float, nameRowDp: Float, pillDp: Float): Float {
		var block = teaserLines * lineDp
		if (more) block += (if (teaserLines > 0) HERO_MORE_GAP_DP else 0f) + lineDp
		var h = nameRowDp
		if (block > 0f) h += HERO_GAP_DP + block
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
 * The most the hero's [spaceDp] (its height under the top bar) holds, under a name of [nameDp]: up to three [teaser]
 * lines of [lineDp], "More" when there is an About sheet ([about]) and the teaser is cut ([truncated] at its 220
 * characters, or by fewer lines here), and the pill of [pillDp] (0: none) always.
 */
fun heroBudget(
	spaceDp: Float,
	lineDp: Float,
	nameDp: Float,
	pillDp: Float,
	teaser: Boolean,
	truncated: Boolean,
	about: Boolean
): HeroBudget {
	val nameRow = maxOf(nameDp, HERO_NAME_ROW_MIN_DP)
	val pill = pillDp > 0f
	val counts = if (teaser) (HERO_TEASER_LINES downTo 0) else (0..0)
	var last = HeroBudget(0, more = false, pill = pill)
	for (n in counts) {
		val more = teaser && about && (truncated || n < HERO_TEASER_LINES)
		val budget = HeroBudget(n, more, pill)
		if (budget.heightDp(lineDp, nameRow, pillDp) <= spaceDp) return budget
		last = budget
	}
	return last.copy(fits = false)
}

/**
 * A style's line height in dp at this density and font scale, as Compose draws it (re-review R-c). Compose's
 * `resolveLineHeightInPx` (ui-text 1.13.0-alpha02, read from its bytecode) converts an sp line height by converting
 * the FONT SIZE (through the nonlinear converter above font scale 1.05 on Android 14+) and multiplying by the line's
 * ratio to it (lineHeight.sp / fontSize.sp). Converting the line height alone compresses more and read every line too
 * short. An em line height is that multiple of the converted font size; none at all reads 1.2 of it.
 */
internal fun Density.lineDp(style: TextStyle): Float {
	val size = style.fontSize
	val line = style.lineHeight
	return when {
		size.isSp && line.isSp -> size.toDp().value * (line.value / size.value)
		size.isSp && line.isEm -> size.toDp().value * line.value
		line.isSp -> line.toDp().value
		size.isSp -> size.toDp().value * 1.2f
		else -> 16f * fontScale
	}
}

/** Ruling 22: the About sheet is offered whenever there is a bio (it shows the bio itself), or lb-bot has more. */
fun artistAboutOffered(bio: String?, metaHasMore: Boolean): Boolean = metaHasMore || !bio.isNullOrBlank()

/**
 * Ruling 19's last resort: the heroes' text is never taller than the hero under the top bar. What still does not fit
 * after [heroBudget] (the not-owned pill and name at landscape font 2.0) scrolls inside the hero, opened at its
 * bottom (the name), never under the top bar. Content that fits has nothing to scroll, so a drag goes to the page.
 */
@Composable
internal fun Modifier.heroTextScroll(space: Dp): Modifier =
	heightIn(max = space).verticalScroll(rememberScrollState(), reverseScrolling = true)

/**
 * The page's own text handed to the About sheet: Navidrome's biography alone (re-review 2 Q1). When the header shows
 * lb-bot's summary or Wikidata's line instead, the sheet already draws it; handed in again it was drawn twice.
 */
@Suppress("UNUSED_PARAMETER")
fun artistAboutFallbackBio(biography: String?, headerBio: String?): String? = biography
