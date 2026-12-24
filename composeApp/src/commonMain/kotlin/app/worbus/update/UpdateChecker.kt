package app.worbus.update

import kotlin.coroutines.cancellation.CancellationException

/**
 * The version check, without its HTTP client so a test can count the calls. [offered] is
 * [updateChecksOffered] for this build; a build that does not offer it never calls out, not even
 * for Check now (About has no such row there). [fetch] answers the status and the body.
 */
class UpdateChecker(
	private val offered: Boolean,
	private val onError: (Exception) -> Unit = {},
	private val fetch: suspend () -> Pair<Int, String>
) {
	suspend fun check(current: String, skipped: String, manual: Boolean): UpdateAnswer {
		if (!offered) return UpdateAnswer.Off
		return try {
			val (status, body) = fetch()
			updateAnswerOf(status, body, current, skipped, manual)
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			// The same two words as the desktop's Check now; the exception itself goes to the log.
			onError(e)
			UpdateAnswer.Failed(if (e::class.simpleName.orEmpty().contains("Timeout")) "no answer" else "no network")
		}
	}
}
