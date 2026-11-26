package app.worbus.domain.manager

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/*
 * Follow an artist, fix round 1 (review M1): the manager's guards, as the pure store it keeps them in. An account
 * change drops the answer and every read or write that left before it (never another user's follows on screen); a
 * read that left before a write is not painted over the write's echo; a code-less 404 hides the feature until the
 * next advert.
 */
class FollowsStoreTest {
	private fun answer(vararg mbids: String) = LbFollows(follows = mbids.map { LbFollow(mbid = it) })

	@Test
	fun anAccountChangeDropsTheAnswerAndALateRead() {
		val store = FollowsStore()
		store.accountChanged("bob")
		store.readEnded(store.ticket(), FollowsRead.Answer(answer("bob-1")))
		assertEquals(listOf("bob-1"), store.answer.value?.follows?.map { it.mbid })
		val bobsRead = store.ticket()
		store.accountChanged("carol")
		assertNull(store.answer.value, "carol never sees bob's follows")
		assertFalse(store.readEnded(bobsRead, FollowsRead.Answer(answer("bob-2"))), "bob's late read is dropped")
		assertNull(store.answer.value)
		// The same name again is no change.
		store.readEnded(store.ticket(), FollowsRead.Answer(answer("carol-1")))
		store.accountChanged("carol")
		assertEquals(listOf("carol-1"), store.answer.value?.follows?.map { it.mbid })
	}

	@Test
	fun aWriteThatLeftForTheLastAccountIsDropped() {
		val store = FollowsStore()
		store.accountChanged("bob")
		val bobsWrite = store.ticket()
		store.accountChanged("carol")
		assertFalse(store.writeEnded(bobsWrite, FollowWrite.Done(answer("bob-1"))))
		assertNull(store.answer.value)
	}

	@Test
	fun aReadThatLeftBeforeAWriteDoesNotPaintOverIt() {
		val store = FollowsStore()
		store.accountChanged("bob")
		val read = store.ticket()
		val write = store.ticket()
		assertTrue(store.writeEnded(write, FollowWrite.Done(answer("a", "b"))))
		assertFalse(store.readEnded(read, FollowsRead.Answer(answer("a"))), "the older read is not applied")
		assertEquals(listOf("a", "b"), store.answer.value?.follows?.map { it.mbid })
		// A read that left after the write is applied.
		assertTrue(store.readEnded(store.ticket(), FollowsRead.Answer(answer("a", "b", "c"))))
		assertEquals(3, store.answer.value?.follows?.size)
	}

	@Test
	fun aCodeLess404HidesTheFeatureUntilTheNextAdvert() {
		val store = FollowsStore()
		store.readEnded(store.ticket(), FollowsRead.Answer(answer("a")))
		store.readEnded(store.ticket(), FollowsRead.Older)
		assertTrue(store.routesMissing.value)
		assertNull(store.answer.value)
		store.advert()
		assertFalse(store.routesMissing.value)
		// A write answered by an older server does the same.
		store.writeEnded(store.ticket(), FollowWrite.Failed(LbBotManager.LbError.RouteUnknown))
		assertTrue(store.routesMissing.value)
	}

	@Test
	fun aReadWithNoAnswerKeepsTheLastOne() {
		val store = FollowsStore()
		store.readEnded(store.ticket(), FollowsRead.Answer(answer("a")))
		store.readEnded(store.ticket(), FollowsRead.Unavailable)
		assertTrue(store.readFailed.value)
		assertEquals(listOf("a"), store.answer.value?.follows?.map { it.mbid })
		// A refusal changes nothing; an answer clears the failure.
		store.writeEnded(store.ticket(), FollowWrite.Refused(409, "follows_limit", "x"))
		assertEquals(listOf("a"), store.answer.value?.follows?.map { it.mbid })
		store.readEnded(store.ticket(), FollowsRead.Answer(answer("a")))
		assertFalse(store.readFailed.value)
	}

	@Test
	fun theReadIsSaidToBeOutOnlyWhileItIs() {
		// B-564: the Follow control holds its place only while a read is in flight (the desktop's `fetching`).
		val store = FollowsStore()
		assertFalse(store.reading.value)
		store.readStarted()
		assertTrue(store.reading.value)
		store.readEnded(store.ticket(), FollowsRead.Unavailable)
		store.readStopped()
		assertFalse(store.reading.value)
	}
}
