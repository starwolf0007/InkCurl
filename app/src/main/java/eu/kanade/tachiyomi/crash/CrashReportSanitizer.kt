package eu.kanade.tachiyomi.crash

/**
 * Deterministic sanitizer enforcing InkCurl's privacy contract for opt-in crash reporting.
 *
 * Strips URLs, content/file URIs, local filesystem paths, email addresses, and credential-like
 * tokens from diagnostic messages and exception chains, and restricts custom diagnostic keys
 * to an explicit technical allowlist so manga titles, chapter names, source URLs, Drive paths,
 * and Family Mode profile metadata can never be attached to outbound reports.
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
    private val URL_REGEX = Regex("""(?i)\b(?:https?|ftp)://\S+""")
    private val URI_REGEX = Regex("""(?i)\b(?:content|file)://\S+""")
    private val SECRET_REGEX = Regex(
        """(?i)(?:bearer\s+[A-Za-z0-9._\-~+/]+=*|(?:api[_-]?key|access[_-]?token|refresh[_-]?token|token|password|secret)\s*[:=]\s*\S+)""",
    )
    private val FILE_PATH_REGEX = Regex(
        """(?:^|(?<=[\s(\["'=,]))/(?:storage|sdcard|data|mnt|proc|vendor|system|Users|home)/\S+""",
    )

    fun sanitizeMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        val scrubbed = raw
            .replace(SECRET_REGEX, "<redacted>")
            .replace(URL_REGEX, "<url>")
            .replace(URI_REGEX, "<uri>")
            .replace(EMAIL_REGEX, "<email>")
            .replace(FILE_PATH_REGEX, "<path>")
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
     * original class names and stack traces while scrubbing sensitive substrings from messages.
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
        val cleanMessage = sanitizeMessage(throwable.message)
        val formattedMessage = if (cleanMessage.isEmpty()) {
            originalType
        } else {
            "$originalType: $cleanMessage"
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
