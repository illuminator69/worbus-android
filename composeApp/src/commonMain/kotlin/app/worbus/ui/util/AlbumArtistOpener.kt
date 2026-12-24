package app.worbus.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import app.worbus.di.LocalNavStack
import app.worbus.domain.models.DomainAlbum
import app.worbus.domain.models.DomainSongArtist
import app.worbus.domain.repositories.AlbumRepository
import app.worbus.domain.repositories.DbRepository
import app.worbus.ui.components.sheets.ArtistChooserSheet
import app.worbus.ui.navigation.Screen
import app.worbus.util.ArtistOpen
import app.worbus.util.addUnlessOnTop
import app.worbus.util.artistToOpen

/**
 * B-687: "View artist" on an album, wherever it is offered. One artist opens; a joint album asks
 * which. The songs are read off the main thread, so list rows that carry none work too.
 *
 * Call [Chooser] OUTSIDE the block that shows the album's menu: the menu sheet closes as it is
 * tapped, and the question has to outlive it.
 */
class AlbumArtistOpener internal constructor(
	private val scope: CoroutineScope,
	/** The cover, then `id`, `name` for each artist asked about; null = not asking. */
	private val asking: MutableState<ArrayList<String>?>,
	private val resolve: suspend (DomainAlbum) -> ArtistOpen,
	private val resumed: () -> Boolean,
	private val push: (artistId: String) -> Unit
) {
	private var reading: Job? = null

	fun open(album: DomainAlbum) {
		// A second tap while the first is being read, or asked, is the same request.
		if (reading?.isActive == true || asking.value != null) return
		reading = scope.launch {
			val answer = resolve(album)
			// Something else is on top by now, or the screen is leaving: the tap is stale.
			if (!resumed()) return@launch
			when (answer) {
				is ArtistOpen.Page -> push(answer.artistId)
				is ArtistOpen.Choose -> asking.value = ArrayList<String>().apply {
					add(album.coverArtId.orEmpty())
					answer.artists.forEach { add(it.id); add(it.name) }
				}
			}
		}
	}

	@Composable
	fun Chooser() {
		val asked = asking.value ?: return
		ArtistChooserSheet(
			artists = asked.drop(1).chunked(2) { (id, name) -> DomainSongArtist(id, name) },
			ambient = rememberCoverAmbient(asked.first().ifEmpty { null }),
			onDismissRequest = { asking.value = null },
			onPick = { id ->
				if (asking.value != null) {
					asking.value = null
					push(id)
				}
			}
		)
	}
}

@Composable
fun rememberAlbumArtistOpener(): AlbumArtistOpener {
	val albums = koinInject<AlbumRepository>()
	val library = koinInject<DbRepository>()
	val backStack = LocalNavStack.current
	val lifecycle by rememberUpdatedState(LocalLifecycleOwner.current.lifecycle)
	val scope = rememberCoroutineScope()
	val asking = rememberSaveable { mutableStateOf<ArrayList<String>?>(null) }
	return remember(albums, library, backStack, scope, asking) {
		AlbumArtistOpener(
			scope = scope,
			asking = asking,
			resolve = { album ->
				artistToOpen(
					album,
					songs = { album.songs.ifEmpty { albums.getAlbumWithSongs(album.id)?.songs.orEmpty() } },
					held = { library.heldArtistIds(it) }
				)
			},
			resumed = { lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) },
			push = { id -> backStack.addUnlessOnTop(Screen.ArtistDetail(id)) }
		)
	}
}
