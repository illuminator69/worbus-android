package app.worbus.ui.screens.external

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/*
 * Clips, stage B, Task A3: every way of leaving stops a clip. The lifecycle and the screen-off signal
 * need a device to watch, so these hold the wiring in the source (the walk is lane W's): a merge that
 * drops one of these lines compiles and leaves a clip playing on a page nobody sees.
 */
class ClipLeavingGuardTest {
	private fun text(path: String) = sourceFile(path).readText()

	@Test
	fun leavingThePageStopsTheClip() {
		val screen = text("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt")
		// The page's STARTED block: Back, another page on top, the app in the background.
		val block = screen.substringAfter("repeatOnLifecycle(Lifecycle.State.STARTED)").substringBefore("LaunchedEffect(findSources)")
		assertTrue("finally" in block && "viewModel.stopClips()" in block.substringAfter("finally"), "the STARTED block's finally stops the clip")
		// Popped for good: the view model releases the clip player.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		assertTrue("clips.release()" in vm.substringAfter("override fun onCleared()"), "onCleared releases the clips")
		// Gaps and clips (2026-11-17): the clip block both pages own is one class; its release is the controller's.
		assertTrue("controller.release()" in albumClips.substringAfter("fun release()"), "AlbumClips releases its controller")
	}

	// ---- Gaps and clips (2026-11-17): the owned album page's gaps box plays clips too ------------------ //

	private val albumClips get() = text("src/commonMain/kotlin/app/worbus/ui/screens/clips/AlbumClips.kt")
	private val owned get() = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/CollectionDetailScreen.kt")

	@Test
	fun leavingTheOwnedPageStopsTheClip() {
		// The owned page's STARTED block: Back, another page on top, the app in the background; not a rotation.
		val block = owned.substringAfter("repeatOnLifecycle(Lifecycle.State.STARTED)").substringBefore("\n\t}\n")
		assertTrue("finally" in block, "the owned page has a STARTED block with a finally")
		assertTrue(
			Regex("""if \(!changingConfigurations\(\)\) viewModel\.stopClips\(\)""").containsMatchIn(block.substringAfter("finally")),
			"its finally stops the clip, except on a rotation"
		)
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt")
		assertTrue("clips.release()" in vm.substringAfter("override fun onCleared()"), "the owned page's view model releases its clips")
		// A gap read that moves the rows follows them (a landed track stops only its own clip), never a reset.
		assertTrue("clips.follow(" in vm, "the gap's rows are followed")
		assertTrue("controller.moveRows(" in albumClips.substringAfter("fun follow("), "following moves the rows")
		// The box's clips stop when its rows are no longer drawn (folded, the sources, a fill's steps).
		assertTrue(Regex("""if \(!gapRowsShown\) viewModel\.stopClips\(\)""").containsMatchIn(owned), "folding the box stops its clip")
	}

	@Test
	fun bothPagesUseOneClipBlock() {
		for (vm in listOf(
			"src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt",
			"src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt"
		)) {
			val source = text(vm)
			assertTrue("AlbumClips(" in source, "$vm owns an AlbumClips")
			assertTrue("ClipController(" !in source, "$vm builds no controller of its own")
		}
		// Clips stopping being offered (the full preview arriving, the hub losing the routes) resets.
		assertTrue("offered.collect { offered -> if (!offered) controller.reset() }" in albumClips)
		// The owned page has no full-length preview: its clips are offered on the routes alone.
		assertTrue("fullPreview = flowOf(false)" in text("src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt"))
	}

	@Test
	fun theScreenGoingOffStopsTheClip() {
		val presence = text("src/androidMain/kotlin/app/worbus/shared/AppPresence.kt")
		assertTrue("val screenLocked: StateFlow<Boolean>" in presence, "AppPresence publishes locked")
		assertTrue("_locked.value = locked" in presence.substringAfter("private fun publish()"), "every change of locked is published")
		val player = text("src/androidMain/kotlin/app/worbus/shared/AndroidClipPlayer.kt")
		assertTrue("presence.screenLocked" in player && "ClipPlayerEvent.ScreenOff" in player, "the clip player stops on screen-off")
		val module = text("src/androidMain/kotlin/app/worbus/di/PlatformModule.android.kt")
		assertTrue("factory<ClipPlayer> { AndroidClipPlayer(androidApplication(), get()) }" in module, "one clip player per page, with AppPresence")
	}

	@Test
	fun theClipPlayerTakesTransientFocusAndHandsNoneToMedia3() {
		val player = text("src/androidMain/kotlin/app/worbus/shared/AndroidClipPlayer.kt")
		assertTrue("AUDIOFOCUS_GAIN_TRANSIENT" in player, "the clip asks for transient focus itself (Ruling 12)")
		assertTrue(Regex("""\.build\(\),\s*false\s*\)""").containsMatchIn(player), "handleAudioFocus = false on the clip's ExoPlayer")
		// Outside the queue: no media session or notification of its own.
		assertTrue("MediaSession" !in player && "Notification" !in player, "the clip has no session or notification")
	}

	// ---- Fix round 1 ------------------------------------------------------------------------- //

	private val screen get() = text("src/commonMain/kotlin/app/worbus/ui/screens/external/ExternalAlbumScreen.kt")

	@Test
	fun aRotationDoesNotStopTheClip() {
		// Review finding 5: the view model and its clip outlive a configuration change.
		val finallyBlock = screen.substringAfter("repeatOnLifecycle(Lifecycle.State.STARTED)").substringBefore("LaunchedEffect(findSources)")
			.substringAfter("finally")
		assertTrue(Regex("""if \(!changingConfigurations\(\)\) viewModel\.stopClips\(\)""").containsMatchIn(finallyBlock), finallyBlock)
	}

	@Test
	fun playClipsIsNotInTheCapsuleRow() {
		// Review finding 2: the capsule row stays as on the base; Play clips heads the track list.
		val buttons = screen.substringAfter("private fun ExternalAlbumButtons(").substringBefore("\n}\n")
		assertTrue("clips" !in buttons.lowercase(), "ExternalAlbumButtons names no clip")
		assertTrue("item(key = \"clips-header\")" in screen, "Play clips heads the track list")
	}

	@Test
	fun theOutcomeLineIsAnAlwaysComposedLiveRegion() {
		// Review finding 1 (the asks lane's Ruling 24), and Ruling 20 R1: TalkBack hears one always-composed,
		// polite live node holding the outcome alone, "" with none, so an outcome clearing (another row, Play
		// clips, a reset) says nothing; the row's own text stays readable as it was.
		val external = screen.substringAfter("private fun ExternalClipRow(").substringBefore("/** The request box's place")
		assertTrue(Regex("""Text\(track\.title""").containsMatchIn(external), "the title is the row's own text")
		assertTrue("ClipOutcomeLines(phase)" in external, "the not-owned page's row says its outcome through the shared lines")
		// Gaps and clips: the gaps box's rows say theirs through the same lines.
		val gapBox = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/components/GapBox.kt")
		assertTrue("ClipOutcomeLines(" in gapBox.substringAfter("private fun MissingTracks("), "the gaps box's rows too")
		val row = text("src/commonMain/kotlin/app/worbus/ui/screens/clips/ClipRowParts.kt")
			.substringAfter("fun ClipOutcomeLines(").substringBefore("\n}\n")
		val fold = row.indexOf("Fold(")
		assertTrue(fold >= 0, "the visible line folds")
		val live = Regex("""semantics \{\s*liveRegion = LiveRegionMode\.Polite\s*contentDescription = outcomeText\.orEmpty\(\)""").find(row)
		assertTrue(live != null, "a live node holds the outcome alone, or \"\"")
		assertTrue(live!!.range.first > fold && "liveRegion" !in row.substring(fold, live.range.first), "the live node sits after the Fold, not in it")
		assertTrue("title" !in row, "the title is not in the live text")
		// The visible outcome line is not read a second time beside the live node.
		assertTrue("clearAndSetSemantics {}" in row.substring(fold), "the folded line is silent")
	}

	@Test
	fun theViewModelResetsOnPositionAndTitleOnly() {
		// Ruling 20 R2: a revalidated tracklist that only gains durations must not stop a playing clip.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		val reset = Regex("""clips\.resetOn\(_state\.map \{ (.+?) \}\)""").find(vm)
		assertTrue(reset != null, "the reset collector is there")
		assertEquals("clipRowsKey(it.tracklist?.tracks.orEmpty())", reset!!.groupValues[1])
		assertTrue("keys.distinctUntilChanged().drop(1).collect { controller.reset() }" in albumClips.substringAfter("fun resetOn("))
	}

	@Test
	fun theNotOwnedPagesRowsNameTheReleaseTheShownTracklistIsFromAndTheFindSendsIt() {
		// Clips by identity: the release is the tracklist's own (it moves with the tracklist, not with the pick), set
		// wherever the tracklist is, and the find carries all five fields.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/external/viewmodels/ExternalAlbumViewModel.kt")
		assertTrue("externalClipTracks(artist, album, rgid, ui.shown?.release.orEmpty(), ui.tracklist?.tracks.orEmpty())" in vm)
		// The tracklist and its release are ONE value, so they cannot be written apart: no field of its own, and
		// every write is a `shown = ` built from the tracklist's own release (never the pick's).
		assertTrue("tracklistRelease" !in vm, "no second field for the release")
		assertTrue("copy(tracklist" !in vm && ", tracklist = " !in vm && "tracklist = tracks" !in vm, "no write of the tracklist alone")
		assertTrue("val tracklist: LbTracklist? get() = shown?.tracklist" in vm)
		assertTrue("edition != tracklistFor -> followTracklist(edition)?.let { ShownTracklist(edition, it) }" in vm)
		assertTrue("copy(shown = tracks?.let { ShownTracklist(releaseMbid, it) })" in vm, "the follower pairs with its own release")
		assertTrue("copy(shown = tracks?.let { ShownTracklist(editionMbid, it) })" in vm, "a pick pairs with the edition it asked for")
		val find = albumClips.substringAfter("override suspend fun find(").substringBefore("override suspend fun audio(")
		for (field in listOf("rgid", "release", "recording", "disc", "position")) {
			assertTrue("$field = track.$field" in find, "the find sends $field")
		}
	}

	@Test
	fun theGapsBoxRowsTakeThePagesReleaseGroupWhenTheGapAnswerHasNone() {
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt")
		assertTrue("_gap.map { it?.rgid.orEmpty() }.distinctUntilChanged(), ::gapClipRows" in vm, "the mirror's rgid is the fallback")
	}

	// ---- Fix round 1 of gaps and clips (finding 3): the box's rows and gates are wired, not only declared ---- //

	@Test
	fun theMissingRowsUseTheirLayoutAndTheClipGatesHold() {
		val box = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/components/GapBox.kt")
		val rows = box.substringAfter("private fun MissingTracks(").substringBefore("\n}\n")
		assertTrue("heightIn(min = GapRowLayout.MinHeight)" in rows, "the row's minimum height")
		assertTrue("padding(vertical = GapRowLayout.VerticalPadding)" in rows, "the title's padding")
		assertTrue("maxLines = GapRowLayout.TITLE_MAX_LINES" in rows, "two lines for a title")
		// Finding 5: the control's place is kept while the lengths come, and the control fades in once they have.
		assertTrue(Regex("""AnimatedVisibility\(\s*visible = clips\.ready""").containsMatchIn(rows), "the control fades in once ready")
		// The screen: clips for everyone (never behind downloading), ready once the lengths' read has settled.
		val clipsArg = owned.substringAfter("clips = if (clipsOffered)").substringBefore("} else null")
		assertTrue("downloads" !in clipsArg, "the box's clips are not gated by downloading")
		// Residual R4: nor is the whole box: nothing between the list item and the GapBox call names downloading.
		val gapItem = owned.substringAfter("item(key = \"gap\") {").substringBefore("GapBox(")
		assertTrue("downloads" !in gapItem && "Fold(visible = gapStage != GapStage.Absent && lbBot.supportsGapFilling)" in gapItem, gapItem)
		// Residual R1: Fill gaps grows with its label at a large font, as the ask does.
		val header = box.substringAfter("private fun FoldContent(").substringBefore("\n}\n")
		assertTrue("height(36.dp)" !in header && "heightIn(min = 36.dp)" in header, "Fill gaps is not clipped at 2.0x")
		// Residual R2: the ask line's live node has bounds to be announced from, like the not-owned page's 1 dp node.
		assertTrue("semantics { liveRegion = LiveRegionMode.Polite }.heightIn(min = 1.dp)" in box.substringAfter("private fun GapAskLine("))
		assertTrue("ready = gapClipRows.ready" in clipsArg, "ready follows the tracklist read")
		// Play clips waits for it too, and the source line folds in with it.
		val fold = box.substringAfter("private fun FoldContent(").substringBefore("\n}\n")
		assertTrue("Fold(visible = clips != null && clips.ready && tracks.missing.isNotEmpty())" in fold)
		assertEquals(2, Regex("""Fold\(visible = clips != null && clips\.ready && tracks\.missing\.isNotEmpty\(\)\)""").findAll(fold).count(),
			"Play clips and the source line both fold in")
	}

	@Test
	fun aLibraryEventNamingNoAlbumReReadsTheGapThrottled() {
		// Finding 7: an lb-bot landing that names no album still takes landed rows out of a non-admin's box.
		val vm = text("src/commonMain/kotlin/app/worbus/ui/screens/collection/viewmodels/CollectionDetailViewModel.kt")
		val bumps = vm.substringAfter("lbBotManager.libraryBumps.collect { bump ->").substringBefore("\n\t\t}\n")
		assertTrue("bump.ndAlbumIds.isEmpty()" in bumps && "rereadGapThrottled()" in bumps, bumps)
		assertTrue("GAP_REREAD_MIN_MS" in vm.substringAfter("private fun rereadGapThrottled()"))
	}
}
