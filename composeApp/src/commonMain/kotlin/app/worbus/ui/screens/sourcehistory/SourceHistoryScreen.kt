package app.worbus.ui.screens.sourcehistory

import app.worbus.ui.util.ContentSwap
import app.worbus.domain.manager.historyRereadWanted
import app.worbus.domain.manager.historyRead
import app.worbus.domain.manager.historyEmptyState
import app.worbus.domain.manager.formatListenedAt
import app.worbus.domain.manager.HistoryEmpty
import worbus.composeapp.generated.resources.attention_notice_unreachable
import kotlinx.datetime.TimeZone
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import worbus.composeapp.generated.resources.Res
import worbus.composeapp.generated.resources.source_history_earlier
import worbus.composeapp.generated.resources.source_history_need_you
import worbus.composeapp.generated.resources.source_history_need_you_empty
import app.worbus.icons.outlined.Check
import worbus.composeapp.generated.resources.source_history_empty
import worbus.composeapp.generated.resources.source_history_notice_older
import worbus.composeapp.generated.resources.source_history_notice_unreachable
import worbus.composeapp.generated.resources.source_history_requests
import worbus.composeapp.generated.resources.source_history_running
import worbus.composeapp.generated.resources.source_history_transfer_line
import worbus.composeapp.generated.resources.source_history_transfers
import worbus.composeapp.generated.resources.title_source_history
import worbus.composeapp.generated.resources.title_wishlist
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import app.worbus.di.LocalBottomBarScrollManager
import app.worbus.di.LocalNavStack
import app.worbus.di.LocalPlatformContext
import app.worbus.di.isLandscape
import app.worbus.domain.manager.ActivityTransfer
import app.worbus.domain.manager.HistoryRow
import app.worbus.domain.manager.LbFillEntry
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.manager.SourceHistorySection
import app.worbus.domain.manager.transfersShown
import app.worbus.domain.models.settings.BottomBarVisibilityMode
import app.worbus.icons.Icons
import app.worbus.icons.outlined.Download
import app.worbus.ui.components.common.rowPlaceholders
import app.worbus.ui.components.common.ContentUnavailable
import app.worbus.ui.components.common.FillButton
import app.worbus.ui.components.common.FillRow
import app.worbus.ui.components.common.GroupHeader
import app.worbus.ui.components.common.PageChips
import app.worbus.ui.components.common.SegmentedListItem
import app.worbus.ui.components.common.SegmentedListItemDefaults
import app.worbus.ui.components.common.SegmentedListItemDefaults.segmentedShapes
import app.worbus.ui.components.common.SongRowDefaults
import app.worbus.ui.components.common.fillRowColors
import app.worbus.ui.components.common.rememberFillClock
import app.worbus.ui.components.layouts.NestedTopBar
import app.worbus.ui.components.layouts.PullToRefreshBox
import app.worbus.ui.components.layouts.RootBottomBar
import app.worbus.ui.navigation.Screen
import app.worbus.ui.screens.downloads.RemoveAskDialog
import app.worbus.ui.screens.downloads.viewmodels.DownloadCenterViewModel
import app.worbus.ui.screens.downloads.viewmodels.WishlistViewModel
import app.worbus.ui.screens.downloads.wishlistSection
import app.worbus.ui.util.withoutTop
import worbus.composeapp.generated.resources.attention_failed
import worbus.composeapp.generated.resources.attention_needs_pick
import worbus.composeapp.generated.resources.source_history_gave_up
import worbus.composeapp.generated.resources.source_history_cancelled
import worbus.composeapp.generated.resources.source_history_verified
import worbus.composeapp.generated.resources.source_history_placed
import app.worbus.domain.manager.LbBotManager
import app.worbus.ui.components.common.FillText
import app.worbus.ui.components.common.PillTone
import app.worbus.ui.components.common.Pill
import app.worbus.ui.components.sheets.lbUnavailableRes
import app.worbus.ui.components.sheets.rememberLbTooOld
import app.worbus.ui.util.animatedItem
import app.worbus.domain.manager.HistoryOpen
import app.worbus.domain.manager.historyOpenTarget
import app.worbus.ui.components.common.LibraryRowCover
import app.worbus.ui.components.common.LibraryRowDefaults
import app.worbus.ui.components.common.RemoteCoverArt
import org.jetbrains.compose.resources.pluralStringResource
import worbus.composeapp.generated.resources.attention_missing_off
import worbus.composeapp.generated.resources.attention_tracks_missing

/**
 * Source history (P6; it was the Downloads page's Fills and Wishlist chips, "Activity" in the avatar
 * menu): *Requests* (Running over Earlier, lb-bot's ledger joined with this device's), *Transfers*
 * (the file-level rows, drawn only when lb-bot lists any) and *Wishlist* (`WishlistSection`, moved
 * whole). A row this device holds has its buttons; a row only lb-bot knows has Open album alone.
 */
@Composable
fun SourceHistoryScreen(initial: SourceHistorySection = SourceHistorySection.Requests) {
	val viewModel = koinViewModel<SourceHistoryViewModel>()
	val actions = koinViewModel<DownloadCenterViewModel>()
	val wishlistViewModel = koinViewModel<WishlistViewModel>()
	val lbBot = koinInject<LbBotManager>()
	val groups by viewModel.groups.collectAsStateWithLifecycle()
	val server by viewModel.server.collectAsStateWithLifecycle()
	val transfers by viewModel.transfers.collectAsStateWithLifecycle()
	val wishlist by wishlistViewModel.state.collectAsStateWithLifecycle()
	val wishlisted by actions.wishlisted.collectAsStateWithLifecycle()
	val backStack = LocalNavStack.current
	val preferenceManager = koinInject<PreferenceManager>()
	val platformContext = LocalPlatformContext.current
	val loading by viewModel.loading.collectAsStateWithLifecycle()
	val zone = remember { TimeZone.currentSystemDefault() }
	val lifecycleOwner = LocalLifecycleOwner.current
	val scope = rememberCoroutineScope()
	val now = rememberFillClock()
	val downloadsOn by viewModel.downloadsOn.collectAsStateWithLifecycle()

	var section by rememberSaveable { mutableStateOf(initial) }
	var refreshing by remember { mutableStateOf(false) }
	val snackbar = remember { SnackbarHostState() }
	LaunchedEffect(Unit) { actions.actionMessages.collect { snackbar.showSnackbar(it) } }

	// lb-bot's half: on opening, then again every few seconds only while one of ITS rows is running
	// and the page is on screen. The device's rows move with the ledger and need no read.
	val serverRunning = historyRereadWanted(groups)
	LaunchedEffect(lifecycleOwner, serverRunning) {
		lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
			viewModel.load().join()
			while (serverRunning) {
				delay(SourceHistoryViewModel.RUNNING_REREAD_MS)
				viewModel.load().join()
			}
		}
	}

	val sections = buildList {
		add(SourceHistorySection.Requests)
		// Review M1 (second re-walk): the menu badge's set, gathered, as the desktop's Activity has its Need
		// you chip. Drawn while it holds rows, and kept while it is the one shown, so a row that leaves it
		// (a Retry) does not move the page off the chip.
		if (groups.needYou.isNotEmpty() || section == SourceHistorySection.NeedYou) add(SourceHistorySection.NeedYou)
		if (transfersShown(transfers)) add(SourceHistorySection.Transfers)
		add(SourceHistorySection.Wishlist)
	}
	val shown = section.takeIf { it in sections } ?: SourceHistorySection.Requests

	// Stage 2 M4: a gap opens the library's album with its gaps box, as To fix did (`historyOpenTarget`); the
	// opener reads Room's cover for it (B-404 review M2).
	val openLibraryAlbum = app.worbus.ui.navigation.rememberAlbumPageOpener()
	val openAlbum: (HistoryRow) -> Unit = { row ->
		when (val target = historyOpenTarget(row)) {
			is HistoryOpen.Library -> openLibraryAlbum(target.albumId, "attention", target.gaps)
			is HistoryOpen.External -> {
				backStack.add(Screen.ExternalAlbum(rgid = target.rgid, artistName = row.artist, title = row.album))
			}
			null -> Unit
		}
	}

	val liveRemove = wishlistViewModel.liveConfirm(wishlist)
	androidx.compose.runtime.LaunchedEffect(wishlist.confirmRemove != null && liveRemove == null) {
		if (wishlist.confirmRemove != null && liveRemove == null) wishlistViewModel.dismissRemove()
	}
	liveRemove?.let { ask ->
		RemoveAskDialog(ask, onConfirm = wishlistViewModel::confirmRemove, onDismissRequest = wishlistViewModel::dismissRemove)
	}

	Scaffold(
		topBar = {
			Column {
				NestedTopBar(title = { Text(stringResource(Res.string.title_source_history)) })
				PageChips(
					options = sections,
					selected = shown,
					label = { chip ->
						val n = when (chip) {
							SourceHistorySection.Requests -> groups.running.size + groups.earlier.size
							SourceHistorySection.NeedYou -> groups.needYou.size
							SourceHistorySection.Transfers -> transfers.size
							SourceHistorySection.Wishlist -> wishlist.items.size
						}
						if (n > 0) "${stringResource(chip.label)} ($n)" else stringResource(chip.label)
					},
					onSelect = { section = it }
				)
			}
		},
		bottomBar = {
			val scrollManager = LocalBottomBarScrollManager.current
			if (!platformContext.isLandscape() &&
				preferenceManager.bottomBarVisibilityMode == BottomBarVisibilityMode.AllScreens
			) {
				RootBottomBar(scrolled = scrollManager.isTriggered)
			}
		},
		snackbarHost = { SnackbarHost(snackbar) }
	) { innerPadding ->
		PullToRefreshBox(
			isRefreshing = refreshing,
			onRefresh = {
				scope.launch {
					refreshing = true
					viewModel.load().join()
					wishlistViewModel.load().join()
					refreshing = false
				}
			},
			modifier = Modifier.padding(top = innerPadding.calculateTopPadding())
		) {
			// B-435 (motion lane, 2026-11-14): the one content swap (ContentSwap.kt), old out then new in on the
			// page motion's times, so it follows the style and the speed. It was AnimatedContent's default, a
			// fade-through with a scale on fixed times the speed did not reach.
			ContentSwap(shown, modifier = Modifier.fillMaxSize(), label = "sourceHistorySection") { current ->
				LazyColumn(
					modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
					contentPadding = innerPadding.withoutTop() + PaddingValues(top = 8.dp, bottom = 24.dp),
					verticalArrangement = Arrangement.spacedBy(SegmentedListItemDefaults.SegmentedGap)
				) {
					when (current) {
						SourceHistorySection.Requests -> {
							// B4 (L4b-08): "No requests yet" only once lb-bot has answered with none.
							val empty = historyEmptyState(
								historyRead(server.status, loading),
								rows = groups.running.size + groups.earlier.size,
								asOf = server.lastAt.takeIf { server.last != null }
							)
							if (empty == HistoryEmpty.Older || empty is HistoryEmpty.Unreachable) {
								item(key = "notice") {
									val asOf = (empty as? HistoryEmpty.Unreachable)?.asOf
									// NB2: too old for this user says so (R26), not "couldn't reach".
									val tooOld = rememberLbTooOld()
									val notice = when {
										empty == HistoryEmpty.Older -> stringResource(Res.string.source_history_notice_older)
										tooOld -> stringResource(lbUnavailableRes(true, Res.string.source_history_notice_unreachable))
										asOf != null -> stringResource(
											Res.string.attention_notice_unreachable, formatListenedAt(asOf / 1000.0, zone)
										)
										else -> stringResource(Res.string.source_history_notice_unreachable)
									}
									Text(
										notice,
										style = MaterialTheme.typography.bodyMedium,
										color = MaterialTheme.colorScheme.onSurfaceVariant,
										modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp).then(animatedItem())
									)
								}
							}
							if (empty == HistoryEmpty.NoRequests) {
								item(key = "empty") {
									ContentUnavailable(
										modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp),
										icon = Icons.Outlined.Download,
										label = stringResource(Res.string.source_history_empty)
									)
								}
							}
							if (empty == HistoryEmpty.Skeleton) rowPlaceholders("history")
							historyGroup("running", Res.string.source_history_running, groups.running, now,
								actions, wishlisted, downloadsOn, openAlbum)
							historyGroup("earlier", Res.string.source_history_earlier, groups.earlier, now,
								actions, wishlisted, downloadsOn, openAlbum)
						}
						SourceHistorySection.NeedYou -> {
							if (groups.needYou.isEmpty()) {
								item(key = "need-you-empty") {
									ContentUnavailable(
										modifier = Modifier.fillMaxWidth().padding(vertical = 64.dp).then(animatedItem()),
										icon = Icons.Outlined.Check,
										label = stringResource(Res.string.source_history_need_you_empty)
									)
								}
							}
							historyGroup("need-you", Res.string.source_history_need_you, groups.needYou, now,
								actions, wishlisted, downloadsOn, openAlbum)
						}
						SourceHistorySection.Transfers -> transferRows(transfers)
						SourceHistorySection.Wishlist -> wishlistSection(
							state = wishlist,
							onOpen = { item ->
								backStack.add(Screen.ExternalAlbum(rgid = item.rgid, artistName = item.artist, title = item.title))
							},
							onRemove = { item, withdraw -> wishlistViewModel.requestRemove(item, withdraw) },
							canDecide = lbBot.supportsAsks,
							onDecide = wishlistViewModel::decide,
							onFindSources = { item ->
								backStack.add(Screen.ExternalAlbum(rgid = item.rgid, artistName = item.artist, title = item.title, findSources = true))
							},
							onToggleDeclined = wishlistViewModel::toggleDeclined,
							onRetry = { wishlistViewModel.load() }
						)
					}
				}
			}
		}
	}
}

private val SourceHistorySection.label
	get() = when (this) {
		SourceHistorySection.Requests -> Res.string.source_history_requests
		SourceHistorySection.NeedYou -> Res.string.source_history_need_you
		SourceHistorySection.Transfers -> Res.string.source_history_transfers
		SourceHistorySection.Wishlist -> Res.string.title_wishlist
	}

/**
 * Running or Earlier: a header and its rows, keyed by the request, so a fill that finishes moves from
 * one group to the other as the same row.
 */
private fun LazyListScope.historyGroup(
	key: String,
	title: org.jetbrains.compose.resources.StringResource,
	rows: List<HistoryRow>,
	now: State<Long>,
	actions: DownloadCenterViewModel,
	wishlisted: Set<String>,
	downloadsOn: Boolean,
	onOpenAlbum: (HistoryRow) -> Unit
) {
	if (rows.isEmpty()) return
	item(key = "header-$key") {
		GroupHeader(stringResource(title), count = rows.size, modifier = animatedItem())
	}
	itemsIndexed(rows, key = { _, row -> "request:${row.key}" }) { index, row ->
		// Review M1: drawn as its state is (lb-bot's later state wins), and with this device's buttons only
		// while it is drawn as this device's row, itself or with lb-bot's newer state on it (follow-ups L1).
		val entry: LbFillEntry = row.shown
		val mine = row.mine
		FillRow(
			fill = entry,
			now = now,
			shapes = segmentedShapes(index = index, count = rows.size),
			wishlistAvailable = mine && actions.wishlistSupported && entry.key !in wishlisted,
			// A row only lb-bot knows is opened, never retried, cancelled or dismissed from here:
			// it expires in lb-bot by itself, 6 to 24 hours on.
			lbBotOnly = !mine,
			pill = historyPill(entry, downloadsOn),
			canOpen = historyOpenTarget(row) != null,
			downloadsOn = downloadsOn,
			note = row.libraryAlbum.missingCount.takeIf { entry.isGap && it > 0 }?.let { n ->
				pluralStringResource(Res.plurals.attention_tracks_missing, n, n)
			},
			cover = historyCover(row),
			onAction = { button ->
				when (button) {
					FillButton.RETRY -> actions.retryFill(entry.key)
					FillButton.TRY_ANOTHER -> actions.retryAnotherSource(entry.key)
					FillButton.CANCEL -> actions.cancelFill(entry.key)
					FillButton.ALLOW_MP3 -> actions.allowMp3AndRetry(entry)
					FillButton.WISHLIST -> actions.addToWishlist(entry)
					FillButton.DISMISS -> actions.dismissFill(entry.key)
					FillButton.OPEN_ALBUM -> onOpenAlbum(row)
					// B-650: not offered on this list ([fillRowButtons]); the album page's box asks first.
					FillButton.DOWNLOAD_ANYWAY -> Unit
				}
			},
			modifier = animatedItem()
		)
	}
}

/**
 * Stage 2 M4: a request's picture as To fix drew it: the library album's own cover when lb-bot names one (Room's, read
 * by the album id), else lb-bot's cover for it; null leaves the row its release group's.
 */
private fun historyCover(row: HistoryRow): (@Composable () -> Unit)? {
	val album = row.libraryAlbum
	return when {
		album.albumId.isNotBlank() -> {
			{ LibraryRowCover(coverArtId = album.albumId, name = row.album, fallbackAlbumId = album.albumId) }
		}
		album.coverUrl.isNotBlank() -> {
			{
				val preferenceManager = koinInject<PreferenceManager>()
				RemoteCoverArt(
					url = album.coverUrl,
					modifier = Modifier.size(LibraryRowDefaults.ArtSize),
					shape = preferenceManager.coverArtShape.decreasedShape
				)
			}
		}
		else -> null
	}
}

/**
 * The Activity board's pill for a request that has ended; a running one has its bar instead. While lb-bot cannot
 * download (stage 2 M3, To fix's rule), a failed request or one waiting on a pick is one plain "Missing": no failure
 * of something nobody can retry.
 */
internal fun historyPill(entry: LbFillEntry, downloadsOn: Boolean = true): Pill? {
	if (!entry.settled) return null
	if (!downloadsOn && (entry.outcome == LbBotManager.OUTCOME_FAILED || entry.outcome == LbBotManager.OUTCOME_NEEDS_PICK)) {
		return Pill(FillText.Res(Res.string.attention_missing_off), PillTone.NEUTRAL)
	}
	val (words, tone) = when {
		entry.outcome == LbBotManager.OUTCOME_DONE && entry.verifyGaveUp -> Res.string.source_history_placed to PillTone.OK
		entry.outcome == LbBotManager.OUTCOME_DONE -> Res.string.source_history_verified to PillTone.GOOD
		entry.outcome == LbBotManager.OUTCOME_CANCELLED -> Res.string.source_history_cancelled to PillTone.MUTE
		entry.outcome == LbBotManager.OUTCOME_GAVE_UP -> Res.string.source_history_gave_up to PillTone.MUTE
		entry.outcome == LbBotManager.OUTCOME_NEEDS_PICK -> Res.string.attention_needs_pick to PillTone.WARN
		else -> Res.string.attention_failed to PillTone.BAD
	}
	return Pill(FillText.Res(words), tone)
}

/** The file-level transfers lb-bot lists: what, how far, from whom. Never a filename. */
private fun LazyListScope.transferRows(transfers: List<ActivityTransfer>) {
	itemsIndexed(transfers, key = { _, t -> "transfer:${t.id}" }) { index, t ->
		SegmentedListItem(
			onClick = {},
			modifier = animatedItem(),
			shapes = segmentedShapes(index = index, count = transfers.size),
			colors = fillRowColors(),
			contentPadding = SongRowDefaults.ContentPadding,
			verticalAlignment = Alignment.CenterVertically,
			leadingContent = {
				Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
					Icon(Icons.Outlined.Download, contentDescription = null)
				}
			},
			supportingContent = {
				Column {
					Text(
						stringResource(Res.string.source_history_transfer_line, "${t.pct}%", t.peer),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis
					)
					if (t.state == "active") {
						LinearProgressIndicator(
							progress = { t.pct / 100f },
							modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
						)
					}
				}
			}
		) {
			Text(
				listOf(t.artist, t.album).filter { it.isNotBlank() }.joinToString(" — ").ifBlank { t.id },
				maxLines = 1,
				overflow = TextOverflow.Ellipsis
			)
		}
	}
}
