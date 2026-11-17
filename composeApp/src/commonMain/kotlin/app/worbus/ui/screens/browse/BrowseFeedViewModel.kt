package app.worbus.ui.screens.browse

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import app.worbus.domain.manager.BrowseResolver
import app.worbus.domain.manager.LbBotManager
import app.worbus.domain.manager.LbBrowseAlbum
import app.worbus.domain.manager.LbBrowseFeed
import app.worbus.domain.manager.LbCachePolicy
import app.worbus.domain.manager.LbDeezerGenre
import app.worbus.domain.manager.LB_CHART_RANGES
import app.worbus.domain.manager.lbChartAlbums
import kotlinx.coroutines.flow.map
import app.worbus.domain.manager.PreferenceManager
import app.worbus.ui.screens.discover.viewmodels.BrowseTarget
import app.worbus.ui.screens.discover.viewmodels.DEEZER_GENRE_ALL
import kotlinx.coroutines.flow.Flow

/** A tile's identity: Deezer's id, else the release group, else its words. A feed may repeat one. */
fun LbBrowseAlbum.feedKey(): String = deezerId.ifBlank { rgid.ifBlank { title + "\u0000" + artist } }

/** The two Deezer pages Search's browse cards open (P3). */
enum class BrowseKind { CHARTS, PICKS }

/** Discovery stage 2: whose chart the Charts page shows. [wire] is what is saved. */
enum class BrowseSource(val wire: String) { DEEZER("deezer"), LISTENBRAINZ("listenbrainz") }

/** The sources the page's chips offer: both on the Charts page where the hub carries ListenBrainz's chart, else none. */
fun browseSources(kind: BrowseKind, listenBrainzOffered: Boolean): List<BrowseSource> =
	if (kind == BrowseKind.CHARTS && listenBrainzOffered) BrowseSource.entries.toList() else emptyList()

/** The saved source, where it is offered; anything else is Deezer (the word is kept for a later hub). */
fun browseSourceOf(stored: String, listenBrainzOffered: Boolean): BrowseSource =
	BrowseSource.entries.firstOrNull { it.wire == stored }
		?.takeIf { it == BrowseSource.DEEZER || listenBrainzOffered }
		?: BrowseSource.DEEZER

/** ListenBrainz's ranges, in the chips' order. */
fun lbChartRanges(): List<String> = LB_CHART_RANGES

/** The saved range, or a week. */
fun lbChartRangeOf(stored: String): String = stored.takeIf { it in LB_CHART_RANGES } ?: LB_CHART_RANGES.first()

/** How many albums a page asks for: a page, not Discover's glance of twenty. */
const val BROWSE_FEED_LIMIT = 50

data class BrowseFeedUi(
	/** Empty when the hub offers no genre list; the chips are then not drawn. */
	val genres: List<LbDeezerGenre> = emptyList(),
	val genre: String = DEEZER_GENRE_ALL,
	val albums: List<LbBrowseAlbum> = emptyList(),
	/** A read for [genre] is out. What is shown stays until it lands. */
	val loading: Boolean = true,
	/** Nothing was cached and nothing came back: said, with Retry. */
	val failed: Boolean = false,
	/** lb-bot answered for [genre] with no albums at all. */
	val empty: Boolean = false,
	/** Discovery stage 2: the source chips (empty: none drawn, Deezer's page as before) and the one in force. */
	val sources: List<BrowseSource> = emptyList(),
	val source: BrowseSource = BrowseSource.DEEZER,
	/** ListenBrainz's range while [source] is ListenBrainz: its chips replace the genre chips. */
	val range: String = LB_CHART_RANGES.first(),
	/** ListenBrainz is still computing [range] (`ready: false`): said, not "nothing here". */
	val notReady: Boolean = false
)

/** One read's answer for the page: its albums, and whether ListenBrainz has not computed the range yet. */
private data class FeedAnswer(val albums: List<LbBrowseAlbum>, val notReady: Boolean = false)

/**
 * Charts or Editors' picks: Deezer's rows through lb-bot, narrowed by Deezer's genres, cache first
 * then the network (`LbBotManager.cachedGet`), as Discover's rows read them. The genre is the one
 * Discover's chips keep (`PreferenceManager.deezerGenre`), so the two places agree. A chip change
 * keeps the tiles shown until the new genre's answer lands; an answer for a genre no longer chosen is
 * dropped.
 */
class BrowseFeedViewModel(
	private val kind: BrowseKind,
	private val lbBotManager: LbBotManager,
	private val browseResolver: BrowseResolver,
	private val preferenceManager: PreferenceManager
) : ViewModel() {
	private val _state = MutableStateFlow(
		BrowseFeedUi(
			genre = preferenceManager.deezerGenre,
			sources = browseSources(kind, lbBotManager.supportsListenBrainzChart),
			source = if (kind == BrowseKind.CHARTS) {
				browseSourceOf(preferenceManager.chartSource, lbBotManager.supportsListenBrainzChart)
			} else BrowseSource.DEEZER,
			range = lbChartRangeOf(preferenceManager.lbChartRange)
		)
	)
	val state: StateFlow<BrowseFeedUi> = _state.asStateFlow()

	private var feedJob: Job? = null

	private var genresJob: Job? = null

	init {
		loadGenres()
		load()
	}

	/** The chips. Asked again by Retry when the first read brought none (lb-bot's Deezer timed out). */
	private fun loadGenres(policy: LbCachePolicy = LbCachePolicy.NORMAL) {
		if (genresJob?.isActive == true) return
		genresJob = viewModelScope.launch {
			if (lbBotManager.supportsDeezerGenres) {
				lbBotManager.deezerGenres(policy).collect { answer ->
					val genres = answer?.genres.orEmpty()
					if (genres.isEmpty()) return@collect
					// A stored genre this hub's Deezer no longer lists would silently show the global
					// chart: fall back to it explicitly, as Discover does.
					val genre = _state.value.genre.takeIf { id -> genres.any { it.id == id } } ?: DEEZER_GENRE_ALL
					val changed = genre != _state.value.genre
					_state.update { it.copy(genres = genres, genre = genre) }
					if (changed && _state.value.source == BrowseSource.DEEZER) load()
				}
			}
		}
	}

	fun setGenre(id: String) {
		if (_state.value.genre == id) return
		preferenceManager.deezerGenre = id
		_state.update { it.copy(genre = id) }
		load()
	}

	/** Deezer's chart or ListenBrainz's (the Charts page only); saved like the genre. */
	fun setSource(source: BrowseSource) {
		if (_state.value.source == source || source !in _state.value.sources) return
		preferenceManager.chartSource = source.wire
		_state.update { it.copy(source = source) }
		load()
	}

	/** ListenBrainz's week, month or year. */
	fun setRange(range: String) {
		val next = lbChartRangeOf(range)
		if (_state.value.range == next) return
		preferenceManager.lbChartRange = next
		_state.update { it.copy(range = next) }
		load()
	}

	fun retry() {
		if (_state.value.genres.isEmpty()) loadGenres(LbCachePolicy.REFRESH)
		load(LbCachePolicy.REFRESH)
	}

	/** What one read is for: an answer for any other scope is dropped (a chip changed while it was out). */
	private fun scopeOf(ui: BrowseFeedUi): Triple<BrowseSource, String, String> =
		Triple(ui.source, if (ui.source == BrowseSource.DEEZER) ui.genre else "", if (ui.source == BrowseSource.LISTENBRAINZ) ui.range else "")

	private fun load(policy: LbCachePolicy = LbCachePolicy.NORMAL) {
		val scope = scopeOf(_state.value)
		feedJob?.cancel()
		_state.update { it.copy(loading = true, failed = false, empty = false, notReady = false) }
		feedJob = viewModelScope.launch {
			var answered = false
			feed(scope, policy).collect { feed ->
				if (scopeOf(_state.value) != scope) return@collect
				if (feed == null) return@collect
				answered = true
				val albums = feed.albums.distinctBy { it.feedKey() }.take(BROWSE_FEED_LIMIT)
				_state.update { it.copy(albums = albums, empty = albums.isEmpty() && !feed.notReady, notReady = feed.notReady) }
			}
			if (scopeOf(_state.value) == scope) {
				_state.update {
					it.copy(
						loading = false,
						failed = !answered,
						// A failed read keeps nothing from another genre on screen as if it were this one's.
						albums = if (answered) it.albums else emptyList()
					)
				}
			}
		}
	}

	private fun feed(scope: Triple<BrowseSource, String, String>, policy: LbCachePolicy): Flow<FeedAnswer?> {
		val (source, genre, range) = scope
		if (source == BrowseSource.LISTENBRAINZ) {
			return lbBotManager.listenBrainzChart(range, BROWSE_FEED_LIMIT, policy).map { chart ->
				chart?.let { FeedAnswer(lbChartAlbums(it), notReady = !it.ready) }
			}
		}
		val deezer: Flow<LbBrowseFeed?> = when (kind) {
			BrowseKind.CHARTS -> lbBotManager.deezerChart(BROWSE_FEED_LIMIT, genre, policy)
			BrowseKind.PICKS -> lbBotManager.deezerEditorial(BROWSE_FEED_LIMIT, genre, policy)
		}
		return deezer.map { feed -> feed?.let { FeedAnswer(it.albums) } }
	}

	suspend fun resolve(album: LbBrowseAlbum): BrowseTarget? = browseResolver.resolve(album)
}
