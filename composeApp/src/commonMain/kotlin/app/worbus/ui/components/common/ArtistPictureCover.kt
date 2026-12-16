package app.worbus.ui.components.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import app.worbus.domain.manager.ArtistPictureManager
import app.worbus.domain.manager.artistNeedsDeezer
import app.worbus.domain.manager.artistPictureFor
import app.worbus.domain.manager.pictureHintOf
import app.worbus.domain.models.DomainArtist
import org.koin.compose.koinInject

/**
 * B-586: the picture to draw for a library artist, as a cover id or an absolute url (`CoverArt` takes
 * either). Navidrome's, unless it says it holds none ([pictureHintOf]); then Deezer's, asked by name
 * while the row is composed and dropped when it leaves, so a long list asks for what is on screen.
 * The placeholder shows until the answer lands in the box the row already sized.
 */
@Composable
fun rememberArtistCover(artist: DomainArtist): String? {
	val manager = koinInject<ArtistPictureManager>()
	val hint = pictureHintOf(artist.artistImageUrl, artist.coverArtId)
	val wants = artistNeedsDeezer(owned = true, hint = hint, lbImageUrl = null) && artist.name.isNotBlank()
	DisposableEffect(wants, artist.name) {
		if (wants) manager.want(artist.name)
		onDispose { if (wants) manager.unwant(artist.name) }
	}
	val found by manager.pictures.collectAsState()
	return artistPictureFor(
		owned = true,
		navidromeCoverArtId = artist.coverArtId,
		hint = hint,
		lbImageUrl = null,
		deezer = found[artist.name]
	)
}
