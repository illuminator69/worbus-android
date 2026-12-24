package app.worbus.util

import app.worbus.data.database.dao.AlbumDao
import app.worbus.data.database.entities.AlbumEntity
import app.worbus.data.database.relations.AlbumWithSongs
import app.worbus.sourceFile
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlin.time.measureTime

/**
 * B-687: a joint album is listed under each artist its songs credit as album artist. The SQL is read
 * out of `AlbumDao.kt` and run on a real SQLite built from the exported schema.
 */
class JointArtistSqlTest {
	private val db: Connection = DriverManager.getConnection("jdbc:sqlite::memory:")

	@AfterTest
	fun close() = db.close()

	private val schema: JsonObject = Json.parseToJsonElement(
		sourceFile("schemas/app.worbus.data.database.CacheDatabase/24.json").readText()
	).jsonObject["database"]!!.jsonObject

	private val dao = sourceFile("src/commonMain/kotlin/app/worbus/data/database/dao/AlbumDao.kt").readText()

	private fun entity(table: String) = schema["entities"]!!.jsonArray.map { it.jsonObject }
		.first { it["tableName"]!!.jsonPrimitive.content == table }

	init {
		for (table in listOf("AlbumEntity", "SongEntity")) {
			val e = entity(table)
			db.createStatement().use { st ->
				st.execute(e["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
				e["indices"]?.jsonArray.orEmpty().forEach {
					st.execute(it.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
				}
			}
		}
	}

	private val inserts = HashMap<String, java.sql.PreparedStatement>()

	/** Inserts a row, filling every NOT NULL column the fixture leaves out with a zero value. */
	private fun insert(table: String, values: Map<String, Any?>) {
		val fields = entity(table)["fields"]!!.jsonArray.map { it.jsonObject }
		val row = fields.map { f ->
			val column = f["columnName"]!!.jsonPrimitive.content
			column to if (column in values) values[column] else if (f["notNull"]?.jsonPrimitive?.boolean == true) {
				when (f["affinity"]!!.jsonPrimitive.content) {
					"INTEGER" -> 0
					"REAL" -> 0.0
					else -> ""
				}
			} else null
		}
		val ps = inserts.getOrPut(table) {
			db.prepareStatement(
				"INSERT INTO `$table` (${row.joinToString { "`${it.first}`" }}) VALUES (${row.joinToString { "?" }})"
			)
		}
		row.forEachIndexed { i, v -> ps.setObject(i + 1, v.second) }
		ps.executeUpdate()
	}

	private fun album(id: String, artistId: String, year: Int?, artist: String = artistId, vararg albumArtists: String) {
		insert("AlbumEntity", mapOf("albumId" to id, "artistId" to artistId, "artistName" to artist, "year" to year))
		albumArtists.forEachIndexed { i, credits ->
			insert("SongEntity", mapOf("songId" to "$id-$i", "belongsToAlbumId" to id, "albumArtists" to credits))
		}
	}

	/** The `@Query` above [function] in `AlbumDao`, with each `:name` bound from [args]. */
	private fun query(function: String, args: Map<String, String>): List<String> {
		val found = Regex("@Query\\(\"([^\"]*)\"\\)\\s*(?:suspend )?fun $function\\(").find(dao)
		val sql = requireNotNull(found) { "no one-line @Query above $function" }.groupValues[1]
		val bound = mutableListOf<String>()
		val jdbc = Regex(":(\\w+)").replace(sql) { bound.add(args.getValue(it.groupValues[1])); "?" }
		return db.prepareStatement(jdbc).use { ps ->
			bound.forEachIndexed { i, v -> ps.setString(i + 1, v) }
			ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString("albumId")) } }
		}
	}

	private fun plan(function: String, args: Map<String, String>): List<String> {
		val sql = requireNotNull(Regex("@Query\\(\"([^\"]*)\"\\)\\s*(?:suspend )?fun $function\\(").find(dao)).groupValues[1]
		val bound = mutableListOf<String>()
		val jdbc = Regex(":(\\w+)").replace(sql) { bound.add(args.getValue(it.groupValues[1])); "?" }
		return db.prepareStatement("EXPLAIN QUERY PLAN $jdbc").use { ps ->
			bound.forEachIndexed { i, v -> ps.setString(i + 1, v) }
			ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString("detail")) } }
		}
	}

	private fun ofArtist(id: String): List<String> {
		val ids = query("getAlbumIdsByArtist", mapOf("artistId" to id))
		assertEquals(ids, query("getAlbumsByArtist", mapOf("artistId" to id)), "the two queries for $id")
		return ids
	}

	@Test
	fun aJointAlbumIsListedUnderEachOfItsArtists() {
		album("solo", "ar1", 2020, albumArtists = arrayOf("ar1^Peggy"))
		album("joint", "ar1", 2023, albumArtists = arrayOf("ar1^Peggy;ar2^Danny", "ar1^Peggy;ar2^Danny"))
		album("dannys", "ar2", 2016, albumArtists = arrayOf("ar2^Danny"))
		assertEquals(listOf("joint", "solo"), ofArtist("ar1"))
		assertEquals(listOf("joint", "dannys"), ofArtist("ar2"))
	}

	@Test
	fun anIdInsideAnotherIsNotAMatch() {
		album("a", "x", 2000, albumArtists = arrayOf("abc123^One;zz^Two"))
		album("b", "x", 2001, albumArtists = arrayOf("zz^Two;9abc^Three"))
		for (id in listOf("abc", "abc12", "c123", "bc123", "abc1234", "9ab")) assertEquals(emptyList(), ofArtist(id), id)
		assertEquals(listOf("a"), ofArtist("abc123"))
		assertEquals(listOf("b"), ofArtist("9abc"))
	}

	@Test
	fun aNameHoldingAnIdIsNotAMatch() {
		album("a", "x", 2000, albumArtists = arrayOf("x^ar2", "y^the ar2^ar2"))
		assertEquals(emptyList(), ofArtist("ar2"))
	}

	@Test
	fun emptyAlbumArtistsAndABlankIdMatchNothing() {
		// The column is NOT NULL: "no album artists" is the empty string.
		album("a", "ar1", 2000, albumArtists = arrayOf("", ""))
		album("b", "ar3", 2001, albumArtists = arrayOf("^nameless"))
		album("c", "", 2002)
		assertEquals(listOf("a"), ofArtist("ar1"))
		// A blank id finds only what it did before: the rows filed under no artist.
		assertEquals(listOf("c"), ofArtist(""))
	}

	@Test
	fun theOrderIsNewestYearFirstTiesInTableOrderNoYearLast() {
		album("z", "ar1", 2001)
		album("j", "other", 2001, albumArtists = arrayOf("other^O;ar1^A"))
		album("n", "ar1", null)
		album("y", "ar1", 2001)
		album("new", "other", 2020, albumArtists = arrayOf("ar1^A"))
		assertEquals(listOf("new", "z", "j", "y", "n"), ofArtist("ar1"))
	}

	@Test
	fun moreByLeavesOutTheAlbumItIsOn() {
		album("one", "ar1", 2001)
		album("joint", "ar2", 2003, albumArtists = arrayOf("ar2^B;ar1^A"))
		album("two", "ar1", 2002)
		val args = mapOf("artistId" to "ar1", "albumId" to "two")
		assertEquals(listOf("joint", "one"), query("getAlbumsByArtistExcluding", args))
		assertEquals(listOf("two", "one"), query("getAlbumsByArtistExcluding", args + ("albumId" to "joint")))
	}

	@Test
	fun theFallbacksQueries() {
		album("a", "ar1", 2001, "Name")
		album("b", "other", 2003, "Name")
		album("c", "other", 2002, albumArtists = arrayOf("ar5^C"))
		assertTrue(exists("ar1"))
		assertTrue(!exists("ar5"))
		assertEquals(listOf("b", "a"), query("getAlbumIdsByArtistName", mapOf("artistName" to "Name")))
	}

	private fun row(id: String) = AlbumWithSongs(
		AlbumEntity(
			albumId = id, name = null, artistName = null, artistId = "", year = null, coverArtId = null,
			genre = null, genres = emptyList(), songCount = 0, duration = null,
			createdAt = Instant.fromEpochMilliseconds(0), starredAt = null, lastPlayedAt = null,
			userRating = null, version = null, musicBrainzId = null, isExternal = false
		),
		emptyList()
	)

	/** `AlbumDao`'s artist reads, each answered by its own `@Query` on this database. */
	private fun artistDao(): AlbumDao = Proxy.newProxyInstance(
		AlbumDao::class.java.classLoader, arrayOf(AlbumDao::class.java)
	) { _, method, args ->
		val first = args?.firstOrNull()
		when (method.name) {
			"getAlbumIdsByArtist" -> query(method.name, mapOf("artistId" to first as String))
			"getAlbumsByArtist" -> flowOf(query(method.name, mapOf("artistId" to first as String)).map(::row))
			"getAlbumIdsByArtistName" -> query(method.name, mapOf("artistName" to first as String))
			"hasOwnAlbum" -> exists(first as String)
			"getAlbumIdsNewestFirst" -> newestFirst((first as List<*>).map { it as String })
			// `IN (:ids)` promises no order: table order backwards, so the caller has to arrange.
			"getAlbumsByIds" -> (first as List<*>).map { row(it as String) }.sortedByDescending { it.album.albumId }
			else -> error("not an artist read: ${method.name}")
		}
	} as AlbumDao

	private fun exists(artistId: String): Boolean = db.prepareStatement(
		Regex("@Query\\(\"([^\"]*)\"\\)\\s*suspend fun hasOwnAlbum\\(").find(dao)!!.groupValues[1].replace(":artistId", "?")
	).use { ps -> ps.setString(1, artistId); ps.executeQuery().use { it.next(); it.getBoolean(1) } }

	private fun newestFirst(ids: List<String>): List<String> {
		val sql = Regex("@Query\\(\"([^\"]*)\"\\)\\s*suspend fun getAlbumIdsNewestFirst\\(").find(dao)!!.groupValues[1]
		return db.prepareStatement(sql.replace(":ids", ids.joinToString { "?" })).use { ps ->
			ids.forEachIndexed { i, v -> ps.setString(i + 1, v) }
			ps.executeQuery().use { rs -> buildList { while (rs.next()) add(rs.getString("albumId")) } }
		}
	}

	/** Both forms the pages read: the ids, and the albums in the same order. */
	private fun page(artistId: String, name: String): List<String> = runBlocking {
		val ids = artistDao().artistPageAlbumIds(artistId, name)
		assertEquals(ids, artistDao().artistPageAlbums(artistId, name).map { it.album.albumId }, "ids and albums of $artistId")
		ids
	}

	@Test
	fun anArtistWithAlbumsOfItsOwnIsReadById() {
		album("own", "ar1", 2001, "Name")
		album("joint", "other", 2003, "Other", "other^O;ar1^Name")
		album("homonym", "ar9", 2005, "Name")
		assertEquals(listOf("joint", "own"), page("ar1", "Name"))
	}

	@Test
	fun anArtistOnlyOnAJointAlbumHasIt() {
		album("joint", "other", 2003, "Other", "other^O;ar1^Name")
		album("unrelated", "ar9", 2005, "Someone")
		assertEquals(listOf("joint"), page("ar1", "Name"))
	}

	@Test
	fun aJointAlbumDoesNotHideTheOtherSpellingsAlbums() {
		album("joint", "other", 2003, "Other", "other^O;ar1^Name")
		album("older", "spelling", 2001, "Name")
		album("newer", "spelling", 2007, "Name")
		assertEquals(listOf("newer", "joint", "older"), page("ar1", "Name"))
	}

	@Test
	fun aBlankNameMatchesNoAlbumByName() {
		album("joint", "other", 2003, "Other", "other^O;ar1^Name")
		album("nameless", "spelling", 2001, "")
		assertEquals(listOf("joint"), page("ar1", ""))
	}

	/**
	 * 60,000 songs on 4,500 albums: each artist query reads the song table once, whatever the number
	 * of albums. The times are printed for the report; a wall clock is not asserted.
	 */
	@Test
	fun aLargeLibraryIsReadInOnePassOfTheSongs() {
		db.autoCommit = false
		repeat(4500) { a ->
			val artist = "artist${a % 900}aaaaaaaaaaaaa"
			insert("AlbumEntity", mapOf("albumId" to "album$a", "artistId" to artist, "artistName" to artist, "year" to 1960 + a % 60))
		}
		repeat(60_000) { s ->
			val a = s % 4500
			val first = "artist${a % 900}aaaaaaaaaaaaa^Some Artist Name"
			val second = if (a % 20 == 0) ";artist7aaaaaaaaaaaaa^Another Artist" else ""
			insert("SongEntity", mapOf("songId" to "song$s", "belongsToAlbumId" to "album$a", "albumArtists" to first + second))
		}
		db.commit()
		for (function in listOf("getAlbumsByArtist", "getAlbumIdsByArtist", "getAlbumsByArtistExcluding")) {
			val args = mapOf("artistId" to "artist7aaaaaaaaaaaaa", "albumId" to "album7")
			val times = List(9) { measureTime { assertTrue(query(function, args).size > 100) } }.sorted()
			println("$function at 60,000 songs: median ${times[4]}, worst ${times.last()}")
			val plan = plan(function, args)
			assertEquals(1, plan.count { "SongEntity" in it }, "$function reads the songs once: $plan")
			assertTrue(plan.none { "CORRELATED" in it }, "$function reads the songs per album: $plan")
		}
	}
}
