package app.worbus.util

import app.worbus.domain.parser.LogLine
import app.worbus.domain.parser.LogLineType
import app.worbus.ui.screens.settings.logLineShown
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Worbus P4 N3: the redaction rule every "send logs" path applies. The vectors are the controller's
 * shared contract (`redaction-vectors.json`, ruling R2; v2 by ruling R14), copied verbatim; Worbus for desktop
 * tests the same file.
 */
class LogRedactionTest {
	private data class Vector(val name: String, val input: String, val output: String)

	// redaction-vectors-v3.json (contract C1): the 27 cases of v2, then the 21 of v3, verbatim (48 cases).
	private val vectors = listOf(
		Vector("subsonic_params", """GET https://nd.example.org/rest/stream?u=bob&t=abc123&s=def456&v=1.16.1&c=navic&id=tr-1""", """GET https://nd.example.org/rest/stream?u=[removed]&t=[removed]&s=[removed]&v=1.16.1&c=navic&id=tr-1"""),
		Vector("subsonic_p_enc", """cover https://nd.example.org/rest/getCoverArt?id=al-9&p=enc:7365637265743132&u=alice&size=300""", """cover https://nd.example.org/rest/getCoverArt?id=al-9&p=[removed]&u=[removed]&size=300"""),
		Vector("bearer_header", """Authorization: Bearer eyJhbGciOi.payload.sig""", """Authorization: [removed]"""),
		Vector("bearer_header_lower", """authorization: bearer eyJhbGciOi.payload.sig""", """authorization: [removed]"""),
		Vector("bearer_bare_upper", """-> request with BEARER zzz999 attached""", """-> request with BEARER [removed] attached"""),
		Vector("bearer_json_header", """{"headers":{"Authorization":"Bearer abc.def"}}""", """{"headers":{"Authorization":"[removed]"}}"""),
		Vector("json_password", """{"username":"bob","password":"hunter2"}""", """{"username":"bob","password":"[removed]"}"""),
		Vector("json_password_escaped_quote", """{"password":"a\"b","x":1}""", """{"password":"[removed]","x":1}"""),
		Vector("json_device_secret", """{"deviceId":"d-1","deviceSecret":"ds-1234","name":"Pixel"}""", """{"deviceId":"d-1","deviceSecret":"[removed]","name":"Pixel"}"""),
		Vector("json_token", """hello {"t":"hello","token":"tok-abc","device":"d-1"}""", """hello {"t":"hello","token":"[removed]","device":"d-1"}"""),
		Vector("json_nested_secret", """{"hubAuth":{"deviceId":"d1","secret":"s3cr3t"}}""", """{"hubAuth":{"deviceId":"d1","secret":"[removed]"}}"""),
		Vector("json_spaced", """{ "apiKey" : "k-123" }""", """{ "apiKey" : "[removed]" }"""),
		Vector("kv_apikey", """audiomuse apiKey=sk-123 ok""", """audiomuse apiKey=[removed] ok"""),
		Vector("kv_env_style", """SLSKD_API_KEY=abc HUB_TOKEN=tok2 HUB_NAME=home""", """SLSKD_API_KEY=[removed] HUB_TOKEN=[removed] HUB_NAME=home"""),
		Vector("kv_colon", """HubManager: token: abc123""", """HubManager: token: [removed]"""),
		Vector("kv_quoted", """password="hunter 2" next""", """password="[removed]" next"""),
		Vector("query_apikey", """GET http://am.local:8000/api/x?apiKey=abc&q=1""", """GET http://am.local:8000/api/x?apiKey=[removed]&q=1"""),
		Vector("url_inside_json", """{"url":"https://nd.example.org/rest/stream?u=bob&t=abc&s=def&id=1"}""", """{"url":"https://nd.example.org/rest/stream?u=[removed]&t=[removed]&s=[removed]&id=1"}"""),
		Vector("url_inside_escaped_json", """payload={\"src\":\"https://nd/rest/stream?id=1&t=abc&s=def\"}""", """payload={\"src\":\"https://nd/rest/stream?id=1&t=[removed]&s=[removed]\"}"""),
		Vector("json_escaped_password", """body="{\"user\":\"bob\",\"password\":\"hunter2\"}"""", """body="{\"user\":\"bob\",\"password\":\"[removed]\"}""""),
		Vector("json_escaped_token_spaced", """frame {\"t\":\"hello\", \"token\" : \"tok-9\"}""", """frame {\"t\":\"hello\", \"token\" : \"[removed]\"}"""),
		Vector("url_userinfo", """fetch https://bob:hunter2@nd.example.org/rest/ping""", """fetch https://[removed]@nd.example.org/rest/ping"""),
		Vector("plain_ping", """GET /rest/ping?v=1.16.1&c=navic ok""", """GET /rest/ping?v=1.16.1&c=navic ok"""),
		Vector("plain_player", """Player: track changed to 3 of 12 (id=tr-1)""", """Player: track changed to 3 of 12 (id=tr-1)"""),
		Vector("plain_words", """Pressed the key 5 times; token refresh scheduled""", """Pressed the key 5 times; token refresh scheduled"""),
		Vector("plain_json", """{"t":"progress","positionMs":1200,"index":3}""", """{"t":"progress","positionMs":1200,"index":3}"""),
		Vector("plain_url", """https://hub.example.org:4790/hub/info?format=json""", """https://hub.example.org:4790/hub/info?format=json"""),
		// the 21 cases v3 adds (contract C1, redaction-vectors-v3.json, bug-fix round 2026-12-16), verbatim.
		Vector("sq_field_eq", "login password='hunter2' ok", "login password='[removed]' ok"),
		Vector("sq_repr_dict", "settings {'user': 'bob', 'password': 'hunter two', 'port': 4533}", "settings {'user': 'bob', 'password': '[removed]', 'port': 4533}"),
		Vector("sq_repr_dq_value", "cfg {'api_key': \"it's-a-key\", 'x': 1}", "cfg {'api_key': \"[removed]\", 'x': 1}"),
		Vector("sq_escaped_quote", "token='a\\'b c' next=1", "token='[removed]' next=1"),
		Vector("dq_name_sq_value", "{\"token\": 'abc def'}", "{\"token\": '[removed]'}"),
		Vector("sq_empty_value", "password='' user=bob", "password='[removed]' user=bob"),
		Vector("sq_open_value_untouched", "note: the key 'abc is not closed", "note: the key 'abc is not closed"),
		Vector("sq_none_untouched", "{'password': None, 'user': 'bob'}", "{'password': None, 'user': 'bob'}"),
		Vector("sq_prose_untouched", "the key 'abc' is fine, don't worry", "the key 'abc' is fine, don't worry"),
		Vector("sq_argv_list", "run ['--password=hunter2', '--user=bob']", "run ['--password=[removed]', '--user=bob']"),
		Vector("sq_command_repr", "Command '['mount','-o','password=s3cret']' failed", "Command '['mount','-o','password=[removed]']' failed"),
		Vector("unquoted_value_ends_at_space", "password: hunter two", "password: [removed] two"),
		Vector("unquoted_nbsp_is_not_a_space", "password: hunter2\u00a0two next", "password: [removed] next"),
		Vector("name_is_ascii_only", "pas\u017fword='abc' stays", "pas\u017fword='abc' stays"),
		Vector("userinfo_space", "GET https://bob:pa ss@host.example/rest/ping", "GET https://[removed]@host.example/rest/ping"),
		Vector("userinfo_digits_password", "GET https://bob:12345@host.example/rest/ping", "GET https://[removed]@host.example/rest/ping"),
		Vector("userinfo_port_then_email_untouched", "connect http://nd.example.org:4533 for bob@example.org", "connect http://nd.example.org:4533 for bob@example.org"),
		Vector("userinfo_port_dot_then_email_untouched", "Retrying http://nd:4533. Contact bob@example.org", "Retrying http://nd:4533. Contact bob@example.org"),
		Vector("userinfo_port_comma_then_email_untouched", "listening on http://0.0.0.0:8899, owner admin@example.org", "listening on http://0.0.0.0:8899, owner admin@example.org"),
		Vector("userinfo_ipv6_then_email_untouched", "listening on http://[::1]:8899 owner admin@example.org", "listening on http://[::1]:8899 owner admin@example.org"),
		Vector("userinfo_scheme_after_non_ascii", "nota:\u00e9https://bob:pw@h.example/x", "nota:\u00e9https://[removed]@h.example/x"),
	)

	private fun check(vararg names: String) {
		for (name in names) {
			val v = vectors.single { it.name == name }
			assertEquals(v.output, redact(v.input), v.name)
		}
	}

	@Test
	fun redacts_subsonic_params() {
		check("subsonic_params", "subsonic_p_enc")
		assertEquals(
			"GET /rest/stream?u=[removed]&t=[removed]&s=[removed]&p=[removed]",
			redact("GET /rest/stream?u=bob&t=abc&s=def&p=enc:xyz")
		)
	}

	@Test
	fun redacts_bearer_any_case() {
		check("bearer_header", "bearer_header_lower", "bearer_bare_upper", "bearer_json_header")
	}

	@Test
	fun redacts_secret_fields() {
		check(
			"json_password", "json_password_escaped_quote", "json_device_secret", "json_token",
			"json_nested_secret", "json_spaced", "kv_apikey", "kv_env_style", "kv_colon", "kv_quoted",
			"query_apikey"
		)
	}

	@Test
	fun redacts_secret_fields_in_escaped_json() {
		check("json_escaped_password", "json_escaped_token_spaced")
	}

	@Test
	fun redacts_url_inside_json() {
		check("url_inside_json", "url_inside_escaped_json", "url_userinfo")
	}

	@Test
	fun leaves_plain_lines() {
		check("plain_ping", "plain_player", "plain_words", "plain_json", "plain_url")
	}

	@Test
	fun every_shared_vector_matches() {
		assertEquals(48, vectors.size)
		val wrong = vectors.filter { redact(it.input) != it.output }.map { it.name }
		assertEquals(emptyList(), wrong)
	}

	@Test
	fun redaction_is_idempotent_on_every_vector() {
		for (v in vectors) assertEquals(v.output, redact(v.output), v.name)
	}

	/** B-438 (C1): the rule is linear in the line's length. Three lines of 200,000 characters, each under a second. */
	@Test
	fun long_lines_are_redacted_in_linear_time() {
		val lines = mapOf(
			"key repeated" to "key".repeat(66_667).substring(0, 200_000),
			"dots before ://u:p" to "a.".repeat(100_000) + "://u:p",
			"password=' never closed" to "password='" + "x".repeat(199_990)
		)
		for ((name, line) in lines) {
			val start = TimeSource.Monotonic.markNow()
			redact(line)
			val took = start.elapsedNow()
			assertTrue(took < 1.seconds, "$name took $took")
		}
	}

	/** A value made of 100,000 escapes: the engine may close it or give up, but it answers and the value does not stay. */
	@Test
	fun escape_heavy_line_does_not_throw() {
		val out = redact("password='" + "\\a".repeat(100_000) + "' next")
		assertFalse("\\a\\a" in out, "the value was left in the line")
	}

	@Test
	fun header_has_versions() {
		val known = LogsHeader(
			appVersion = "0.4.0 (36a8ea5)",
			androidVersion = "Android 17 (API 37)",
			deviceModel = "Google Pixel 9",
			serverVersion = "0.4.0 (678af87)"
		)
		val text = logsFileText(known, emptyList())
		assertTrue("Worbus 0.4.0 (36a8ea5)" in text, text)
		assertTrue("Android 17 (API 37)" in text, text)
		assertTrue("Google Pixel 9" in text, text)
		assertTrue("Worbus Server 0.4.0 (678af87)" in text, text)
		val unknown = logsFileText(known.copy(serverVersion = null), emptyList())
		assertTrue("server version unknown" in unknown, unknown)
		assertFalse("678af87" in unknown, unknown)
	}

	@Test
	fun device_name_and_file_name() {
		assertEquals("Google Pixel 9", deviceModelName("Google", "Pixel 9"))
		assertEquals("Samsung SM-S921B", deviceModelName("samsung", "SM-S921B"))
		assertEquals("Google Pixel 9", deviceModelName("Google", "Google Pixel 9"))
		assertEquals("Pixel 9", deviceModelName("", "Pixel 9"))
		assertEquals("worbus-logs-20261106-090502.txt", logsFileName(2026, 11, 6, 9, 5, 2))
	}

	@Test
	fun logs_file_has_no_planted_secret() {
		val planted = listOf(
			"D/HubManager: hello {\"deviceSecret\":\"planted-ds-77\"}",
			"I/okhttp: --> GET https://nd.example.org/rest/ping?u=planted-user&t=planted-t&s=planted-s",
			"I/okhttp: Authorization: Bearer planted-bearer",
			"W/Login: password=planted-pw"
		)
		val header = LogsHeader("0.4.0 (36a8ea5)", "Android 17 (API 37)", "Google Pixel 9", null)
		val text = logsFileText(header, planted)
		for (secret in listOf("planted-ds-77", "planted-user", "planted-t", "planted-s", "planted-bearer", "planted-pw")) {
			assertFalse(secret in text, secret)
		}
		assertTrue(text.startsWith("Worbus 0.4.0 (36a8ea5)\n"), text)
		assertTrue("Authorization: [removed]" in text, text)
	}

	/** Review I2: the Logs screen's row draws the line redacted, so selecting or screenshotting it gives no more than Share logs. */
	@Test
	fun log_row_shows_redacted_text() {
		val line = LogLine(
			id = 1,
			type = LogLineType.Info,
			text = "okhttp: --> GET https://nd.example.org/rest/ping?u=planted-user&t=planted-t&s=planted-s Authorization: Bearer planted-bearer",
			rawText = "I/okhttp: --> GET https://nd.example.org/rest/ping?u=planted-user&t=planted-t&s=planted-s Authorization: Bearer planted-bearer"
		)
		val shown = logLineShown(line)
		for (secret in listOf("planted-user", "planted-t", "planted-s", "planted-bearer")) {
			assertFalse(secret in shown, "$secret left in: $shown")
		}
		assertEquals(redact(line.text), shown)
	}

	// B-438 review 6: the fail-closed guard also holds where the regex engine signals another way (ICU on a device).
	@Test
	fun a_rule_that_throws_anything_ordinary_leaves_the_marker_not_the_line() {
		val secret = "password=hunter2"
		assertEquals(LOG_LINE_UNREADABLE, redactWith(secret) { throw IllegalStateException("engine") })
		assertEquals(LOG_LINE_UNREADABLE, redactWith(secret) { throw IndexOutOfBoundsException("icu") })
		assertEquals(LOG_LINE_UNREADABLE, redactWith(secret) { throw StackOverflowError() })
		assertEquals("ok", redactWith("x") { "ok" })
	}

	@Test
	fun a_cancellation_is_never_swallowed_and_other_errors_pass_through() {
		var cancelled = false
		try {
			redactWith("x") { throw kotlin.coroutines.cancellation.CancellationException("stop") }
		} catch (_: kotlin.coroutines.cancellation.CancellationException) {
			cancelled = true
		}
		assertTrue(cancelled)
		var passed = false
		try {
			redactWith("x") { throw OutOfMemoryError() }
		} catch (_: OutOfMemoryError) {
			passed = true
		}
		assertTrue(passed)
	}
}
