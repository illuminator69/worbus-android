package app.worbus.util

import kotlin.coroutines.cancellation.CancellationException

/**
 * Worbus P4 N3 (design §6.8): the ONE redaction rule for everything a tester sends — the Logs
 * screen's Share logs file and its copy, and the crash screen's report. Applied per line; each
 * secret's value becomes [LOG_REDACTION_MARK], its name stays so the line still says what it was.
 *
 * Rule v3 (bug-fix round 2026-12-16, contract C1, B-438). The rule and its vectors are shared with
 * the launcher, lb-bot and Worbus for desktop (`redaction-vectors-v3.json`; `LogRedactionTest` holds
 * them verbatim, and a Python reference `redact_v3_reference.py` is the rule written once).
 * Character classes are ASCII in every copy: whitespace is exactly space, tab, CR, LF, FF, VT; a word
 * character is `[A-Za-z0-9_]`; names match ASCII case-insensitively (the inline `(?i)` flag, because
 * Kotlin's [RegexOption.IGNORE_CASE] also turns on Unicode case folding, which would read `ſ` as `s`);
 * "any character" never crosses CR or LF. No `\s`, `\w` or `\b` below.
 * In order:
 *  a'. the same field inside escaped JSON (a JSON document carried as a string, its quotes written
 *     `\"`): `\"name\": \"value\"`, the value ending at the next `\"`;
 *  a. a quoted field whose name contains password, secret, token, apikey, key or authorization (any
 *     ASCII case): the name and the string value are each in double or single quotes
 *     (`{'password': 'two words'}`); the value may hold escaped quotes;
 *  b. the same names unquoted, `name=value` or `name: value`, not preceded by a name character or
 *     `"`: a double- or single-quoted value, or an optional `Bearer `/`Basic ` plus one run up to
 *     whitespace, `&`, `,`, `;` or a quote. A redacted value keeps the quotes it had;
 *  c. a bare `bearer <credential>`, any case;
 *  d. the Subsonic login query parameters `u`, `t`, `s` and `p` (lower case) after `?` or `&`;
 *  e. the userinfo of a URL, `scheme://user:pass@`; the password has no whitespace, or (second form)
 *     holds spaces or tabs: 1 to 64 characters, none of `/`, `@`, `"`, CR, LF, with an IPv6 host or a
 *     password that starts like a port followed by words (`http://host:4533 for bob@example.org`)
 *     left alone.
 *
 * Linear in the line's length: a name is a possessive run, rule e finds the tail after `://` and
 * walks back over the scheme once, a quoted value is read in possessive chunks. Known limits, pinned
 * by vectors: a bare value ends at whitespace; an unclosed single quote is left alone; `None` is not
 * a value; a credential split across two lines is not caught by a per-line rule.
 *
 * A line that runs the regex engine out of stack (an escape-heavy value, many thousands of `\x`
 * pairs), or that makes the engine throw a runtime exception, is not passed on: it comes back as
 * [LOG_LINE_UNREADABLE]. A cancellation is rethrown.
 */
fun redact(line: String): String = redactWith(line, ::redactRules)

/** [redact] with the rules as a parameter, so a test can make them fail. */
internal fun redactWith(line: String, rules: (String) -> String): String = try {
	rules(line)
} catch (e: CancellationException) {
	throw e
} catch (_: StackOverflowError) {
	LOG_LINE_UNREADABLE
} catch (_: RuntimeException) {
	// Another engine (ICU on a device) may signal a bad line in another way: still not passed on.
	LOG_LINE_UNREADABLE
}

private fun redactRules(line: String): String {
	var s = ESCAPED_QUOTED_FIELD.replace(line) { m ->
		"\\\"${m.groupValues[1]}\\\"${m.groupValues[2]}\\\"$LOG_REDACTION_MARK\\\""
	}
	s = QUOTED_FIELD.replace(s) { m ->
		val q = m.groupValues[1]
		val valueQuote = m.groupValues[4].ifEmpty { m.groupValues[5] }
		"$q${m.groupValues[2]}$q${m.groupValues[3]}$valueQuote$LOG_REDACTION_MARK$valueQuote"
	}
	s = UNQUOTED_FIELD.replace(s) { m ->
		val valueQuote = m.groupValues[3].ifEmpty { m.groupValues[4] }
		m.groupValues[1] + m.groupValues[2] + valueQuote + LOG_REDACTION_MARK + valueQuote
	}
	s = BARE_BEARER.replace(s) { m -> m.groupValues[1] + " " + LOG_REDACTION_MARK }
	s = SUBSONIC_PARAM.replace(s) { m -> m.groupValues[1] + m.groupValues[2] + "=" + LOG_REDACTION_MARK }
	return redactUserinfo(s)
}

/** The mark a removed value is replaced with, in every app of the stack. */
const val LOG_REDACTION_MARK = "[removed]"

/** What a line becomes when the rule could not be applied to it safely (see [redact]). */
const val LOG_LINE_UNREADABLE = "[line removed: too long to redact]"

private const val WS = "[ \\t\\r\\n\\f\\u000B]"
private const val NAME_CHAR = "[A-Za-z0-9_.\\-]"
private const val SENSITIVE = "(?:password|secret|token|apikey|key|authorization)"

/** A name that holds a sensitive word: the word is looked for once, then the run is taken possessively. */
private const val FIELD_NAME = "(?=$NAME_CHAR*?$SENSITIVE)$NAME_CHAR++"

/** A double-quoted string body and its closing quote, read in possessive chunks; `\x` is one escape. */
private const val DQ_BODY = "(?:[^\"\\\\\\r\\n]++|\\\\[^\\r\\n])*+\""
private const val SQ_BODY = "(?:[^'\\\\\\r\\n]++|\\\\[^\\r\\n])*+'"

/** Rule a': `\"name\"<ws>:<ws>\"value\"`, the value running to the next `\"`. */
private val ESCAPED_QUOTED_FIELD = Regex(
	"(?i)\\\\\"($FIELD_NAME)\\\\\"($WS*:$WS*)\\\\\"(?:[^\\\\\\r\\n]++|\\\\(?!\"))*+\\\\\""
)

/** Rule a: groups 1 quote of the name, 2 name, 3 separator, 4 or 5 the value's quote. */
private val QUOTED_FIELD = Regex(
	"(?i)([\"'])($FIELD_NAME)\\1($WS*:$WS*)(?:(\")$DQ_BODY|(')$SQ_BODY)"
)

/** Rule b: groups 1 name, 2 separator, 3 or 4 the value's quote when it has one. */
private val UNQUOTED_FIELD = Regex(
	"(?i)(?<![A-Za-z0-9_.\\-\"])($FIELD_NAME)($WS*[:=]$WS*)" +
		"(?:(\")$DQ_BODY|(')$SQ_BODY|(?:(?:bearer|basic)$WS+)?[^ \\t\\r\\n\\f\\u000B&,;\"']+)"
)

private val BARE_BEARER = Regex("(?i)(?<![A-Za-z0-9_])(bearer)$WS+[A-Za-z0-9._~+/=\\-]+")

private val SUBSONIC_PARAM = Regex("([?&])([utsp])=([^& \\t\\r\\n\\f\\u000B\"'\\\\#<>]+)")

/**
 * Rule e's tail: `://` and a userinfo. The first form's password has no whitespace; the second may
 * hold spaces and tabs (1 to 64 characters), unless the user starts an IPv6 host or the password
 * starts with 1 to 5 digits and a non-word character (a port followed by words).
 */
private val USERINFO_TAIL = Regex(
	"://(?:[^/ \\t\\r\\n\\f\\u000B:@\"]++:[^/ \\t\\r\\n\\f\\u000B@\"]++@" +
		"|(?!\\[)[^/ \\t\\r\\n\\f\\u000B:@\"]++:(?![0-9]{1,5}[^A-Za-z0-9_])[^/@\"\\r\\n]{1,64}?@)"
)

private fun isSchemeChar(c: Char) = c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c == '+' || c == '.' || c == '-'
private fun isLetter(c: Char) = c in 'A'..'Z' || c in 'a'..'z'
private fun isWordChar(c: Char) = isLetter(c) || c in '0'..'9' || c == '_'

/**
 * Rule e. The scheme is the run of scheme characters before `://` that holds an ASCII letter standing
 * at a word boundary (the start of the line, or after a non-word character); the tail is searched
 * first and the scheme read backwards from it once, so a long line stays linear.
 */
private fun redactUserinfo(s: String): String {
	val out = StringBuilder()
	var last = 0
	var pos = 0
	while (pos <= s.length) {
		val m = USERINFO_TAIL.find(s, pos) ?: break
		val i = m.range.first
		var j = i
		while (j > last && isSchemeChar(s[j - 1])) j--
		var hasScheme = false
		for (k in j until i) {
			if (isLetter(s[k]) && (k == 0 || !isWordChar(s[k - 1]))) { hasScheme = true; break }
		}
		if (hasScheme) {
			out.append(s, last, i).append("://").append(LOG_REDACTION_MARK).append('@')
			last = m.range.last + 1
			pos = last
		} else {
			pos = i + 1
		}
	}
	out.append(s, last, s.length)
	return out.toString()
}

/** What heads a logs file: this app's version line, the phone, and the server's version when known. */
data class LogsHeader(
	/** `0.4.0 (abc1234)` ([versionLine]). */
	val appVersion: String,
	/** e.g. `Android 17 (API 37)`. */
	val androidVersion: String,
	/** e.g. `Google Pixel 9`. */
	val deviceModel: String,
	/** `welcome.server.version` from the Worbus Server, or null when this session has not heard it. */
	val serverVersion: String?
)

/** The text of `worbus-logs-<stamp>.txt`: the header, a blank line, then [lines], each redacted. */
fun logsFileText(header: LogsHeader, lines: List<String>): String = buildString {
	append("Worbus ").append(header.appVersion).append('\n')
	append(header.androidVersion).append('\n')
	append("Device: ").append(header.deviceModel).append('\n')
	append(header.serverVersion?.let { "Worbus Server $it" } ?: "Worbus Server: server version unknown").append('\n')
	append('\n')
	for (line in lines) append(redact(line)).append('\n')
}

/** [text] with every line redacted ([redact]); line breaks kept. */
fun redactLines(text: String): String = text.lines().joinToString("\n") { redact(it) }

/** `Google Pixel 9` from Android's manufacturer and model, without saying the maker twice. */
fun deviceModelName(manufacturer: String, model: String): String {
	val maker = manufacturer.trim().replaceFirstChar { it.uppercase() }
	val name = model.trim()
	return when {
		name.isEmpty() -> maker.ifEmpty { "unknown device" }
		maker.isEmpty() || name.startsWith(maker, ignoreCase = true) -> name
		else -> "$maker $name"
	}
}

/** `worbus-logs-20261106-153012.txt`, from the local date and time the file was made. */
fun logsFileName(year: Int, month: Int, day: Int, hour: Int, minute: Int, second: Int): String {
	fun two(n: Int) = n.toString().padStart(2, '0')
	return "worbus-logs-$year${two(month)}${two(day)}-${two(hour)}${two(minute)}${two(second)}.txt"
}
