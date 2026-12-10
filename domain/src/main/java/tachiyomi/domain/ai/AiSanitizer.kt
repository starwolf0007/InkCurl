/*
 * Adapted from ShinKu (https://github.com/Harrys-HQ/ShinKu), Copyright (c) ShinKu contributors.
 * Licensed under the Apache License, Version 2.0.
 */
package tachiyomi.domain.ai

private val credentialHeader = Regex(
    """(?im)\b(?:proxy-authorization|authorization|set-cookie|cookie|x-api-key)\s*[:=][^\r\n]*""",
)
private val bearerToken = Regex("""(?i)\bBearer[ \t]+[^\s,;]+""")
private val urlCredentials = Regex("""(?i)(https?://)[^/\s?#]+@""")
private val urlQuery = Regex("""(?i)(https?://[^\s?="'<>]+)\?[^\s"'<>]*""")
private val secretValue = Regex(
    """(?i)\b((?:access[-_ ]?|refresh[-_ ]?|id[-_ ]?)token|api[-_ ]?key|password|secret)[ \t]*[:=][ \t]*(?:"[^"\r\n]*"?|'[^'\r\n]*'?|[^\s,;]+)""",
)
private val recognizableKey =
    Regex("""\b(?:AIza[0-9A-Za-z_-]{20,}|sk-[0-9A-Za-z_-]{12,}|gh[pousr]_[0-9A-Za-z_]{12,})\b""")

/**
 * Scrubs credentials and secrets out of text before it is shown in a consent
 * prompt or sent to a cloud AI provider. Applied to every [RemoteAiPrompt]
 * section at construction time.
 */
fun sanitizeAiText(text: String): String {
    val headersRemoved = credentialHeader.replace(text, "[redacted header]")
    val tokensRemoved = bearerToken.replace(headersRemoved, "Bearer [redacted]")
    val urlsWithoutCredentials = urlCredentials.replace(tokensRemoved) { it.groupValues[1] }
    val urlsWithoutQueries = urlQuery.replace(urlsWithoutCredentials) { it.groupValues[1] }
    val secretsRemoved = secretValue.replace(urlsWithoutQueries) { "${it.groupValues[1]}=[redacted]" }
    return recognizableKey.replace(secretsRemoved, "[redacted]")
}
