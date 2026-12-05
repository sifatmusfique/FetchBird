package org.fetchbird.android.core.security

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.regex.Pattern

data class ScopedCookie(
    val name: String,
    val value: String,
    val domain: String,
    val path: String = "/",
    val expiresAt: Long? = null,
    val isSecure: Boolean = false,
    val isHttpOnly: Boolean = false
) {
    fun isExpired(currentTimeMillis: Long = System.currentTimeMillis()): Boolean {
        return expiresAt != null && currentTimeMillis >= expiresAt
    }

    fun toHeaderString(): String = "$name=$value"
}

class ScopedCookieStore {

    private val cookies = ConcurrentHashMap<String, ScopedCookie>()
    private val ipv4Pattern = Pattern.compile("^(\\d{1,3}\\.){3}\\d{1,3}$")
    private val _cookiesFlow = MutableStateFlow<List<ScopedCookie>>(emptyList())
    val cookiesFlow: StateFlow<List<ScopedCookie>> = _cookiesFlow.asStateFlow()

    private fun publishFlow() {
        _cookiesFlow.value = cookies.values.sortedBy { it.domain + "|" + it.name }
    }

    fun add(cookie: ScopedCookie) {
        putInternal(cookie)
        publishFlow()
    }

    fun addAll(newCookies: Collection<ScopedCookie>) {
        newCookies.forEach(::putInternal)
        publishFlow()
    }

    fun replaceAll(newCookies: Collection<ScopedCookie>) {
        cookies.clear()
        newCookies.forEach(::putInternal)
        publishFlow()
    }

    private fun putInternal(cookie: ScopedCookie) {
        val canonicalDomain = canonicalizeDomain(cookie.domain)
        val canonicalPath = canonicalizePath(cookie.path)
        val normalized = cookie.copy(domain = canonicalDomain, path = canonicalPath)
        val key = "${normalized.domain}|${normalized.path}|${normalized.name}"
        cookies[key] = normalized
    }

    fun getAllCookies(): List<ScopedCookie> = cookies.values.toList()

    fun getCookiesForDomain(domain: String): List<ScopedCookie> {
        val canonical = canonicalizeDomain(domain)
        return cookies.values.filter { matchesDomain(canonical, it.domain) }
    }

    fun getCookiesForRequest(uri: URI, currentTimeMillis: Long = System.currentTimeMillis()): List<ScopedCookie> {
        val host = uri.host?.lowercase(Locale.ROOT) ?: return emptyList()
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: "http"
        val path = if (uri.path.isNullOrEmpty()) "/" else uri.path

        val matching = mutableListOf<ScopedCookie>()
        val expiredKeys = mutableListOf<String>()

        for ((key, cookie) in cookies) {
            if (cookie.isExpired(currentTimeMillis)) {
                expiredKeys.add(key)
                continue
            }
            if (cookie.isSecure && scheme != "https") continue
            if (!matchesDomain(host, cookie.domain)) continue
            if (!matchesPath(path, cookie.path)) continue
            matching.add(cookie)
        }

        if (expiredKeys.isNotEmpty()) {
            expiredKeys.forEach { cookies.remove(it) }
            publishFlow()
        }
        matching.sortByDescending { it.path.length }
        return matching
    }

    fun getCookieHeaderValue(uri: URI, currentTimeMillis: Long = System.currentTimeMillis()): String? {
        val matched = getCookiesForRequest(uri, currentTimeMillis)
        return if (matched.isEmpty()) null else matched.joinToString("; ") { it.toHeaderString() }
    }

    fun removeForDomain(domain: String) {
        val canonical = canonicalizeDomain(domain)
        var removed = false
        cookies.keys.filter { cookies[it]?.domain.equals(canonical, ignoreCase = true) }
            .forEach {
                cookies.remove(it)
                removed = true
            }
        if (removed) publishFlow()
    }

    fun clearAll() {
        cookies.clear()
        publishFlow()
    }

    fun size(): Int = cookies.size

    fun toJson(): String {
        val arr = JSONArray()
        for (c in cookies.values) {
            arr.put(
                JSONObject().apply {
                    put("name", c.name)
                    put("value", c.value)
                    put("domain", c.domain)
                    put("path", c.path)
                    if (c.expiresAt != null) put("expiresAt", c.expiresAt)
                    put("isSecure", c.isSecure)
                    put("isHttpOnly", c.isHttpOnly)
                }
            )
        }
        return arr.toString()
    }

    fun loadFromJson(rawJson: String) {
        val parsed = runCatching { JSONArray(rawJson) }.getOrNull() ?: return
        val loaded = ArrayList<ScopedCookie>(parsed.length())
        for (i in 0 until parsed.length()) {
            val obj = parsed.optJSONObject(i) ?: continue
            val name = obj.optString("name", "")
            val domain = obj.optString("domain", "")
            if (name.isBlank() || domain.isBlank()) continue
            loaded.add(
                ScopedCookie(
                    name = name,
                    value = obj.optString("value", ""),
                    domain = domain,
                    path = obj.optString("path", "/"),
                    expiresAt = if (obj.has("expiresAt")) obj.optLong("expiresAt") else null,
                    isSecure = obj.optBoolean("isSecure", false),
                    isHttpOnly = obj.optBoolean("isHttpOnly", false)
                )
            )
        }
        replaceAll(loaded)
    }

    private fun canonicalizeDomain(raw: String): String =
        raw.trim().trimStart('.').lowercase(Locale.ROOT)

    private fun canonicalizePath(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.isEmpty() || !trimmed.startsWith("/")) "/$trimmed" else trimmed
    }

    private fun matchesDomain(host: String, cookieDomain: String): Boolean {
        if (host == cookieDomain) return true
        if (ipv4Pattern.matcher(host).matches() || ipv4Pattern.matcher(cookieDomain).matches()) return false
        return host.endsWith(".$cookieDomain")
    }

    private fun matchesPath(requestPath: String, cookiePath: String): Boolean {
        if (requestPath == cookiePath) return true
        if (requestPath.startsWith(cookiePath)) {
            return cookiePath.endsWith("/") || requestPath[cookiePath.length] == '/'
        }
        return false
    }
}
