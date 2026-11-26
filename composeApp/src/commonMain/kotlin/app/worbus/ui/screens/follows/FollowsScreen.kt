package app.worbus.ui.screens.follows

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.worbus.di.LocalBottomBarScrollManager
import app.worbus.di.LocalNavStack
import app.worbus.di.LocalPlatformContext
import app.worbus.di.isLandscape
import app.worbus.domain.manager.LbFollow
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.manager.WishlistAgoUnit
import app.worbus.domain.manager.wishlistAgo
import app.worbus.domain.models.settings.BottomBarVisibilityMode
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Artist
import app.worbus.ui.components.common.ContentUnavailable
import app.worbus.ui.components.common.GroupHeader
import app.worbus.ui.components.common.LibraryRow
import app.worbus.ui.components.common.LibraryRowCover
import app.worbus.ui.components.common.LibraryRowDefaults
import app.worbus.ui.components.common.RemoteCoverArt
import app.worbus.ui.components.common.SegmentedListButton
import app.worbus.ui.components.common.SegmentedListButtonDefaults
import app.worbus.ui.components.common.SegmentedListItemDefaults
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.layouts.NestedTopBar
import app.worbus.ui.components.layouts.PullToRefreshBox
import app.worbus.ui.components.layouts.RootBottomBar
import app.worbus.ui.components.sheets.ModalBottomSheet
import app.worbus.ui.components.sheets.SheetHeader
import app.worbus.ui.components.common.RowPlaceholder
import app.worbus.ui.navigation.Screen
import app.worbus.ui.util.animatedItem
import app.worbus.ui.util.withoutTop
import androidx.compose.foundation.layout.size
import kotlin.time.Clock
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.action_follow_again
import worbus.composeapp.generated.resources.action_open_artist
import worbus.composeapp.generated.resources.action_retry
import worbus.composeapp.generated.resources.action_unfollow_artist
import worbus.composeapp.generated.resources.count_days_ago
import worbus.composeapp.generated.resources.count_hours_ago
import worbus.composeapp.generated.resources.count_minutes_ago
import worbus.composeapp.generated.resources.follow_adds_by_itself
import worbus.composeapp.generated.resources.follow_last_coming
import worbus.composeapp.generated.resources.follow_last_none
import worbus.composeapp.generated.resources.follow_last_out
import worbus.composeapp.generated.resources.follow_release_asked_for
import worbus.composeapp.generated.resources.follow_release_coming
import worbus.composeapp.generated.resources.follow_release_declined
import worbus.composeapp.generated.resources.follow_release_in_library
import worbus.composeapp.generated.resources.follow_release_on_wishlist
import worbus.composeapp.generated.resources.follow_release_out
import worbus.composeapp.generated.resources.follow_release_removed
import worbus.composeapp.generated.resources.follow_release_waiting
import worbus.composeapp.generated.resources.follow_release_waiting_note
import worbus.composeapp.generated.resources.follow_type_albums
import worbus.composeapp.generated.resources.follow_type_eps
import worbus.composeapp.generated.resources.follow_type_singles
import worbus.composeapp.generated.resources.follow_types_three
import worbus.composeapp.generated.resources.follow_types_two
import worbus.composeapp.generated.resources.follow_unfollowed
import worbus.composeapp.generated.resources.follows_empty
import worbus.composeapp.generated.resources.follows_older
import worbus.composeapp.generated.resources.follows_section_artists
import worbus.composeapp.generated.resources.follows_section_releases
import worbus.composeapp.generated.resources.follows_server_stop
import worbus.composeapp.generated.resources.follows_status_checked
import worbus.composeapp.generated.resources.follows_status_failed
import worbus.composeapp.generated.resources.follows_unavailable
import worbus.composeapp.generated.resources.follows_write_failed
import worbus.composeapp.generated.resources.title_follows
import worbus.composeapp.generated.resources.wishlist_ago_just_now

/**
 * Follow an artist (I-007), Task A2: the artists the caller follows, newest first, and the releases lb-bot's watcher
 * recorded for them, from Fresh's "Following" link. Desktop's twin is `lbbot-follows-route.tsx` (lane D): the same
 * rows, sections, states, status line, server-stop sentence and empty text. A row opens the artist; its long press
 * offers Unfollow, which keeps the row where it is, dimmed, with "Follow again" until the page is left.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FollowsScreen() {
	val viewModel = koinViewModel<FollowsViewModel>()
	val state by viewModel.state.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val platformContext = LocalPlatformContext.current
	val scope = rememberCoroutineScope()
	var refreshing by remember { mutableStateOf(false) }
	var menuFor by remember { mutableStateOf<FollowShown?>(null) }

	fun openArtist(follow: LbFollow) {
		backStack.add(
			if (follow.artistId.isNotBlank()) Screen.ArtistDetail(follow.artistId, state.artistArt[follow.artistId])
			else Screen.ExternalArtist(follow.mbid, follow.name)
		)
	}

	Scaffold(
		topBar = { NestedTopBar(title = { Text(stringResource(Res.string.title_follows)) }) },
		bottomBar = {
			val scrollManager = LocalBottomBarScrollManager.current
			if (!platformContext.isLandscape() &&
				preferenceManager.bottomBarVisibilityMode == BottomBarVisibilityMode.AllScreens
			) {
				RootBottomBar(scrolled = scrollManager.isTriggered)
			}
		}
	) { innerPadding ->
		PullToRefreshBox(
			isRefreshing = refreshing,
			onRefresh = {
				scope.launch {
					refreshing = true
					viewModel.refresh().join()
					refreshing = false
				}
			},
			modifier = Modifier.padding(top = innerPadding.calculateTopPadding())
		) {
			LazyColumn(
				modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
				contentPadding = innerPadding.withoutTop() + PaddingValues(top = 8.dp, bottom = 24.dp),
				verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.SegmentedGap)
			) {
				// One first key whatever the state, so rows that arrive never land above the view (ui-ux §14).
				item(key = "top") {
					FollowsTop(state)
				}
				when (state.page) {
					FollowsPage.Loading -> items(4) { RowPlaceholder() }
					FollowsPage.Older, FollowsPage.Unavailable, FollowsPage.Empty -> item(key = "none") {
						Column(Modifier.fillMaxWidth().padding(vertical = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
							ContentUnavailable(
								modifier = Modifier.fillMaxWidth(),
								icon = Icons.Outlined.Artist,
								label = stringResource(
									when (state.page) {
										FollowsPage.Older -> Res.string.follows_older
										FollowsPage.Unavailable -> Res.string.follows_unavailable
										else -> Res.string.follows_empty
									}
								)
							)
							if (state.page == FollowsPage.Unavailable) {
								Button(onClick = { viewModel.refresh() }, modifier = Modifier.padding(top = 12.dp)) {
									Text(stringResource(Res.string.action_retry))
								}
							}
						}
					}
					FollowsPage.Content -> {
						item(key = "h-artists") {
							// B-563: section headers wrap rather than truncate at a large font.
							GroupHeader(
								stringResource(Res.string.follows_section_artists),
								state.rows.count { !it.gone },
								titleLines = Int.MAX_VALUE
							)
						}
						itemsIndexed(state.rows, key = { _, row -> "f:" + row.follow.mbid }) { index, row ->
							FollowRow(
								row = row,
								index = index,
								count = state.rows.size,
								coverArtId = state.artistArt[row.follow.artistId],
								autoAddOn = !state.serverStop,
								busy = row.follow.mbid in state.busy,
								onOpen = { openArtist(row.follow) },
								onMenu = { menuFor = row },
								onFollowAgain = { viewModel.followAgain(row) },
								modifier = animatedItem()
							)
						}
						if (state.releases.isNotEmpty()) {
							item(key = "h-releases") {
								GroupHeader(stringResource(Res.string.follows_section_releases), state.releases.size, titleLines = Int.MAX_VALUE)
							}
							itemsIndexed(state.releases, key = { _, r -> "r:" + r.release.rgid }) { index, r ->
								ReleaseRow(
									row = r,
									index = index,
									count = state.releases.size,
									onOpen = {
										backStack.add(
											Screen.ExternalAlbum(rgid = r.release.rgid, artistName = r.release.artist, title = r.release.title)
										)
									},
									modifier = animatedItem()
								)
							}
						}
					}
				}
			}
		}
	}

	menuFor?.let { row ->
		ModalBottomSheet(onDismissRequest = { menuFor = null }) {
			val text = followRowText(row.follow, !state.serverStop)
			SheetHeader(row.follow.name.ifBlank { row.follow.mbid }, (listOf(text.line) + text.state).joinToString(" · "))
			// One scrolling column (the sheet rule), so a large font in landscape still reaches both buttons.
			Column(
				Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp)
			) {
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						menuFor = null
						openArtist(row.follow)
					},
					colors = SegmentedListButtonDefaults.colors(),
					shapes = SegmentedListButtonDefaults.shapes(index = 0, count = 2)
				) { Text(stringResource(Res.string.action_open_artist)) }
				SegmentedListButton(
					modifier = Modifier.fillMaxWidth(),
					onClick = {
						menuFor = null
						if (row.gone) viewModel.followAgain(row) else viewModel.unfollow(row)
					},
					colors = SegmentedListButtonDefaults.colors(),
					shapes = SegmentedListButtonDefaults.shapes(index = 1, count = 2)
				) {
					Text(stringResource(if (row.gone) Res.string.action_follow_again else Res.string.action_unfollow_artist))
				}
			}
		}
	}

	LaunchedEffect(Unit) { viewModel.refresh() }
}

/** The status line, the server stop and a write's refusal, under the title: always composed (one first key). */
@Composable
private fun FollowsTop(state: FollowsUi) {
	Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
		val status = statusText(state.status)
		if (status != null) {
			Text(status, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
		}
		if (state.serverStop) {
			Text(
				stringResource(Res.string.follows_server_stop),
				style = MaterialTheme.typography.bodyMedium,
				color = MaterialTheme.colorScheme.onSurfaceVariant
			)
		}
		// A write's refusal: a polite live line beside the rows it is about.
		val error = state.error
		Text(
			when {
				error == null -> ""
				error.isBlank() -> stringResource(Res.string.follows_write_failed)
				else -> error
			},
			style = MaterialTheme.typography.bodyMedium,
			color = MaterialTheme.colorScheme.error,
			modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
		)
	}
}

@Composable
private fun statusText(status: FollowsStatus): String? {
	val now = Clock.System.now().toEpochMilliseconds() / 1000.0
	return when (status) {
		FollowsStatus.None -> null
		is FollowsStatus.Checked -> {
			val ago = wishlistAgo(status.at, now)
			val words = when (ago.unit) {
				WishlistAgoUnit.JUST_NOW -> stringResource(Res.string.wishlist_ago_just_now)
				WishlistAgoUnit.MINUTES -> pluralStringResource(Res.plurals.count_minutes_ago, ago.count, ago.count)
				WishlistAgoUnit.HOURS -> pluralStringResource(Res.plurals.count_hours_ago, ago.count, ago.count)
				WishlistAgoUnit.DAYS -> pluralStringResource(Res.plurals.count_days_ago, ago.count, ago.count)
			}
			stringResource(Res.string.follows_status_checked, words)
		}
		is FollowsStatus.Failed ->
			stringResource(Res.string.follows_status_failed, followClockText(status.at, now, TimeZone.currentSystemDefault()))
	}
}

/** "Albums and EPs". */
@Composable
internal fun followTypesText(types: List<String>): String {
	val words = followTypeWords(types).map {
		stringResource(
			when (it) {
				FollowTypeWord.ALBUMS -> Res.string.follow_type_albums
				FollowTypeWord.EPS -> Res.string.follow_type_eps
				FollowTypeWord.SINGLES -> Res.string.follow_type_singles
			}
		)
	}
	return when (words.size) {
		0 -> ""
		1 -> words[0]
		2 -> stringResource(Res.string.follow_types_two, words[0], words[1])
		else -> stringResource(Res.string.follow_types_three, words[0], words[1], words[2])
	}
}

/**
 * A follow's text: its types and its newest release, then "Adds by itself" when its switch is on (or the server
 * stop) on a line of its own (B-563, Ruling 28: the ellipsis never eats it).
 */
@Composable
private fun followRowText(follow: LbFollow, autoAddOn: Boolean): FollowsRowText {
	val last = when (val line = followLastLine(follow.last)) {
		FollowLastLine.None -> stringResource(Res.string.follow_last_none)
		is FollowLastLine.Coming -> stringResource(Res.string.follow_last_coming, line.date, line.title)
		is FollowLastLine.Out -> stringResource(Res.string.follow_last_out, line.date, line.title)
	}
	val auto = when (followAutoWords(follow.auto, autoAddOn)) {
		FollowAutoWords.NONE -> null
		FollowAutoWords.ADDS -> stringResource(Res.string.follow_adds_by_itself)
		// Ruling 13: the server stop is said instead of "Adds by itself".
		FollowAutoWords.STOPPED -> stringResource(Res.string.follows_server_stop)
	}
	return followsFollowRowText(followTypesText(follow.types), last, auto)
}

@Composable
private fun FollowRow(
	row: FollowShown,
	index: Int,
	count: Int,
	coverArtId: String?,
	autoAddOn: Boolean,
	busy: Boolean,
	onOpen: () -> Unit,
	onMenu: () -> Unit,
	onFollowAgain: () -> Unit,
	modifier: Modifier
) {
	val follow = row.follow
	val text = if (row.gone) FollowsRowText("", emptyList()) else followRowText(follow, autoAddOn)
	LibraryRow(
		title = follow.name.ifBlank { follow.mbid },
		line = if (row.gone) stringResource(Res.string.follow_unfollowed) else text.line,
		stateLines = text.state,
		onClick = onOpen,
		onLongClick = onMenu,
		shapes = segmentedShapes(index, count),
		busy = busy,
		gutter = false,
		art = {
			// The library's picture when it holds the artist (one Room read a page), else the named placeholder.
			LibraryRowCover(
				coverArtId = coverArtId.takeIf { follow.artistId.isNotBlank() },
				name = follow.name,
				artist = true
			)
		},
		trailing = if (row.gone) {
			{ TextButton(onClick = onFollowAgain, enabled = !busy) { Text(stringResource(Res.string.action_follow_again)) } }
		} else null,
		modifier = modifier.alpha(if (row.gone) 0.6f else 1f)
	)
}

@Composable
private fun ReleaseRow(row: FollowsReleaseRow, index: Int, count: Int, onOpen: () -> Unit, modifier: Modifier) {
	val release = row.release
	val words = when (row.text.word) {
		FollowReleaseWord.COMING -> stringResource(Res.string.follow_release_coming)
		FollowReleaseWord.OUT -> stringResource(Res.string.follow_release_out)
		FollowReleaseWord.ON_WISHLIST -> stringResource(Res.string.follow_release_on_wishlist)
		FollowReleaseWord.ASKED_FOR -> stringResource(Res.string.follow_release_asked_for)
		FollowReleaseWord.DECLINED -> stringResource(Res.string.follow_release_declined)
		FollowReleaseWord.REMOVED -> stringResource(Res.string.follow_release_removed)
		FollowReleaseWord.IN_LIBRARY -> stringResource(Res.string.follow_release_in_library)
		FollowReleaseWord.WAITING ->
			if (row.text.waiting.isBlank()) stringResource(Res.string.follow_release_waiting)
			else stringResource(Res.string.follow_release_waiting_note, row.text.waiting)
	}
	val text = followsReleaseRowText(release.artist, release.releaseDate, release.type, words, row.text.note)
	LibraryRow(
		title = release.title.ifBlank { release.rgid },
		// B-563, Ruling 28: artist · date · type (review M6, the desktop's row), then the state words and lb-bot's note
		// on lines of their own, so the ellipsis on the facts never eats them.
		line = text.line.ifBlank { null },
		stateLines = text.state,
		onClick = onOpen,
		shapes = segmentedShapes(index, count),
		gutter = false,
		art = {
			RemoteCoverArt(
				modifier = Modifier.size(LibraryRowDefaults.ArtSize),
				url = release.coverUrl.ifBlank { null },
				placeholderName = release.title
			)
		},
		modifier = modifier
	)
}
