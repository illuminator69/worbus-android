@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.worbus.ui.screens.external

import app.worbus.ui.components.common.rowPlaceholders
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import worbus.composeapp.generated.resources.clips_play_all
import worbus.composeapp.generated.resources.clips_stop_all
import worbus.composeapp.generated.resources.clips_source
import app.worbus.ui.screens.external.components.ClipControl
import app.worbus.ui.util.Fold
import app.worbus.ui.util.rememberChangingConfigurations
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import kotlinx.coroutines.flow.StateFlow
import worbus.composeapp.generated.resources.clip_could_not_check
import worbus.composeapp.generated.resources.clip_failed
import worbus.composeapp.generated.resources.clip_none
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import org.koin.compose.koinInject
import app.worbus.di.LocalBottomBarScrollManager
import app.worbus.di.LocalPlatformContext
import app.worbus.di.isLandscape
import app.worbus.domain.manager.LbTrack
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.models.settings.BottomBarVisibilityMode
import app.worbus.icons.outlined.Artist
import app.worbus.icons.outlined.Download
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.common.SongRowDefaults
import app.worbus.ui.components.layouts.RootBottomBar
import app.worbus.ui.theme.defaultFont
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.awaitCancellation
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.request_found_from_link
import worbus.composeapp.generated.resources.request_on_wishlist
import worbus.composeapp.generated.resources.title_wishlist
import worbus.composeapp.generated.resources.action_ask_for_album
import worbus.composeapp.generated.resources.action_withdraw
import worbus.composeapp.generated.resources.wishlist_label_listed
import worbus.composeapp.generated.resources.wishlist_label_asked
import worbus.composeapp.generated.resources.wishlist_label_declined
import worbus.composeapp.generated.resources.wishlist_saved_off
import worbus.composeapp.generated.resources.wishlist_sentence_admin_waiting
import worbus.composeapp.generated.resources.wishlist_sentence_asked
import worbus.composeapp.generated.resources.wishlist_sentence_wanted
import worbus.composeapp.generated.resources.wishlist_write_try_again
import app.worbus.domain.manager.DownloadsAccess
import app.worbus.domain.manager.WishlistWrite
import org.jetbrains.compose.resources.StringResource
import androidx.compose.animation.animateContentSize
import androidx.compose.material3.TextButton
import worbus.composeapp.generated.resources.action_preview_track
import worbus.composeapp.generated.resources.preview_none_found
import worbus.composeapp.generated.resources.action_view_artist
import worbus.composeapp.generated.resources.info_external_album_index_failed
import worbus.composeapp.generated.resources.info_external_album_index_failed_off
import worbus.composeapp.generated.resources.title_missing_album
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel
import androidx.compose.runtime.saveable.rememberSaveable
import org.koin.core.parameter.parametersOf
import app.worbus.di.LocalNavStack
import app.worbus.domain.manager.LbBotManager
import app.worbus.ui.components.common.CoverAmbientBackground
import app.worbus.ui.components.common.RemoteCoverArt
import app.worbus.ui.components.layouts.NestedTopBar
import app.worbus.icons.Icons
import app.worbus.icons.filled.Play
import app.worbus.ui.components.sheets.AboutSheet
import app.worbus.ui.components.common.Pill
import app.worbus.ui.components.common.PillTone
import app.worbus.ui.components.common.FillText
import app.worbus.ui.components.common.StatePill
import app.worbus.ui.screens.collection.components.collectionDetailScreenAboutRow
import app.worbus.ui.screens.collection.components.rememberAboutTeaser
import app.worbus.ui.screens.external.components.RequestBox
import app.worbus.ui.screens.album.findItRow
import app.worbus.icons.outlined.Favorite
import app.worbus.icons.filled.Favorite
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import app.worbus.ui.navigation.Screen
import app.worbus.ui.screens.external.viewmodels.ArtistTarget
import app.worbus.ui.screens.external.Support
import app.worbus.ui.screens.external.viewmodels.ExternalAlbumViewModel
import app.worbus.ui.theme.NavicTheme
import app.worbus.di.ForceSystemBars
import app.worbus.ui.util.coverAmbientGradient
import app.worbus.ui.util.onAmbientColor
import app.worbus.ui.util.rememberAppIsDark
import app.worbus.ui.util.rememberCoverColorScheme
import app.worbus.ui.util.AmbientColorHolder
import app.worbus.ui.util.publishedSeed

/**
 * A release the library does not have: its tracklist, and the way to get it.
 *
 * The way to get it is the request box under the heading ([RequestBox], P4): find sources,
 * choose, request, watch and recover without leaving the page. It took over the missing-album
 * sheet's state and its traps (coverage measured against the canonical tracklist and not a file
 * count, the "is this even the right album" verdict, sending the resolved edition so lb-bot
 * doesn't overrule the choice and doesn't re-enter its MusicBrainz cooldown); they live in
 * `ExternalAlbumViewModel` now. Under the box, lb-bot's About for the release-group when it has
 * one.
 *
 * `presenceKnown` comes back false with no Navidrome album ids, which is the normal
 * case here. Every track is missing; that is not an error, and it must not render
 * as "0/12".
 */
@Composable
fun ExternalAlbumScreen(
	rgid: String,
	artistMbid: String,
	artistName: String,
	title: String,
	artistId: String = "",
	/** Reached from a pasted link: the heading says so. */
	fromLink: Boolean = false,
	/** P6: Statistics' "Find sources" asked for the source search on arrival, once per visit. */
	findSources: Boolean = false
) {
	val viewModel = koinViewModel<ExternalAlbumViewModel>(
		key = rgid,
		parameters = { parametersOf(rgid, artistMbid, artistName, artistId, title) }
	)
	// Saved with the entry, so coming back to this page (or a restored stack) does not ask again.
	var arrivalSearchAsked by rememberSaveable { mutableStateOf(false) }
	// B-396 (review nit): another device's fill is read only while this page is started, not from the back stack.
	val lifecycleOwner = LocalLifecycleOwner.current
	val changingConfigurations = rememberChangingConfigurations()
	LaunchedEffect(lifecycleOwner, viewModel) {
		lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
			viewModel.setStarted(true)
			try {
				awaitCancellation()
			} finally {
				viewModel.setStarted(false)
				// Clips (stage B): leaving in any way (Back, another page on top, the app in the
				// background) stops a clip, and the music comes back if the clip paused it. A rotation
				// is not leaving: the view model and its clip outlive it (review finding 5).
				if (!changingConfigurations()) viewModel.stopClips()
			}
		}
	}
	LaunchedEffect(findSources) {
		if (findSources && !arrivalSearchAsked) {
			arrivalSearchAsked = true
			viewModel.findSourcesOnArrival()
		}
	}
	val backStack = LocalNavStack.current
	val state by viewModel.state.collectAsStateWithLifecycle()
	// lb-bot's About, folded in when it lands (as on the owned album page), and kept once shown.
	val aboutText = rememberAboutTeaser(rgid, notes = null, meta = state.meta)
	val previewsAvailable by viewModel.previewsAvailable.collectAsStateWithLifecycle()
	val previewBusy by viewModel.previewBusy.collectAsStateWithLifecycle()
	val previewMissing by viewModel.previewMissing.collectAsStateWithLifecycle()
	val clipsOffered by viewModel.clipsOffered.collectAsStateWithLifecycle()
	val clipState by viewModel.clipState.collectAsStateWithLifecycle()
	val lbBot = koinInject<LbBotManager>()
	val scope = rememberCoroutineScope()
	// The fills this device knows of; the box reads its own row out of them by release-group.
	val ledger by lbBot.ledger.collectAsState()
	// B-404 review M2: the library album this release turned out to be opens with Room's cover.
	val albumOpener = koinInject<app.worbus.ui.navigation.AlbumPageOpener>()
	val openAlbum = app.worbus.ui.navigation.rememberAlbumPageOpener()
	val downloads by lbBot.downloads.collectAsState()
	val downloadsAccess by lbBot.downloadsAccess.collectAsState()
	val roles by lbBot.roles.collectAsState()
	// Non-admin asks: the wishlist control, once the page knows where the album stands and who is asking
	// (before the welcome says, nothing: an admin is never shown "Ask for this album").
	val wishlistUi = state.request.wishlist?.takeIf { roles.known }?.let { held ->
		wishlistControl(
			item = held.entry(rgid),
			admin = roles.admin,
			asksNeedApproval = held.read?.asksNeedApproval == true,
			downloadsOn = downloadsAccess != DownloadsAccess.SERVER_OFF
		)
	}

	// The library turns out to hold this release-group after all — only lb-bot's
	// index knows which Navidrome album that is, so this can only be answered once
	// the index row has been read (or added).
	// This page's own entry is replaced, found by its release-group: a request that lands while
	// the page is open (round 3) can resolve with another page pushed over it.
	LaunchedEffect(state.ownedAlbumId) {
		state.ownedAlbumId?.let { albumId ->
			val index = backStack.indexOfLast { (it as? Screen.ExternalAlbum)?.rgid == rgid }
			// B-404 review M2: with the album's cover, as Room holds it.
			val cover = albumOpener.coverFor(albumId)
			if (index >= 0) backStack[index] = Screen.CollectionDetail(albumId, "artist", coverArtId = cover)
		}
	}

	// lb-bot's detail when it has answered; before that the index mirror's (read from Room
	// before any request leaves), and only then whatever the route carried.
	val heading = state.detail?.title?.ifBlank { null }
		?: state.mirrorTitle.ifBlank { null }
		?: title
	val artist = state.detail?.artist?.ifBlank { null }
		?: state.mirrorArtist.ifBlank { null }
		?: artistName

	// Resolved in the viewmodel — library first, MusicBrainz second, nothing third
	// — so both affordances below agree and neither has to re-derive it. Null means
	// the artist genuinely cannot be identified, which is the one case where the
	// name must stay plain text.
	val openArtist: (() -> Unit)? = when (val target = state.artistTarget) {
		is ArtistTarget.Library -> {
			{ backStack.add(Screen.ArtistDetail(target.artistId)) }
		}

		is ArtistTarget.External -> {
			{ backStack.add(Screen.ExternalArtist(target.artistMbid, target.name.ifBlank { artist })) }
		}

		null -> null
	}

	// This page and its artist sibling were the only content-bearing destinations
	// in the whole graph with no cover theming at all — reached straight from
	// fully-washed surfaces (the similar-albums row, the discography shelf, the
	// Fresh grid), so arriving here was an abrupt drop to the flat app scheme.
	//
	// It follows the DETAIL-screen pattern rather than `Washed`: `BrowsingAmbient`
	// takes no argument and seeds from the NOW-PLAYING cover, which would have
	// tinted this page by whatever song happens to be playing instead of by the
	// record on screen.
	//
	// Seeded from the Cover Art Archive URL, because an unowned release has no
	// Navidrome cover id — that is what `paletteUrl` exists for. If the art does
	// not resolve, `wears` is false and the page is the app's own surface: an
	// unresolved cover is an absence, not a colour, and must never be fabricated
	// (B-404 review M1: nor borrowed for good from the page it was opened from).
	val appIsDark = rememberAppIsDark()
	// B-404: while the sleeve's colours are being read, the page wears the colours of the page it came
	// from (it drew the neutral surface and recoloured), and publishes its own for the next page.
	val ambientHolder = koinInject<AmbientColorHolder>()
	val initialSeed = remember { ambientHolder.last }
	val initialDark = remember { ambientHolder.lastDark }
	val coverColors = rememberCoverColorScheme(
		coverArtId = null,
		isDark = appIsDark,
		paletteUrl = LbBotManager.caaCoverUrl(rgid).ifBlank { null },
		initialSeed = initialSeed,
		initialDark = initialDark
	)
	LaunchedEffect(coverColors.seed, coverColors.isDark, coverColors.wears) {
		ambientHolder.publish(coverColors.publishedSeed(), coverColors.isDark)
	}
	val (washTop, _) = coverAmbientGradient(coverColors.seed, coverColors.isDark)
	val ambientTop = if (coverColors.wears) washTop else MaterialTheme.colorScheme.surface
	ForceSystemBars(coverColors.isDark)
	NavicTheme(coverColors.scheme, contentColor = onAmbientColor(ambientTop, coverColors.scheme)) {
	Box(Modifier.fillMaxSize()) {
	if (coverColors.wears) {
		// `coverArtId = null`, so this is the gradient wash WITHOUT the blurred
		// artwork layer behind it: `BlendBackground` draws through Coil from a
		// Navidrome cover id, and this release has none. The colour is still
		// genuinely the sleeve's — it is quantised from the same CAA image the
		// header shows — which is the part that matters. Teaching the blur layer
		// to take a URL as well is a separate change.
		CoverAmbientBackground(
			coverArtId = null,
			seed = coverColors.seed,
			isDark = coverColors.isDark,
			modifier = Modifier.fillMaxSize()
		)
	}
	val listState = rememberLazyListState()
	// The album page's rule: the title moves into the bar once the cover card has scrolled by.
	val scrolled by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
	val preferenceManager = koinInject<PreferenceManager>()
	val platformContext = LocalPlatformContext.current
	val tracks = state.tracklist?.tracks.orEmpty()
	Scaffold(
		containerColor = if (coverColors.wears) Color.Transparent else ambientTop,
		topBar = {
			// The album page's bar: transparent over the cover card, the page's surface once
			// the list has scrolled under it.
			val barAlpha by animateFloatAsState(if (listState.canScrollBackward) 1f else 0f)
			NestedTopBar(colors = TopAppBarDefaults.topAppBarColors(
				containerColor = ambientTop.copy(alpha = barAlpha)
			), title = {
				AnimatedVisibility(scrolled, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
					Text(heading, maxLines = 1, overflow = TextOverflow.Ellipsis)
				}
			})
		},
		bottomBar = {
			val scrollManager = LocalBottomBarScrollManager.current
			val preferVisible =
				preferenceManager.bottomBarVisibilityMode == BottomBarVisibilityMode.AllScreens
			if (!platformContext.isLandscape() && preferVisible) {
				RootBottomBar(scrolled = scrollManager.isTriggered)
			}
		}
	) { innerPadding ->
		// The album page's layout: the cover card and its title over the wash, the buttons in
		// its heading row's capsules, then the tracks as its segmented rows.
		LazyColumn(
			state = listState,
			modifier = Modifier.fillMaxSize(),
			contentPadding = innerPadding + PaddingValues(bottom = 24.dp)
		) {
			item(key = "heading") {
				ExternalAlbumHeading(
					rgid = rgid,
					title = heading,
					artist = artist,
					fromLink = fromLink,
					onArtist = openArtist
				)
			}
			item(key = "buttons") {
				ExternalAlbumButtons(
					onViewArtist = openArtist,
					// Album-level, on the routes that exist (lb-bot's wishlist is per
					// release-group); only once the page knows where this album stands.
					control = wishlistUi,
					refusal = state.request.wishlist?.refusal,
					onWishlist = viewModel::wishlistAct
				)
			}
			item(key = "request") {
				RequestBox(
					// B-408: "only an admin can" for a non-admin of a server that can; nothing before the welcome.
					support = requestSupport(lbBot.isConfigured, downloadsAccess, lbBot.supportsSourcePicker)
						.besideWishlist(wishlistUi),
					fill = ledger.firstOrNull { it.key == rgid },
					indexed = state.indexed,
					request = state.request,
					detail = state.detail,
					wishlistAvailable = lbBot.supportsWishlist && state.request.wishlist?.entry(rgid) == null,
					ownedAlbumId = state.ownedAlbumId,
					onFindSources = viewModel::findSources,
					onSelectEdition = viewModel::selectEdition,
					onSelectSource = viewModel::selectSource,
					onRequest = viewModel::request,
					onQuality = viewModel::setQuality,
					onAction = viewModel::fillAction,
					onOpenAlbum = { albumId -> openAlbum(albumId, "artist", false) },
					// A stage of another height (a tall source list giving way to a short request)
					// left the box above the view with the page on the tracklist (seen on the AVD).
					// When the box's top is scrolled off, it is brought back as it changes.
					onStageKindChanged = {
						val first = listState.firstVisibleItemIndex
						if (first > REQUEST_ITEM || (first == REQUEST_ITEM && listState.firstVisibleItemScrollOffset > 0)) {
							scope.launch { listState.animateScrollToItem(REQUEST_ITEM) }
						}
					}
				)
			}
			// lb-bot's About, the only one an unowned album can have. No answer is no row and
			// no gap; an article that arrives later comes in under the box.
			collectionDetailScreenAboutRow(
				text = aboutText,
				meta = state.meta,
				onOpen = viewModel::openAbout
			)
			// Worbus P1: where the record can be found (lb-bot's `findIt`), its own section under the
			// About row, in both downloads modes; no `findIt` is no section.
			findItRow(state.meta?.findIt)
			// Not fatal, and worth saying: the album is still fully downloadable through the
			// picker above. What is lost is the index row, so this release keeps listing as
			// missing on the artist page until a rescan.
			if (state.indexAddFailed) {
				item(key = "index-failed") {
					Text(
						// Worbus P1: "Downloading still works" only where it does.
						stringResource(
							if (downloads.isOn) Res.string.info_external_album_index_failed
							else Res.string.info_external_album_index_failed_off
						),
						style = MaterialTheme.typography.bodySmall,
						color = MaterialTheme.colorScheme.onSurfaceVariant,
						textAlign = TextAlign.Center,
						modifier = Modifier.fillMaxWidth().padding(horizontal = 31.dp, vertical = 4.dp)
					)
				}
			}
			if (state.loading) {
				// The tracklist's waiting rows (audit L1-05: a spinner, then a hard cut).
				rowPlaceholders("tracks", height = 64.dp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
			} else {
				// Clips (stage B): Play clips heads the track list it plays (review finding 2: not in the
				// capsule row, which stays as it was). It folds in when clips turn out to be offered.
				item(key = "clips-header") {
					Fold(visible = clipsOffered && tracks.isNotEmpty()) {
						PlayClipsButton(
							running = clipState.walkCount != null && clipState.active,
							onClick = viewModel::playClips
						)
					}
				}
				// No `present` counting anywhere: presenceKnown is false here by definition,
				// so every row is just the canonical tracklist.
				itemsIndexed(tracks, key = { _, track -> "t:${track.position}:${track.title}" }) { index, track ->
					ExternalTrackRow(
						track = track,
						shapes = segmentedShapes(index = index, count = tracks.size),
						previewsAvailable = previewsAvailable,
						busy = previewBusy == track.position,
						anyBusy = previewBusy != null,
						missing = previewMissing == track.position,
						onPreview = { viewModel.preview(track.position, track.title) },
						// Clips (stage B): only where the full-length preview is not there (it wins).
						clip = if (clipsOffered) clipState.takeIf { it.row == index }?.phase ?: ClipPhase.IDLE else null,
						clipProgress = viewModel.clipProgress,
						onClip = { viewModel.clip(index) }
					)
				}
				if (clipsOffered && tracks.isNotEmpty()) {
					item(key = "clips-source") {
						Text(
							stringResource(Res.string.clips_source),
							style = MaterialTheme.typography.bodySmall,
							color = MaterialTheme.colorScheme.onSurfaceVariant,
							modifier = Modifier.fillMaxWidth().padding(horizontal = 31.dp, vertical = 10.dp)
						)
					}
				}
			}
		}
	}
	}  // Box
	}  // NavicTheme

	if (state.aboutOpen) {
		AboutSheet(
			title = heading,
			meta = state.meta,
			onDismissRequest = viewModel::dismissAbout,
			coverArtId = null,
			// Washed in the sleeve, as the page is: an unowned release has no Navidrome cover id.
			paletteUrl = LbBotManager.caaCoverUrl(rgid).ifBlank { null }
		)
	}
}

/**
 * The album page's heading (`CollectionDetailScreenHeadingRow`) for a release with no Navidrome
 * cover: the Cover Art Archive's front as the floating card, the title, the artist as a link
 * wherever there is somewhere for it to go, and where the album stands.
 */
@Composable
private fun ExternalAlbumHeading(
	rgid: String,
	title: String,
	artist: String,
	fromLink: Boolean,
	onArtist: (() -> Unit)?
) {
	val coverCardShape = ContinuousRoundedRectangle(18.dp)
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.padding(top = 24.dp, bottom = 6.dp),
		contentAlignment = Alignment.Center
	) {
		RemoteCoverArt(
			url = LbBotManager.caaCoverUrl(rgid),
			contentDescription = title,
			shape = coverCardShape,
			modifier = Modifier
				.size(212.dp)
				.dropShadow(coverCardShape, Shadow(radius = 30.dp, color = Color.Black, alpha = 0.5f))
		)
	}
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 31.dp)
			.padding(top = 10.dp, bottom = 8.dp),
		horizontalAlignment = Alignment.CenterHorizontally
	) {
		Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
		// The name itself is a control wherever the artist can be identified: a credit beside
		// an album is the thing a person reaches for.
		if (artist.isNotBlank()) {
			Text(
				artist,
				color = if (onArtist != null) MaterialTheme.colorScheme.primary
				else LocalContentColor.current.copy(alpha = 0.7f),
				style = MaterialTheme.typography.bodyMedium,
				fontFamily = defaultFont(grade = 100, round = 100f),
				modifier = if (onArtist != null) Modifier.clickable(onClick = onArtist) else Modifier
			)
		}
		Text(
			stringResource(Res.string.title_missing_album),
			color = LocalContentColor.current.copy(alpha = 0.7f),
			style = MaterialTheme.typography.bodySmall,
			fontFamily = defaultFont(grade = 100, round = 100f)
		)
		if (fromLink) {
			StatePill(
				Pill(FillText.Res(Res.string.request_found_from_link), PillTone.NEUTRAL),
				modifier = Modifier.padding(top = 8.dp)
			)
		}
	}
}

/**
 * The album page's heading buttons (`CollectionDetailScreenHeadingRowButtons`): a glass capsule
 * for the artist, kept as a button because a coloured name is only obvious once you have already
 * guessed, and the wishlist, lb-bot's per release-group (there is no artist-level one). The
 * artist's is left out when nothing identifies the artist, the wishlist's while the page does not
 * know where the album stands ([control] null: not read yet, a hub without the routes, or the
 * server has not said who the user is). Finding sources is the request box's, under these.
 *
 * Non-admin asks: the capsule says the row's state ([wishlistControl]) and acts only to add, ask, or
 * (an admin, an older lb-bot) remove; under the buttons one line says where an ask stands, the
 * decline note, Withdraw on the user's own row, and lb-bot's words for a refused write.
 */
@Composable
private fun ExternalAlbumButtons(
	onViewArtist: (() -> Unit)?,
	control: WishlistControl?,
	refusal: WishlistWrite.Refused?,
	onWishlist: (WishlistAction) -> Unit
) {
	if (onViewArtist == null && control == null) return
	Column(modifier = Modifier.padding(horizontal = 31.dp, vertical = 10.dp)) {
		// Review finding 11: the capsules grow with the font (one height for both), never shrink their words.
		Row(
			modifier = Modifier.height(IntrinsicSize.Min),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp)
		) {
			val glassColors = ButtonDefaults.outlinedButtonColors(
				containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.5f)
			)
			onViewArtist?.let { open ->
				OutlinedButton(
					modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp),
					onClick = open,
					shape = ContinuousCapsule,
					colors = glassColors
				) {
					Icon(Icons.Outlined.Artist, null, modifier = Modifier.size(22.dp).padding(end = 4.dp))
					Text(
						stringResource(Res.string.action_view_artist),
						textAlign = TextAlign.Center,
						fontFamily = defaultFont(round = 100f)
					)
				}
			}
			control?.let { c ->
				val listed = c.label != WishlistLabel.ADD && c.label != WishlistLabel.ASK
				OutlinedButton(
					modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 44.dp),
					onClick = { c.action?.takeIf { c.capsuleActs }?.let(onWishlist) },
					// A state with nothing to do on a tap is shown, not offered (Withdraw is its own button).
					enabled = c.capsuleActs,
					shape = ContinuousCapsule,
					colors = glassColors
				) {
					Icon(
						if (listed) Icons.Filled.Favorite else Icons.Outlined.Favorite,
						null,
						modifier = Modifier.size(22.dp).padding(end = 4.dp)
					)
					Text(
						// Residual R1: no line cap, so the capsule grows with the words and never cuts them.
						stringResource(wishlistLabelRes(c.label)),
						textAlign = TextAlign.Center,
						fontFamily = defaultFont(round = 100f)
					)
				}
			}
		}
		if (control != null) WishlistLine(control, refusal, onWishlist)
	}
}

/** The control's line: lb-bot's refusal first (it is the newest thing said), else the sentence and the note. */
@Composable
private fun WishlistLine(control: WishlistControl, refusal: WishlistWrite.Refused?, onWishlist: (WishlistAction) -> Unit) {
	val refused = refusal?.let { it.message.ifBlank { stringResource(Res.string.wishlist_write_try_again) } }
	val sentence = control.sentence?.let { stringResource(wishlistSentenceRes(it)) }
	val withdraw = control.action == WishlistAction.WITHDRAW
	val lines = listOfNotNull(refused, sentence, control.note.ifBlank { null })
	// Residual (finding 4's fallback): the line is always composed, empty when there is nothing to say, so a refusal
	// appearing is a change inside an existing live region, which TalkBack speaks.
	Row(
		modifier = Modifier.fillMaxWidth()
			.then(if (lines.isEmpty() && !withdraw) Modifier else Modifier.padding(top = 6.dp))
			.animateContentSize(),
		verticalAlignment = Alignment.CenterVertically
	) {
		// Review finding 4: a refusal is said to TalkBack as it appears (the line stays readable beside the control).
		Column(
			Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
			verticalArrangement = Arrangement.spacedBy(2.dp)
		) {
			lines.forEach { line ->
				Text(
					line,
					style = MaterialTheme.typography.bodyMedium,
					color = MaterialTheme.colorScheme.onSurfaceVariant
				)
			}
		}
		if (withdraw) {
			TextButton(onClick = { onWishlist(WishlistAction.WITHDRAW) }) {
				Text(stringResource(Res.string.action_withdraw))
			}
		}
	}
}

private fun wishlistLabelRes(label: WishlistLabel): StringResource = when (label) {
	WishlistLabel.ADD -> Res.string.title_wishlist
	WishlistLabel.ASK -> Res.string.action_ask_for_album
	WishlistLabel.ON_WISHLIST -> Res.string.request_on_wishlist
	WishlistLabel.LISTED -> Res.string.wishlist_label_listed
	WishlistLabel.ASKED -> Res.string.wishlist_label_asked
	WishlistLabel.DECLINED -> Res.string.wishlist_label_declined
}

internal fun wishlistSentenceRes(sentence: WishlistSentence): StringResource = when (sentence) {
	WishlistSentence.ASKED -> Res.string.wishlist_sentence_asked
	WishlistSentence.WANTED -> Res.string.wishlist_sentence_wanted
	WishlistSentence.SAVED_OFF -> Res.string.wishlist_saved_off
	WishlistSentence.ADMIN_WAITING -> Res.string.wishlist_sentence_admin_waiting
}

/**
 * One track of the canonical tracklist, as the album page's segmented row: its number, its
 * title, and a 30-second preview where the sidecar is there. "Not found" stays on the row that
 * asked, because an empty resolve is an answer about that track, not a failure of the page.
 */
@Composable
private fun ExternalTrackRow(
	track: LbTrack,
	shapes: ListItemShapes,
	previewsAvailable: Boolean,
	busy: Boolean,
	anyBusy: Boolean,
	missing: Boolean,
	onPreview: () -> Unit,
	/** Clips (stage B): this row's clip phase where the rows offer clips, else null. */
	clip: ClipPhase? = null,
	clipProgress: StateFlow<Float>? = null,
	onClip: () -> Unit = {}
) {
	val colors = ListItemDefaults.segmentedColors(
		containerColor = SongRowDefaults.containerColor(false),
		contentColor = SongRowDefaults.contentColor(false),
		disabledContainerColor = SongRowDefaults.containerColor(false),
		disabledContentColor = SongRowDefaults.contentColor(false),
		disabledLeadingContentColor = SongRowDefaults.supportingContentColor(false),
		disabledSupportingContentColor = SongRowDefaults.supportingContentColor(false),
		disabledTrailingContentColor = SongRowDefaults.supportingContentColor(false)
	)
	if (clip != null && clipProgress != null) {
		ExternalClipRow(track, shapes, colors, clip, clipProgress, onClip)
		return
	}
	SegmentedListItem(
		modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.5.dp),
		contentPadding = SongRowDefaults.ContentPadding,
		onClick = onPreview,
		enabled = previewsAvailable && !anyBusy,
		shapes = shapes,
		colors = colors,
		verticalAlignment = Alignment.CenterVertically,
		leadingContent = {
			Text(
				text = track.position.toString(),
				modifier = Modifier.width(25.dp),
				style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
				color = SongRowDefaults.supportingContentColor(false),
				maxLines = 1,
				textAlign = TextAlign.Center,
				autoSize = TextAutoSize.StepBased(6.sp, 13.sp)
			)
		},
		content = {
			Column {
				Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
				if (missing) {
					Text(stringResource(Res.string.preview_none_found), style = MaterialTheme.typography.bodySmall)
				}
			}
		},
		// Offered only when the sidecar is actually there. Absent previews render nothing at
		// all, the same rule the rest of the lb-bot layer follows.
		trailingContent = if (previewsAvailable) {
			{
				if (busy) {
					CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
				} else {
					Icon(
						Icons.Filled.Play,
						contentDescription = stringResource(Res.string.action_preview_track),
						modifier = Modifier.size(20.dp)
					)
				}
			}
		} else null
	)
}

/**
 * A track row where the rows offer clips (design §4.2): the row itself is not a control, its trailing
 * 48 dp node is ([ClipControl]). What a tap came to ("No clip of this track", "Couldn't check for a
 * clip", "This clip couldn't be played") is said under the title, folded in and out so the rows below
 * move rather than jump, and read out by a screen reader as it appears (a polite live region).
 */
@Composable
private fun ExternalClipRow(
	track: LbTrack,
	shapes: ListItemShapes,
	colors: androidx.compose.material3.ListItemColors,
	phase: ClipPhase,
	progress: StateFlow<Float>,
	onClip: () -> Unit
) {
	val outcome = when (phase) {
		ClipPhase.NONE -> Res.string.clip_none
		ClipPhase.COULD_NOT_CHECK -> Res.string.clip_could_not_check
		ClipPhase.FAILED -> Res.string.clip_failed
		else -> null
	}
	// Kept while the line folds away, so it does not empty first.
	var said by remember { mutableStateOf(outcome) }
	if (outcome != null) said = outcome
	// Review finding 1 (the asks lane's Ruling 24) and Ruling 20 R1: what TalkBack is told is one
	// always-composed, polite live node holding the outcome alone, "" with none. It empties while a clip
	// loads, so a retry that ends the same way is announced again, and an outcome clearing (another row,
	// Play clips, a reset) says nothing. The row's title is its own text, read as any row's.
	val outcomeText = outcome?.let { stringResource(it) }
	SegmentedListItem(
		modifier = Modifier.padding(horizontal = 16.dp, vertical = 1.5.dp),
		contentPadding = SongRowDefaults.ContentPadding,
		shapes = shapes,
		colors = colors,
		verticalAlignment = Alignment.CenterVertically,
		leadingContent = {
			Text(
				text = track.position.toString(),
				modifier = Modifier.width(25.dp),
				style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
				color = SongRowDefaults.supportingContentColor(false),
				maxLines = 1,
				textAlign = TextAlign.Center,
				autoSize = TextAutoSize.StepBased(6.sp, 13.sp)
			)
		},
		content = {
			Column {
				Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
		},
		trailingContent = {
			ClipControl(phase = phase, progress = progress, title = track.title, onClick = onClip)
		}
	)
}

/**
 * Play clips / Stop clips, at the head of the track list (design §4.1): every row's clip in order,
 * skipping rows with none and stopping on the first that could not be checked. Its label wraps rather
 * than shrinks at a large font scale.
 */
@Composable
private fun PlayClipsButton(running: Boolean, onClick: () -> Unit) {
	Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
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

/** The request box's place in the page's list: after the heading and its buttons. */
private const val REQUEST_ITEM = 2
