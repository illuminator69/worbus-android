package app.worbus.domain.manager

import app.worbus.sourceFile
import kotlin.test.Test
import kotlin.test.assertTrue

/*
 * Follow an artist, fix round 1 (review M1): `FollowsStoreTest` holds the guards; this holds that the manager goes
 * through them. A refactor that sets the answer straight, or drops the account call, would compile and pass the
 * store's tests while reopening the cross-user leak (review focus 3).
 */
class FollowsWiringGuardTest {
	private val manager = sourceFile("src/commonMain/kotlin/app/worbus/domain/manager/LbBotManager.kt").readText()

	private fun body(signature: String): String {
		val start = manager.indexOf(signature)
		assertTrue(start >= 0, "$signature not found")
		return manager.substring(start, manager.indexOf("\n\t}", start))
	}

	@Test
	fun theAccountChangeGoesThroughTheStore() {
		assertTrue("followsStore.accountChanged(name)" in body("fun applyAccount(name: String)"))
	}

	@Test
	fun readsAndWritesAreTicketed() {
		val read = body("suspend fun refreshFollows()")
		assertTrue("followsStore.ticket()" in read && "followsStore.readEnded(ticket" in read)
		val write = body("private suspend inline fun <reified B> followWrite(")
		assertTrue("followsStore.ticket()" in write && "followsStore.writeEnded(ticket" in write)
	}

	@Test
	fun anAdvertAsksAgain() {
		assertTrue("followsStore.advert()" in body("fun applyHubAdvert("))
	}

	@Test
	fun nothingElseWritesTheFollows() {
		assertTrue("MutableStateFlow<LbFollows?>" !in manager, "the answer lives in FollowsStore only")
	}
}
