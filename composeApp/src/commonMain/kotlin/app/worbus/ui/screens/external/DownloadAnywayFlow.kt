package app.worbus.ui.screens.external

import app.worbus.domain.manager.LbGapSource
import app.worbus.ui.components.common.FillButton

/*
 * B-650 / S-161: the request box's "Download it anyway…" as two pure steps, so the order the contract
 * asks for (C-8: the one confirmation first, then C-1's request in the shape the ask was opened for) is
 * tested without a view model (`DownloadAnywayStageTest`). `ExternalAlbumViewModel` only calls them.
 */

/**
 * The open "Download it anyway?" confirmation. [source] is the picker's flagged row (its peer and
 * folder); null is the failed fill's card (lb-bot takes the folder from its own record).
 */
data class AnywayAsk(val source: LbGapSource?)

/** What the confirmation's "Download anyway" sends. */
sealed interface AnywaySend {
	/** C-1's first shape: the picked row's peer AND folder. */
	data class Picked(val source: LbGapSource) : AnywaySend

	/** C-1's second shape: no source fields at all. */
	data object Card : AnywaySend
}

/**
 * A box button's ask: the failure card's "Download it anyway…" opens the confirmation and sends
 * nothing; every other button is [app.worbus.domain.manager.FillActions]' own (null).
 */
fun anywayAskFor(button: FillButton): AnywayAsk? =
	if (button == FillButton.DOWNLOAD_ANYWAY) AnywayAsk(source = null) else null

/** What "Download anyway" sends for [ask]; nothing at all when no confirmation is open. */
fun anywaySendOnConfirm(ask: AnywayAsk?): AnywaySend? = when {
	ask == null -> null
	ask.source != null -> AnywaySend.Picked(ask.source)
	else -> AnywaySend.Card
}
