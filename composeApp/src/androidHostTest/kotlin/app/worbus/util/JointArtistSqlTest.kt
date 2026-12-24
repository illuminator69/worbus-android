package app.worbus.util

import app.worbus.sourceFile
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.sql.Connection
import java.sql.DriverManager
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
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
		fun own(id: String) = db.prepareStatement(
			Regex("@Query\\(\"([^\"]*)\"\\)\\s*suspend fun hasOwnAlbum\\(").find(dao)!!.groupValues[1].replace(":artistId", "?")
		).use { ps -> ps.setString(1, id); ps.executeQuery().use { it.next(); it.getBoolean(1) } }
		assertTrue(own("ar1"))
		assertTrue(!own("ar5"))
		assertEquals(listOf("b", "a"), query("getAlbumIdsByArtistName", mapOf("artistName" to "Name")))
	}

	/** 60,000 songs on 4,500 albums: each artist query within 50 ms here (printed for the report). */
	@Test
	fun aLargeLibraryIsReadInTime() {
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
			assertTrue(times[4].inWholeMilliseconds < 50, "$function took ${times[4]}")
		}
	}
}
