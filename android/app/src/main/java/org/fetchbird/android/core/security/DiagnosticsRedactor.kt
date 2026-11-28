package org.fetchbird.android.core.security

import java.security.MessageDigest

object DiagnosticsRedactor {

    private val bearerRegex = Regex("""(?i)(Bearer|Basic|Token)\s+[A-Za-z0-9\-._~+/]+=*""")
    private val headerSecretRegex = Regex("""(?i)(Authorization|Cookie|Set-Cookie|X-API-Key|X-Stream-Auth)\s*[:=]\s*[^\s,;]+""")
    private val signedQueryRegex = Regex("""(?i)([?&](?:X-Amz-Signature|X-Amz-Credential|X-Goog-Signature|Signature|token|key|secret|auth|password)=)([^&\s]+)""")
    private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val pathRegex = Regex("""(?:/storage/emulated/\d+|/data/user/\d+/[^\s"']+|[A-Za-z]:\\[^\s"']+)""")

    fun redact(
        input: String,
        redactTokens: Boolean = true,
        maskHostIpAndSignatures: Boolean = true,
        anonymizePaths: Boolean = false
    ): String {
        var result = input
        if (redactTokens) {
            result = bearerRegex.replace(result, "$1 [REDACTED_SECRET]")
            result = headerSecretRegex.replace(result) { match ->
                val key = match.groupValues[1]
                "$key: [REDACTED_SECRET]"
            }
        }
        if (maskHostIpAndSignatures) {
            result = signedQueryRegex.replace(result, "$1[REDACTED_SIG]")
            result = ipv4Regex.replace(result, "[REDACTED_IP]")
        }
        if (anonymizePaths) {
            result = pathRegex.replace(result) { match ->
                val hash = sha256Short(match.value)
                "path://uuid-$hash"
            }
        }
        return result
    }

    fun sha256Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
