package app.worbus.domain.models

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

/** B-141: a song row's credit line names an act once, whatever the tag repeats. */
class CreditTextTest {
	private fun song(artist: String?, acts: List<String> = emptyList()) = DomainSong(
		id = "s", title = "Song", artistName = artist, artistId = "ar", albumTitle = "Album",
		albumId = "al", parentId = null, comment = null, trackNumber = 1, discNumber = 1,
		isrc = emptyList(), year = null, genre = null, genres = emptyList(), moods = emptyList(),
		duration = 200.seconds, bpm = null, contributors = emptyList(), userRating = null,
		averageRating = null, bitRate = null, bitDepth = null, sampleRate = null,
		audioChannelCount = null, replayGain = null, fileSize = 0, fileExtension = null,
		mimeType = null, filePath = null, starredAt = null, coverArtId = null, musicBrainzId = null,
		explicitStatus = DomainExplicitStatus.Unknown,
		artists = acts.map { DomainSongArtist(id = it, name = it) }, albumArtists = emptyList()
	)

	@Test
	fun aRepeatedActIsShownOnce() {
		assertEquals(
			"Phoebe Bridgers, Conor Oberst",
			song("Phoebe Bridgers \u2022 Phoebe Bridgers, Conor Oberst").creditText
		)
		assertEquals("Phoebe Bridgers", song("Phoebe Bridgers \u2022 phoebe bridgers").creditText)
		assertEquals("A, B", song("A & B & a").creditText)
	}

	@Test
	fun aCreditWithNoRepeatReadsAsWritten() {
		for (credit in listOf(
			"Daft Punk feat. Julian Casablancas", "AC/DC", "Jay-Z", "Pink \u2022 Pink Floyd", "A & B", "X Ambassadors",
			"Malcolm X", "Lana Del Rey - Nikki Lane", "Phoebe Bridgers"
		)) assertEquals(credit, song(credit).creditText, credit)
	}

	@Test
	fun aCreditWithNoSeparatorIsReturnedAsWritten() {
		for (credit in listOf("Radiohead", "AC/DC", "Jay-Z", "\u5742\u672C\u9F8D\u4E00", "With")) {
			assertEquals(credit, song(credit).creditText, credit)
		}
	}

	@Test
	fun theFallbacksAreKept() {
		assertEquals("[unknown artist]", song(null).creditText)
		assertEquals("[unknown artist]", song("  ").creditText)
		assertEquals("A, B", song(null, listOf("A", "B")).creditText)
	}
}
