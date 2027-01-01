package eu.kanade.tachiyomi.crash

/**
 * Deterministic sanitizer enforcing InkCurl's privacy contract for crash reporting.
 *
 * Strips URLs (including `ws://`/`wss://` and scheme-relative URLs), content/file URIs,
 * local filesystem paths (including paths containing spaces or preceded by punctuation),
 * hostnames from network errors, raw IP addresses, email addresses, and credential-like
 * tokens (including JSON-quoted key/value pairs).
 *
 * For outbound [Throwable] messages (both fatal and non-fatal), [sanitizeThrowable] emits
 * only the original exception class name and safe placeholder tokens (`<redacted>`, `<url>`,
 * `<uri>`, `<email>`, `<host>`, `<ip>`, `<path>`), discarding all arbitrary free-text prose so
 * manga titles or chapter names can never leak via pattern-matching gaps.
 *
 * Custom diagnostic keys are restricted to [ALLOWED_DIAGNOSTIC_KEYS] by [sanitizeAttribute].
 */
object CrashReportSanitizer {

    const val MAX_MESSAGE_LENGTH = 512
    const val MAX_ATTRIBUTE_VALUE_LENGTH = 128

    /**
     * Explicit allowlist of non-identifying technical diagnostic keys.
     * Any key outside this set (e.g. `manga_title`, `chapter_name`, `profile_name`, `user_email`)
     * is rejected by [sanitizeAttribute].
     */
    val ALLOWED_DIAGNOSTIC_KEYS: Set<String> = setOf(
        "app_version",
        "crash_category",
        "device_ram_tier",
        "posture",
        "renderer_mode",
        "safe_mode_active",
        "webgpu_active",
    )

    private val EMAIL_REGEX = Regex("""[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+\.[A-Za-z]{2,}""")
    private val URL_REGEX = Regex(
        """(?i)(?:\b(?:https?|ftps?|wss?)://\S+|(?:^|(?<=[\s(\["'=:,]))//[A-Za-z0-9.\-]+\S*)""",
    )
    private val URI_REGEX = Regex("""(?i)\b(?:content|file)://\S+""")
    private val SECRET_REGEX = Regex(
        """(?i)(?:bearer\s+[A-Za-z0-9._\-~+/]+=*|["']?(?:api[_-]?key|access[_-]?token|refresh[_-]?token|auth[_-]?token|id[_-]?token|token|password|passwd|secret)["']?\s*[:=]\s*(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\S+))""",
    )
    private val FILE_PATH_REGEX = Regex(
        """(?:^|(?<=[\s(\["'=,;:|]))/(?:storage|sdcard|data|mnt|proc|vendor|system|Users|home)/(?:(?!<(?:redacted|url|uri|email|host|ip|path)>)[^"'\r\n)])*""",
    )
    private val HOST_ERROR_REGEX = Regex(
        """(?i)(?:unable to resolve host|unknown host|failed to resolve host)\s+["']?[^\s"':,;)]+["']?""",
    )
    private val IPV4_REGEX = Regex("""(?<![\d.])(?:\d{1,3}\.){3}\d{1,3}(?::\d+)?(?![\d.])""")
    private val IPV6_REGEX = Regex("""\[[0-9A-Fa-f:]+\](?::\d+)?|(?<![0-9A-Fa-f:])(?:[0-9A-Fa-f]{1,4}:){2,7}[0-9A-Fa-f]{0,4}(?![0-9A-Fa-f:])""")
    private val PLACEHOLDER_TOKEN_REGEX = Regex("""<(?:redacted|url|uri|email|host|ip|path)>""")

    fun sanitizeMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val scrubbed = raw
            .replace(SECRET_REGEX, "<redacted>")
            .replace(URI_REGEX, "<uri>")
            .replace(URL_REGEX, "<url>")
            .replace(EMAIL_REGEX, "<email>")
            .replace(FILE_PATH_REGEX, "<path>")
            .replace(HOST_ERROR_REGEX, "<host>")
            .replace(IPV6_REGEX, "<ip>")
            .replace(IPV4_REGEX, "<ip>")
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        return if (scrubbed.length <= MAX_MESSAGE_LENGTH) {
            scrubbed
        } else {
            scrubbed.take(MAX_MESSAGE_LENGTH - 3) + "..."
        }
    }

    /**
     * Produces a free-text-free summary containing only placeholder tokens extracted from
     * [sanitizeMessage], guaranteeing arbitrary text (such as reading titles or chapter names)
     * cannot leave the device in outbound exception messages or breadcrumbs.
     */
    fun sanitizeOutboundMessage(raw: String?): String {
        val scrubbed = sanitizeMessage(raw)
        if (scrubbed.isEmpty()) return ""
        val tokens = PLACEHOLDER_TOKEN_REGEX.findAll(scrubbed)
            .map { it.value }
            .distinct()
            .joinToString(" ")
        return tokens.take(MAX_MESSAGE_LENGTH)
    }

    /**
     * Returns a sanitized `(key, value)` pair if [key] is explicitly allowlisted, or `null`
     * if [key] is rejected.
     */
    fun sanitizeAttribute(key: String, value: String?): Pair<String, String>? {
        val normalizedKey = key.trim().lowercase()
        if (normalizedKey !in ALLOWED_DIAGNOSTIC_KEYS) return null
        val sanitizedValue = sanitizeMessage(value).take(MAX_ATTRIBUTE_VALUE_LENGTH)
        return normalizedKey to sanitizedValue
    }

    /**
     * Wraps [throwable] and its cause chain into [SanitizedCrashException] instances preserving
     * original class names and stack traces while discarding all free-text prose (retaining only
     * redacted placeholder tokens from [sanitizeOutboundMessage]).
     */
    fun sanitizeThrowable(throwable: Throwable, maxDepth: Int = 8): SanitizedCrashException {
        return sanitizeThrowableInternal(throwable, depth = 0, maxDepth = maxDepth, seen = HashSet())
    }

    private fun sanitizeThrowableInternal(
        throwable: Throwable,
        depth: Int,
        maxDepth: Int,
        seen: MutableSet<Throwable>,
    ): SanitizedCrashException {
        seen.add(throwable)
        val originalType = (throwable as? SanitizedCrashException)?.originalClassName
            ?: throwable.javaClass.name
        val cleanTokens = sanitizeOutboundMessage(throwable.message)
        val formattedMessage = if (cleanTokens.isEmpty()) {
            originalType
        } else {
            "$originalType: $cleanTokens"
        }
        val nextCause = throwable.cause
        val sanitizedCause = if (nextCause != null && depth < maxDepth && nextCause !in seen) {
            sanitizeThrowableInternal(nextCause, depth + 1, maxDepth, seen)
        } else {
            null
        }
        return SanitizedCrashException(
            originalClassName = originalType,
            sanitizedMessage = formattedMessage,
            cause = sanitizedCause,
        ).apply {
            stackTrace = throwable.stackTrace
            for (suppressed in throwable.suppressed) {
                if (depth < maxDepth && suppressed !in seen) {
                    addSuppressed(
                        sanitizeThrowableInternal(suppressed, depth + 1, maxDepth, seen),
                    )
                }
            }
        }
    }
}

class SanitizedCrashException(
    val originalClassName: String,
    sanitizedMessage: String,
    cause: Throwable? = null,
) : RuntimeException(sanitizedMessage, cause)
