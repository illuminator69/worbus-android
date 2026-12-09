package app.worbus.shared

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SongMediaItemsTest {
	@Test
	fun theResumePlayersChildIsPlayableAndNotBrowsable() {
		val plain = MediaItem.Builder().setMediaId("a").setMediaMetadata(MediaMetadata.Builder().setTitle("T").build()).build()
		val item = asPlayable(plain)
		assertEquals(true, item.mediaMetadata.isPlayable)
		assertEquals(false, item.mediaMetadata.isBrowsable)
		assertEquals("a", item.mediaId)
		assertEquals("T", item.mediaMetadata.title)
	}

	@Test
	fun aDownloadedCopyIsPlayedOffline() {
		assertTrue(downloadedCopyPreferred("/f", online = false, cellular = true, preferOnCellular = false))
	}

	@Test
	fun aDownloadedCopyOnCellularFollowsThePreference() {
		assertTrue(downloadedCopyPreferred("/f", online = true, cellular = true, preferOnCellular = true))
		assertFalse(downloadedCopyPreferred("/f", online = true, cellular = true, preferOnCellular = false))
		assertTrue(downloadedCopyPreferred("/f", online = true, cellular = false, preferOnCellular = false))
	}

	@Test
	fun noDownloadIsNeverPreferred() {
		assertFalse(downloadedCopyPreferred(null, online = false, cellular = false, preferOnCellular = true))
	}
}
