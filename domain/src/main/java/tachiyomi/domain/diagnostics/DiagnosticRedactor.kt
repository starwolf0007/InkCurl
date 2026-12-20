package tachiyomi.domain.diagnostics

import java.net.URI

/**
 * Redacts credentials, tokens, cookies, API keys, emails, and query/fragment parameters
 * from diagnostic strings and URLs before they are displayed, copied, or exported.
 */
object DiagnosticRedactor {

    private val credentialHeader = Regex(
        """(?im)\b(?:proxy-authorization|authorization|set-cookie|cookie|x-api-key|api-key|x-auth-token|auth)[ \t]*[:=][^\r\n]*""",
    )
    private val authSchemeToken = Regex("""(?i)\b(Bearer|Basic)[ \t]+[^\s,;]+""")
    private val urlCredentials = Regex("""(?i)(https?://)[^/\s?#]+@""")
    private val urlQueryOrFragment = Regex("""(?i)(https?://[^\s?#'"<>]+)[?#][^\s'"<>]*""")
    private val secretKeyValue = Regex(
        """(?i)\b((?:access[-_ ]?|refresh[-_ ]?|id[-_ ]?)token|api[-_ ]?key|apikey|password|passwd|secret|session[-_ ]?id|session|cookie)[ \t]*[:=][ \t]*(?:"[^"\r\n]*"?|'[^'\r\n]*'?|[^\s,;\r\n]+)""",
    )
    private val recognizableKey = Regex(
        """\b(?:AIza[0-9A-Za-z_-]{20,}|sk-or-v1-[0-9A-Za-z_-]{12,}|sk-[0-9A-Za-z_-]{12,}|gh[pousr]_[0-9A-Za-z_]{12,}|cwa_[0-9A-Za-z_-]{12,}|eyJ[0-9A-Za-z_-]{8,}\.eyJ[0-9A-Za-z_-]{8,}\.[0-9A-Za-z_-]{8,})\b""",
    )
    private val emailPattern = Regex("""\b[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}\b""")
    private val localStoragePath = Regex("""(?i)(?:/storage/emulated/\d+/[^\s,;'"]+|content://[^\s,;'"]+)""")

    fun redact(text: String): String {
        if (text.isEmpty()) return text
        val headersRemoved = credentialHeader.replace(text, "[redacted header]")
        val tokensRemoved = authSchemeToken.replace(headersRemoved) { "${it.groupValues[1]} [redacted]" }
        val urlsWithoutCreds = urlCredentials.replace(tokensRemoved) { it.groupValues[1] }
        val urlsWithoutQuery = urlQueryOrFragment.replace(urlsWithoutCreds) { it.groupValues[1] }
        val secretsRemoved = secretKeyValue.replace(urlsWithoutQuery) { "${it.groupValues[1]}=[redacted]" }
        val keysRemoved = recognizableKey.replace(secretsRemoved, "[redacted]")
        val emailsRemoved = emailPattern.replace(keysRemoved, "[redacted email]")
        return localStoragePath.replace(emailsRemoved, "[redacted path]")
    }

    fun sanitizeUrlTarget(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host
            if (scheme.isNullOrBlank() || host.isNullOrBlank()) {
                redact(trimmed)
            } else {
                val port = uri.port
                val portSuffix = if (
                    port <= 0 ||
                    (scheme == "http" && port == 80) ||
                    (scheme == "https" && port == 443)
                ) {
                    ""
                } else {
                    ":$port"
                }
                val cleanPath = uri.rawPath?.takeIf { it.isNotEmpty() && it != "/" }.orEmpty()
                "$scheme://$host$portSuffix$cleanPath"
            }
        } catch (_: Exception) {
            redact(trimmed)
        }
    }
}
