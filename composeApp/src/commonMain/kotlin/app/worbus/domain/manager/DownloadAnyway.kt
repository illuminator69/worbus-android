package app.worbus.domain.manager

/*
 * B-650 / S-161: "Download it anyway" — the person's explicit word that a folder whose files are
 * named as other versions of the album's tracks (live takes, demos) is filed in the album under the
 * files' own titles. The contract is `navi-connect/PLAN-lbbot-download-anyway-2026-12-17.md`,
 * "The contract, second version", C-1 to C-9; this file is the app's side of C-1 (the request and
 * its answer) and of the one-tap's refusal. The keep rule for the fill view's three new fields is
 * [fillKeepingLeftOut]'s; the words are `FillVocabulary.kt`'s and the request box's.
 *
 * Pure, so `DownloadAnywayTest` runs it against the contract's own bodies. Worbus for desktop's
 * `album-download.ts` is the hand-mirrored twin.
 */

/** lb-bot's `refusal` for a picked folder whose every audio file is named as another version (C-5). */
const val REFUSAL_OTHER_VERSIONS = "other_versions"

/** lb-bot's 409 code when the failure card's request names a source it no longer holds (C-1). */
const val FORCE_STALE = "force_stale"

/**
 * The body of a "Download it anyway" (C-1), or null when it cannot be sent as the contract allows.
 *
 * Two shapes, and no third:
 * - the picker's row: [source] with its peer AND its folder;
 * - the failure card: no [source] at all — lb-bot takes the folder from its own ledger row for the
 *   release, which is why [edition] must be the release that failed.
 *
 * A [source] with a peer and no folder (or a folder and no peer) is refused here: lb-bot would force
 * whatever folder of that peer ranks first, which nobody named (review F4). `overruleNames` is sent
 * `true` and never false; `allFiles` is not sent beside it (lb-bot asks a forced folder for every
 * audio file itself, C-2), and neither are excluded peers.
 */
internal fun albumDownloadAnywayRequest(
	rgid: String,
	quality: String,
	source: LbGapSource?,
	edition: LbResolvedEdition?,
	allowMp3: Boolean = false
): LbDownloadRequest? {
	if (rgid.isBlank()) return null
	if (source != null && (source.peer.isBlank() || source.folder.isBlank())) return null
	return albumDownloadRequest(rgid, quality, source, edition, allowMp3 = allowMp3)
		.copy(overruleNames = true, allFiles = null, excludeUsers = null)
}

/** What the request box says after a "Download it anyway", beyond what it always says. */
sealed interface AnywayNote {
	/** Nothing new: lb-bot took it, or started nothing (its error, if any, is said as the error). */
	data object None : AnywayNote

	/** `existing: true` and the running fill is not forced: "This album is already downloading. That
	 *  download was not changed." */
	data object AlreadyRunning : AnywayNote

	/** The answer did not say it took the override (no echo, or false on a new fill): "This server did
	 *  not take the request to download it anyway." Nothing is claimed about how files are filed. */
	data object NotTaken : AnywayNote
}

/**
 * C-8's answer cases, read off lb-bot's echo ([echo] = the answer's `overruleNames`, null when absent),
 * never off the tap. A 409 `force_stale` is not here: it is an error, said in lb-bot's own sentence.
 */
fun anywayNote(ok: Boolean, existing: Boolean, echo: Boolean?): AnywayNote = when {
	!ok -> AnywayNote.None
	echo == null -> AnywayNote.NotTaken
	existing -> if (echo) AnywayNote.None else AnywayNote.AlreadyRunning
	echo -> AnywayNote.None
	// A new fill started without the override: lb-bot did not take it, whatever it started.
	else -> AnywayNote.NotTaken
}

/**
 * Why the one-tap acquire must not take [top] (lb-bot's first row), or null when it may.
 *
 * Read in this order, each a question only the person can answer: the folder's names say other
 * versions ([LbGapSource.otherVersions], known by the field and never by the flag's words); lb-bot is
 * not sure it is this record; it does not cover the canonical tracklist (`coverageFull` false — which
 * is also how lb-bot marks a row its budget did not reach, C-7); it is not the lossless asked for.
 */
fun acquireRefusal(top: LbGapSource, quality: String): AcquireReason? {
	if (top.otherVersions) return AcquireReason.OTHER_VERSIONS
	if (!top.albumMatchOk || !top.artistVerified) return AcquireReason.UNCERTAIN_MATCH
	if (!top.coverageFull || top.coverageDetail.totalTracks <= 0) return AcquireReason.INCOMPLETE
	val wantsLossless = quality == "flac-any" || quality == "flac-16-44"
	if (wantsLossless && !LOSSLESS_FORMATS.matches(top.format.trim())) return AcquireReason.WRONG_FORMAT
	return null
}


/**
 * The failure card's "Download it anyway" (C-1's second shape) for the ledger row [watch]: no source at
 * all, even though the row knows its peer (lb-bot reads the folder off its own record), and the row's
 * release and its MP3 opt-in as [LbBotManager.retry] resends them (review N-1). Null for a gap row, which has no card.
 */
internal fun failureCardAnywayRequest(watch: LbWatch): LbDownloadRequest? {
	if (watch.kind == "gap") return null
	val edition = watch.releaseMbid.takeIf { it.isNotBlank() }?.let {
		LbResolvedEdition(releaseMbid = it, artist = watch.artist, title = watch.album, totalTracks = watch.editionTotalTracks)
	}
	return albumDownloadAnywayRequest(watch.key, watch.quality, source = null, edition = edition, allowMp3 = watch.allowMp3)
}
