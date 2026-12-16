package app.worbus.domain.models

import app.worbus.domain.manager.creditKey
import app.worbus.domain.manager.creditParts

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import kotlin.time.Duration

@Immutable
@Serializable
sealed interface DomainSongCollection {
	val id: String
	val name: String?
	val coverArtId: String?
	val duration: Duration?
	val songCount: Int
	val songs: List<DomainSong>
}

/**
 * Non-null text for a collection's title, and for a song's artist credit.
 *
 * Upstream made [DomainSongCollection.name] and [DomainSong.artistName] nullable at alpha58 —
 * the latter because a song's credit now lives in `artists`, which can be empty. The fork puts
 * both straight into Text() in a couple of dozen places, so they share one fallback here rather
 * than each site inventing its own.
 */
val DomainSongCollection.displayName: String
	get() = name ?: "[unknown album]"

/** The song's credit line, falling back to its `artists` list and then to a placeholder. */
val DomainSong.creditText: String
	get() = (artistName?.takeIf { it.isNotBlank() }
		?: artists.joinToString { it.name }.takeIf { it.isNotBlank() })
		?.let(::creditWithoutRepeats)
		?: "[unknown artist]"

/**
 * [credit] with an act named twice shown once (B-141): a library tag can be one string of several
 * ("Phoebe Bridgers • Phoebe Bridgers, Conor Oberst"), which a row showed with the artist twice. Only a
 * repeat of the same act (the same [app.worbus.domain.manager.creditKey]) is dropped; a credit with no
 * repeat is returned as it was written, with its own separators ("feat.", "&", AC/DC), and the
 * credit that is cut and rejoined reads "A, B".
 */
internal fun creditWithoutRepeats(credit: String): String {
	// B-141 review M-3: this runs on every read of a row, the mini player and the queue. A credit with no space
	// and none of `& + , ; •` has nothing to cut, so it skips the split.
	if (credit.none { it.isWhitespace() || it == '\uFEFF' || it in "&+,;\u2022" }) return credit
	val parts = creditParts(credit).map { it.trim() }.filter { it.isNotEmpty() }
	val seen = HashSet<String>()
	// A part with no letter or digit has no key to repeat (all punctuation, emoji): it is kept.
	val unique = parts.filter { part -> creditKey(part).let { it.isEmpty() || seen.add(it) } }
	return if (unique.size == parts.size || unique.isEmpty()) credit else unique.joinToString(", ")
}
