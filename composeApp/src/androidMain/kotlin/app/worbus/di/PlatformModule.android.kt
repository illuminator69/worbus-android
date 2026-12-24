package app.worbus.di

import androidx.media3.common.util.UnstableApi
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import org.koin.android.ext.koin.androidApplication
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module
import app.worbus.data.database.CacheDatabase
import app.worbus.data.database.CheckedFirstOpenDriver
import app.worbus.data.database.DownloadDatabase
import app.worbus.data.database.MIGRATION_CACHE_15_16
import app.worbus.data.database.MIGRATION_CACHE_16_17
import app.worbus.data.database.MIGRATION_CACHE_17_18
import app.worbus.data.database.MIGRATION_CACHE_18_19
import app.worbus.data.database.MIGRATION_CACHE_22_23
import app.worbus.data.database.MIGRATION_CACHE_23_24
import app.worbus.data.database.AdoptDownloadsOnCreate
import app.worbus.data.database.DOWNLOAD_DB_VERSION
import app.worbus.data.database.DOWNLOAD_MIGRATIONS
import app.worbus.data.database.WriteQueueDatabase
import app.worbus.data.database.WRITES_DB_VERSION
import app.worbus.data.database.WRITES_MIGRATIONS
import app.worbus.data.database.checkDbAtOpen
import app.worbus.data.database.checkCacheDbAtOpen
import app.worbus.domain.manager.AndroidHubLocalDevice
import app.worbus.domain.manager.AndroidLocalNetworkAccess
import app.worbus.domain.manager.LocalNetworkAccess
import app.worbus.domain.manager.LocalSubnet
import app.worbus.domain.manager.AndroidLocalSubnet
import app.worbus.domain.manager.AppIconManager
import app.worbus.domain.manager.AudioGainManager
import app.worbus.domain.manager.CastBridgeStatus
import app.worbus.domain.manager.cast.CastBridgeManager
import app.worbus.domain.manager.ConnectivityManager
import app.worbus.domain.manager.LinkManager
import app.worbus.domain.manager.LogManager
import app.worbus.domain.manager.PermissionManager
import app.worbus.domain.manager.DownloadForegroundController
import app.worbus.domain.manager.HubLocalDevice
import app.worbus.domain.manager.HubNetworkKick
import app.worbus.domain.manager.HubSocketClientFactory
import app.worbus.domain.manager.pingingWebSocketClient
import app.worbus.domain.manager.NotificationManager
import app.worbus.domain.manager.SecretVault
import app.worbus.domain.manager.ShareManager
import app.worbus.domain.manager.StorageManager
import app.worbus.domain.manager.androidSecretVault
import app.worbus.exoplayer.AudioGainProcessor
import app.worbus.shared.AppPresence
import app.worbus.shared.HubRouteSession
import app.worbus.shared.AndroidClipPlayer
import app.worbus.shared.ClipPlayer
import app.worbus.shared.AndroidMediaPlayerViewModel
import app.worbus.shared.MediaPlayerViewModel
import app.worbus.update.UpdateController
import app.worbus.update.androidUpdateController
import java.io.File

@UnstableApi
actual val platformModule = module {
	single { PlatformType.Android }

	single<CacheDatabase> {
		val dbPath = androidApplication()
			.getDatabasePath("cache.db")
			.absolutePath
		// B-167: a corrupt cache is moved aside before Room opens its first connection, on the
		// thread of that open (a DAO's coroutine, not the main thread at startKoin); one log line
		// (tag CacheDb) says what was found and how long the check took. downloads.db below has the
		// same check (B-306) and adopts the files on disk when it starts afresh.
		Room
			.databaseBuilder<CacheDatabase>(get(), dbPath)
			.setDriver(CheckedFirstOpenDriver(BundledSQLiteDriver()) { checkCacheDbAtOpen(File(dbPath)) })
			// Without this, bumping the cache version for the DownloadEntity change would drop the
			// user's entire cached library and force a full re-sync.
			.addMigrations(
				MIGRATION_CACHE_15_16,
				MIGRATION_CACHE_16_17,
				MIGRATION_CACHE_17_18,
				MIGRATION_CACHE_18_19,
				// Additive (the lb-bot index mirror). Without it the 23 bump wipes the library.
				MIGRATION_CACHE_22_23,
				// Additive (indices only). Without it the 24 bump wipes the library.
				MIGRATION_CACHE_23_24
			)
			.fallbackToDestructiveMigration(true)
			.build()
	}

	single<DownloadDatabase> {
		val app = androidApplication()
		val dbPath = app.getDatabasePath("downloads.db").absolutePath
		// Unlike the cache DB, this one must NOT be dropped: its rows are the only record of which
		// audio files exist on disk. Dropping it would orphan every downloaded file — invisible to
		// the app, still occupying the user's storage. So:
		// - B-306: a corrupt file is checked and moved aside before Room's first open, as cache.db is
		//   (B-167); it used to throw from the first DAO read on every launch.
		// - a database Room creates afresh (that move, or a lost file) adopts the files already in the
		//   downloads directory (`AdoptDownloadsOnCreate`).
		// - B-365: no destructive fallback. A version with no migration in DOWNLOAD_MIGRATIONS stops
		//   at open rather than erasing every record; DownloadMigrationChainTest catches it first.
		// - a file a NEWER build wrote (a release installed over a dev build that bumped the schema)
		//   has no path down either: the same check moves it aside (`downloads.db.newer-<ms>`) and
		//   the files are adopted, rather than Room throwing at every launch.
		Room
			.databaseBuilder<DownloadDatabase>(get(), dbPath)
			.setDriver(
				CheckedFirstOpenDriver(BundledSQLiteDriver()) {
					checkDbAtOpen(File(dbPath), "DownloadsDb", newestVersion = DOWNLOAD_DB_VERSION)
				}
			)
			.addMigrations(*DOWNLOAD_MIGRATIONS)
			.addCallback(AdoptDownloadsOnCreate({ File(app.filesDir, "downloads") }))
			.build()
	}

	single<WriteQueueDatabase> {
		val dbPath = androidApplication().getDatabasePath("writes.db").absolutePath
		// B-373 / review major 3: the offline write queue, in a file of its own. Its rows exist
		// nowhere else (the server has not had them), so the policy is downloads.db's: no destructive
		// fallback, a migration for every bump (WritesDbPolicyTest), and a corrupt file or one a
		// newer build wrote is moved aside whole (`writes.db.newer-<ms>`) before Room's first open.
		// Not downloads.db: 0.7.0 builds that at 5 with a destructive fallback, so moving its
		// version would cost every download record on a rollback.
		Room
			.databaseBuilder<WriteQueueDatabase>(get(), dbPath)
			.setDriver(
				CheckedFirstOpenDriver(BundledSQLiteDriver()) {
					checkDbAtOpen(File(dbPath), "WritesDb", newestVersion = WRITES_DB_VERSION)
				}
			)
			.addMigrations(*WRITES_MIGRATIONS)
			.build()
	}

	single<MediaPlayerViewModel> {
		AndroidMediaPlayerViewModel(
			application = androidApplication(),
			stateRepository = get(),
			songRepository = get(),
			albumDao = get(),
			downloadManager = get(),
			connectivityManager = get(),
			sessionManager = get(),
			preferenceManager = get(),
			audioGainManager = get(),
			savedQueueRepository = get(),
			snackBarManager = get()
		)
	}

	singleOf(::AppIconManager)
	singleOf(::AudioGainManager)
	singleOf(::AudioGainProcessor)
	singleOf(::LinkManager)
	singleOf(::PermissionManager)
	singleOf(::ShareManager)
	singleOf(::NotificationManager)
	singleOf(::DownloadForegroundController)
	singleOf(::StorageManager)
	singleOf(::ConnectivityManager)
	singleOf(::LogManager)
	// The hub socket's client, with OkHttp-level pings (B-045). HubManager is createdAtStart, so
	// losing this registration fails every launch rather than silently dropping the pings.
	single<HubSocketClientFactory> { HubSocketClientFactory { pingingWebSocketClient() } }
	// What the hub is told this phone is, and its media volume, read from the system and set
	// there. HubManager's other fork-only binding: lost, every launch fails the same way.
	single<HubLocalDevice> { AndroidHubLocalDevice(androidApplication()) }
	// B-108: the local network permission, read by HubManager and LoginManager. Lost, the app dies at
	// launch with NoDefinitionFoundException (HubManager is createdAtStart).
	single<LocalNetworkAccess> { AndroidLocalNetworkAccess(androidApplication()) }
	// Worbus P3: this device's own private IPv4 on Wi-Fi or Ethernet, for the sweep of its /24 (HubFinder,
	// createdAtStart). Lost, the app dies at launch with NoDefinitionFoundException.
	single<LocalSubnet> { AndroidLocalSubnet(androidApplication()) }
	// B-279: the secrets file and its Keystore cipher, read by SecretStore only. Lost, the app dies
	// at launch with NoDefinitionFoundException (PreferenceManager needs SecretStore).
	single<SecretVault> { androidSecretVault(androidApplication()) }

	// Eager: discovery has to already be running when the picker opens, and the bridge has to be
	// up for the speaker to appear in OTHER clients' pickers whether or not this phone's UI is
	// on screen. Same reason HubManager is createdAtStart.
	single(createdAtStart = true) {
		CastBridgeManager(androidApplication(), get(), get()).apply { start() }
	}
	single<CastBridgeStatus> { get<CastBridgeManager>() }

	// Clips (stage B): one second ExoPlayer per album page, owned and released by its view model.
	factory<ClipPlayer> { AndroidClipPlayer(androidApplication(), get()) }

	// Eager: it counts started activities, so it has to exist before the first one starts.
	// Read by the playback service to decide who the volume buttons belong to.
	single(createdAtStart = true) { AppPresence(androidApplication()) }

	// Update popups (I-086): one per process, so the sheet at the app's root and About's Check now share it.
	single<UpdateController> { androidUpdateController(androidApplication(), get()) }

	// I-014: the routing session the route provider holds, read by the playback service's remote player.
	single { HubRouteSession() }

	// Eager as well: nothing injects it, and it has to be listening before the first network
	// change. It kicks the main hub socket only, never the bridges above.
	single(createdAtStart = true) {
		HubNetworkKick(androidApplication(), get()).apply { start() }
	}
}
