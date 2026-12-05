package org.fetchbird.android.core.security

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

object DiagnosticsRedactor {

    private val bearerRegex = Regex("""(?i)(Bearer|Basic|Token)\s+[A-Za-z0-9\-._~+/]+=*""")
    private val headerSecretRegex = Regex("""(?i)(Authorization|Cookie|Set-Cookie|X-API-Key|X-Stream-Auth)\s*[:=]\s*[^\s,;]+""")
    private val urlCredsRegex = Regex("""(?i)(https?|socks5h?|ftp)://([^:@/\s]+):([^@/\s]+)@""")
    private val signedQueryRegex = Regex("""(?i)([?&](?:X-Amz-Signature|X-Amz-Credential|X-Goog-Signature|Signature|token|key|secret|auth|password)=)([^&\s]+)""")
    private val ipv4Regex = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val pathRegex = Regex("""(?:/storage/emulated/\d+(?:/[^\s"']+)?|/data/user/\d+/[^\s"']+|content://com\.android\.externalstorage\.documents/[^\s"']+|[A-Za-z]:\\[^\s"']+)""")
    private val ipv6Regex = Regex("""\[[0-9A-Fa-f:]{2,39}\]|(?<![0-9A-Fa-f:])(?:(?:[0-9A-Fa-f]{1,4}:){2,7}[0-9A-Fa-f]{1,4}|(?:[0-9A-Fa-f]{1,4}:)*::(?:[0-9A-Fa-f]{1,4}:)*[0-9A-Fa-f]{0,4})(?![0-9A-Fa-f:])""")

    fun redact(
        input: String,
        redactTokens: Boolean = true,
        maskHostIpAndSignatures: Boolean = true,
        anonymizePaths: Boolean = false
    ): String {
        var result = input
        if (redactTokens) {
            result = urlCredsRegex.replace(result, "$1://$2:[REDACTED_SECRET]@")
            result = bearerRegex.replace(result, "$1 [REDACTED_SECRET]")
            result = headerSecretRegex.replace(result) { match ->
                val key = match.groupValues[1]
                "$key: [REDACTED_SECRET]"
            }
        }
        if (maskHostIpAndSignatures) {
            result = signedQueryRegex.replace(result, "$1[REDACTED_SIG]")
            result = ipv4Regex.replace(result, "[REDACTED_IP]")
            result = ipv6Regex.replace(result) { m ->
                val v = m.value
                // Avoid redacting HH:MM:SS timestamps (all digits, 2 colons, no brackets or ::)
                if (!v.startsWith("[") && !v.contains("::") && v.count { it == ':' } == 2 && v.replace(":", "").all { it.isDigit() }) {
                    v
                } else {
                    "[REDACTED_IP]"
                }
            }
        }
        if (anonymizePaths) {
            result = pathRegex.replace(result) { match ->
                val hash = sha256Short(match.value)
                "path://uuid-$hash"
            }
        }
        return result
    }

    fun formatEventJsonObject(
        id: Long,
        ts: Long,
        level: String,
        domain: String,
        type: String,
        code: String?,
        msg: String
    ): JSONObject = JSONObject().apply {
        put("id", id)
        put("ts", ts)
        put("level", level)
        put("domain", domain)
        put("type", type)
        if (!code.isNullOrEmpty()) {
            put("code", code)
        }
        put("msg", msg)
    }

    fun formatEventJson(
        id: Long,
        ts: Long,
        level: String,
        domain: String,
        type: String,
        code: String?,
        msg: String,
        redactTokens: Boolean = true,
        maskHostIpAndSignatures: Boolean = true,
        anonymizePaths: Boolean = false
    ): String {
        val cleanMsg = redact(msg, redactTokens, maskHostIpAndSignatures, anonymizePaths)
        return formatEventJsonObject(id, ts, level, domain, type, code, cleanMsg).toString()
    }

    fun formatEventsJsonArray(
        events: List<RedactedEventRecord>,
        redactTokens: Boolean,
        maskHostIpAndSignatures: Boolean,
        anonymizePaths: Boolean
    ): String {
        val arr = JSONArray()
        for (ev in events) {
            val cleanMsg = redact(ev.message, redactTokens, maskHostIpAndSignatures, anonymizePaths)
            arr.put(
                formatEventJsonObject(
                    id = ev.id,
                    ts = ev.occurredAt,
                    level = ev.level,
                    domain = ev.domain,
                    type = ev.eventType,
                    code = ev.errorCode,
                    msg = cleanMsg
                )
            )
        }
        return arr.toString(2)
    }

    data class RedactedEventRecord(
        val id: Long,
        val occurredAt: Long,
        val level: String,
        val domain: String,
        val eventType: String,
        val errorCode: String?,
        val message: String
    )

    fun sha256Short(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.take(6).joinToString("") { "%02x".format(it) }
    }
}
