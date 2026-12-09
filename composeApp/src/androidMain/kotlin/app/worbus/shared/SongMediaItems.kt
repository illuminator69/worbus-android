package app.worbus.shared

import android.net.Uri
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.worbus.domain.manager.DownloadManager
import app.worbus.domain.manager.PreferenceManager
import app.worbus.domain.manager.PreviewManager
import app.worbus.domain.manager.SessionManager
import app.worbus.domain.models.DomainSong
import java.io.File

/**
 * What a song becomes as a player item: its stream URL for the current network and quality, or its
 * downloaded copy, with its metadata. B-580: moved out of [AndroidMediaPlayerViewModel] unchanged so
 * the service's `onPlaybackResumption` builds the saved queue's items with the very same mapping the
 * app's own restore (`syncPlayerWithState`) uses.
 */
class SongMediaItems(
	private val sessionManager: SessionManager,
	private val downloadManager: DownloadManager,
	/** What the connection is when an item is built: the view model's flows, or the service's direct read (B-580). */
	private val network: () -> Net,
	private val preferenceManager: PreferenceManager
) {
	class Net(val online: Boolean, val cellular: Boolean)

	/**
	 * Whether a downloaded copy should actually be played, given the current connection.
	 *
	 * Always yes off a metered link. On cellular it follows `preferDownloadsOnCellular`: on (the
	 * default) plays the download and spends no data; off streams the server's original, which is
	 * what you want when the downloads are space-saving transcodes and you'd rather have the
	 * original away from Wi-Fi.
	 */
	fun useDownloadFor(localPath: String?): Boolean {
		val n = network()
		return downloadedCopyPreferred(localPath, n.online, n.cellular, preferenceManager.preferDownloadsOnCellular)
	}

	/** What the current network's quality setting asks Navidrome for; a transcode when [isTranscode]. */
	class StreamRequest(val bitrate: Int, val format: String?) {
		val isTranscode: Boolean get() = bitrate > 0 || format != null
	}

	fun currentStreamRequest(): StreamRequest {
		val isCellular = network().cellular
		val bitrate = if (preferenceManager.isAdvancedTranscodingActive) {
			if (isCellular) preferenceManager.customMaxBitrateCellular else preferenceManager.customMaxBitrateWifi
		} else {
			if (isCellular) preferenceManager.streamingQualityCellular.bitrateAndroid else preferenceManager.streamingQualityWifi.bitrateAndroid
		}
		val container = if (preferenceManager.isAdvancedTranscodingActive) {
			if (isCellular) preferenceManager.customFormatCellular else preferenceManager.customFormatWifi
		} else {
			if (isCellular) preferenceManager.streamingQualityCellular.containerAndroid else preferenceManager.streamingQualityWifi.containerAndroid
		}
		return StreamRequest(bitrate, container?.takeIf { it.isNotBlank() })
	}

	fun getStreamUrl(id: String): Uri {
		val request = currentStreamRequest()

		// No `estimateContentLength`, on any request. It asks Navidrome to declare a
		// Content-Length it COMPUTES as `bitrate / 8 * duration`, because a transcode's
		// real size is unknown until it has been produced — and for VBR Opus that guess
		// was measured 6 % short to 11 % long. ExoPlayer trusts it twice over: the Ogg
		// extractor reads a track's DURATION off the last page it finds at the declared
		// end, so a short guess yields a whole-second duration seconds too early (the
		// "bar sits at the end while the audio keeps going, and the next song starts at
		// 0:10" bug); and Navidrome cuts the body off at the declared length, ending the
		// response in a reset through Cloudflare.
		//
		// Without it, a transcode Navidrome has already cached is served whole, with its
		// exact length and Range support, and one it has not is streamed complete with
		// no length at all. The cost falls on that second case only: ExoPlayer cannot
		// seek inside a stream of unknown length (see [seek]), and the duration comes from
		// the library instead of the player (see [currentDurationMs]).
		// [warmUpcomingTranscodes] makes it rare by getting upcoming songs cached first.
		return sessionManager.api.getStreamUrl(id, request.bitrate, request.format).toUri()
	}

	fun toMediaItem(song: DomainSong): MediaItem = with(song) {
		val displayArtist = artists.joinToString { it.name }.ifBlank { artistName }
		val albumArtistName = albumArtists.joinToString { it.name }.ifBlank { artistName }

		val metadataBuilder = MediaMetadata.Builder()
			.setTitle(title)
			.setSubtitle(displayArtist)
			.setArtist(displayArtist)
			.setAlbumArtist(albumArtistName)
			.setAlbumTitle(albumTitle)
			.setDurationMs(duration.inWholeMilliseconds)
			.setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)

		metadataBuilder.setArtworkUri(
			coverArtId?.let { sessionManager.getCoverArtUrl(it).toUri() }
		)

		val metadata = metadataBuilder.build()

		val uri = when {
			id.startsWith("radio_") && !filePath.isNullOrEmpty() -> {
				filePath.toUri()
			}

			// A preview: not in the library, not downloadable, and its bytes come
			// from the preview sidecar rather than from Navidrome. `filePath` is
			// the arbitrary-URL escape hatch the `radio_` branch above already
			// established, and the signed URL the hub minted is the only address
			// that works — `getStreamUrl(id)` would build a Subsonic request for
			// an id this server has never heard of.
			PreviewManager.isPreviewId(id) && !filePath.isNullOrEmpty() -> {
				filePath.toUri()
			}

			else -> {
				val localPath = downloadManager.getDownloadedFilePath(id).takeIf { useDownloadFor(it) }
				if (localPath != null) {
					File(localPath).toUri()
				} else {
					getStreamUrl(id)
				}
			}
		}

		val builder = MediaItem.Builder()
			.setUri(uri)
			.setMediaId(id)
			.setMediaMetadata(metadata)

		// The Cast MediaItemConverter requires a MIME type (it throws without
		// one); ExoPlayer also benefits for container sniffing.
		if (!mimeType.isNullOrBlank()) {
			builder.setMimeType(mimeType)
		}

		if (id.startsWith("radio_")) {
			builder.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().build())
		}

		builder.build()
	}
}

/**
 * Whether a downloaded copy at [localPath] should be played: always yes off a metered link; on cellular
 * it follows `preferDownloadsOnCellular`. A file we already have beats a stream we cannot fetch.
 */
internal fun downloadedCopyPreferred(localPath: String?, online: Boolean, cellular: Boolean, preferOnCellular: Boolean): Boolean {
	if (localPath == null) return false
	if (!online) return true
	if (!cellular) return true
	return preferOnCellular
}

/** B-580: the resume player's child must be playable (and not browsable), or SystemUI draws no player. */
internal fun asPlayable(item: MediaItem): MediaItem =
	item
		.buildUpon()
		.setMediaMetadata(item.mediaMetadata.buildUpon().setIsPlayable(true).setIsBrowsable(false).build())
		.build()
