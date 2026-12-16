package app.worbus.domain.manager

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** B-586 review: a screenful of rows asks as one batch, after a short settle. */
class ArtistPictureManagerTest {
	@Test
	fun rowsComposedTogetherGoAsOneBatch() = runBlocking {
		val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
		val batches = java.util.Collections.synchronizedList(mutableListOf<List<String>>())
		val manager = ArtistPictureManager(
			isServed = { true },
			fetch = { names ->
				batches += names
				PictureAnswer.Got(names.associateWith { "https://img/$it" }, partial = false)
			},
			scope = scope,
			clockMs = { System.currentTimeMillis() },
			settleMs = 120L
		)
		for (n in 1..6) {
			manager.want("Artist $n")
			delay(5)
		}
		delay(600)
		assertEquals(1, batches.size, batches.toString())
		assertEquals(6, batches.single().size)
		assertTrue(manager.pictures.value.size == 6)
		scope.cancel()
	}

	@Test
	fun nothingIsAskedWhenTheHubDoesNotServeTheRoute() = runBlocking {
		val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
		var asked = 0
		val manager = ArtistPictureManager(
			isServed = { false },
			fetch = { asked++; PictureAnswer.Failed(0) },
			scope = scope,
			clockMs = { 0L },
			settleMs = 10L
		)
		manager.want("Nobody")
		delay(100)
		assertEquals(0, asked)
		scope.cancel()
	}
}
