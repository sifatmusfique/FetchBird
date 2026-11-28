package org.fetchbird.android.core.security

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

    fun add(cookie: ScopedCookie) {
        val canonicalDomain = canonicalizeDomain(cookie.domain)
        val canonicalPath = canonicalizePath(cookie.path)
        val normalized = cookie.copy(domain = canonicalDomain, path = canonicalPath)
        val key = "${normalized.domain}|${normalized.path}|${normalized.name}"
        cookies[key] = normalized
    }

    fun addAll(newCookies: Collection<ScopedCookie>) {
        newCookies.forEach(::add)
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

        expiredKeys.forEach { cookies.remove(it) }
        matching.sortByDescending { it.path.length }
        return matching
    }

    fun getCookieHeaderValue(uri: URI, currentTimeMillis: Long = System.currentTimeMillis()): String? {
        val matched = getCookiesForRequest(uri, currentTimeMillis)
        return if (matched.isEmpty()) null else matched.joinToString("; ") { it.toHeaderString() }
    }

    fun removeForDomain(domain: String) {
        val canonical = canonicalizeDomain(domain)
        cookies.keys.filter { cookies[it]?.domain.equals(canonical, ignoreCase = true) }
            .forEach { cookies.remove(it) }
    }

    fun clearAll() {
        cookies.clear()
    }

    fun size(): Int = cookies.size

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
