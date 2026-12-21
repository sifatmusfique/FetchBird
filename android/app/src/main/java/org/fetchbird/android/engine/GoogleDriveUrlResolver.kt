package org.fetchbird.android.engine

import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

internal object GoogleDriveUrlResolver {

    private val driveFileIdPattern = Regex("^[A-Za-z0-9_-]{10,}$")
    private val filePathIdRegex = Regex("""/file/d/([A-Za-z0-9_-]{10,})(?:[/?#]|$)""")
    private val safePreservedParams = listOf("resourcekey", "authuser", "uuid", "at")
    private val excludedEditorPrefixes = listOf(
        "/document/",
        "/spreadsheets/",
        "/presentation/",
        "/forms/"
    )

    private val downloadFormByIdRegex = Regex(
        """<form\b[^>]*\bid\s*=\s*["']download-form["'][^>]*>(.*?)</form>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val downloadFormByActionRegex = Regex(
        """<form\b[^>]*\baction\s*=\s*["'][^"']*drive\.usercontent\.google\.com/download[^"']*["'][^>]*>(.*?)</form>""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
    )
    private val formOpenTagRegex = Regex("""<form\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val inputTagRegex = Regex("""<input\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val attrRegex = Regex(
        """([A-Za-z_:][-A-Za-z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))"""
    )
    private val confirmHrefRegex = Regex(
        """href\s*=\s*["']([^"']*confirm=[^"']+)["']""",
        RegexOption.IGNORE_CASE
    )
    private val confirmTokenRegex = Regex("""confirm=([0-9A-Za-z_-]+)""", RegexOption.IGNORE_CASE)
    private val htmlEntityRegex = Regex("""&(amp|quot|apos|lt|gt|#39);""", RegexOption.IGNORE_CASE)

    fun isGoogleDriveUrl(rawUrl: String): Boolean {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        val path = uri.rawPath?.lowercase(Locale.ROOT).orEmpty()
        if (excludedEditorPrefixes.any { path.startsWith(it) || path.contains(it) }) {
            return false
        }
        val queryParams = parseQueryParams(uri.rawQuery)
        return when (host) {
            "drive.usercontent.google.com" ->
                path == "/download" || path.startsWith("/download/") || queryParams.containsKey("id")
            "drive.google.com", "docs.google.com" ->
                path == "/uc" ||
                    path.startsWith("/uc/") ||
                    path == "/open" ||
                    path.startsWith("/open/") ||
                    filePathIdRegex.containsMatchIn(uri.rawPath.orEmpty())
            else -> false
        }
    }

    fun extractFileId(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val pathMatch = filePathIdRegex.find(uri.rawPath.orEmpty())?.groupValues?.getOrNull(1)
        if (!pathMatch.isNullOrBlank() && driveFileIdPattern.matches(pathMatch)) {
            return pathMatch
        }
        val idParam = parseQueryParams(uri.rawQuery)["id"]?.trim()
        if (!idParam.isNullOrBlank() && driveFileIdPattern.matches(idParam)) {
            return idParam
        }
        return null
    }

    fun buildDirectDownloadUrl(rawUrl: String): String? {
        if (!isGoogleDriveUrl(rawUrl)) return null
        val fileId = extractFileId(rawUrl) ?: return null
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
        val existingParams = parseQueryParams(uri.rawQuery)
        val params = LinkedHashMap<String, String>()
        params["id"] = fileId
        params["export"] = "download"
        params["confirm"] = "t"
        for (key in safePreservedParams) {
            val value = existingParams[key]?.takeIf { it.isNotBlank() } ?: continue
            params[key] = value
        }
        return buildUrlWithQuery("https://drive.usercontent.google.com/download", params)
    }

    fun extractConfirmDownloadUrl(html: String, baseUrl: String): String? {
        if (html.isBlank()) return null
        val formMatch = downloadFormByIdRegex.find(html) ?: downloadFormByActionRegex.find(html)
        if (formMatch != null) {
            val fullForm = formMatch.value
            val formBody = formMatch.groupValues.getOrNull(1).orEmpty()
            val openTag = formOpenTagRegex.find(fullForm)?.value.orEmpty()
            val formAttrs = parseHtmlAttributes(openTag)
            val rawAction = formAttrs["action"]?.takeIf { it.isNotBlank() }
                ?.let(::unescapeHtml)
                ?: "https://drive.usercontent.google.com/download"
            val resolvedAction = runCatching { URI(baseUrl).resolve(rawAction) }.getOrNull()
                ?: runCatching { URI(rawAction) }.getOrNull()
            if (resolvedAction != null) {
                val actionBase = stripQueryAndFragment(resolvedAction)
                val params = LinkedHashMap<String, String>()
                params.putAll(parseQueryParams(resolvedAction.rawQuery))
                for (inputMatch in inputTagRegex.findAll(formBody)) {
                    val attrs = parseHtmlAttributes(inputMatch.value)
                    val inputType = attrs["type"]?.lowercase(Locale.ROOT)
                    if (inputType == "submit" || inputType == "button" || inputType == "image" || inputType == "reset") continue
                    val inputName = attrs["name"]?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val inputValue = attrs["value"]?.let(::unescapeHtml).orEmpty()
                    params[inputName] = inputValue
                }
                if (params.containsKey("id") && params["confirm"].isNullOrBlank()) {
                    params["confirm"] = "t"
                }
                if (params.isNotEmpty()) {
                    return buildUrlWithQuery(actionBase, params)
                }
                return actionBase
            }
        }

        val hrefMatch = confirmHrefRegex.find(html)?.groupValues?.getOrNull(1)?.let(::unescapeHtml)
        if (!hrefMatch.isNullOrBlank()) {
            val resolvedHref = runCatching { URI(baseUrl).resolve(hrefMatch).toString() }.getOrNull()
            if (!resolvedHref.isNullOrBlank()) {
                return resolvedHref
            }
        }

        val confirmToken = confirmTokenRegex.find(html)?.groupValues?.getOrNull(1)?.trim()
        val fileId = extractFileId(baseUrl)
        if (!confirmToken.isNullOrBlank() && !fileId.isNullOrBlank()) {
            val params = LinkedHashMap<String, String>()
            params["id"] = fileId
            params["export"] = "download"
            params["confirm"] = confirmToken
            return buildUrlWithQuery("https://drive.usercontent.google.com/download", params)
        }

        return null
    }

    fun parseSetCookiePairs(setCookieHeaders: List<String>?): Map<String, String> {
        if (setCookieHeaders.isNullOrEmpty()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (header in setCookieHeaders) {
            val firstPart = header.substringBefore(';').trim()
            val eqIdx = firstPart.indexOf('=')
            if (eqIdx <= 0) continue
            val name = firstPart.substring(0, eqIdx).trim()
            val value = firstPart.substring(eqIdx + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty()) {
                out[name] = value
            }
        }
        return out
    }

    private fun parseHtmlAttributes(tag: String): Map<String, String> {
        val attrs = LinkedHashMap<String, String>()
        for (m in attrRegex.findAll(tag)) {
            val key = m.groupValues[1].lowercase(Locale.ROOT)
            val value = when {
                m.groups[2] != null -> m.groupValues[2]
                m.groups[3] != null -> m.groupValues[3]
                else -> m.groupValues[4]
            }
            attrs[key] = value
        }
        return attrs
    }

    private fun parseQueryParams(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isBlank()) continue
            val eqIdx = pair.indexOf('=')
            val rawKey = if (eqIdx >= 0) pair.substring(0, eqIdx) else pair
            val rawVal = if (eqIdx >= 0) pair.substring(eqIdx + 1) else ""
            val key = decodeParam(rawKey).lowercase(Locale.ROOT)
            if (key.isNotEmpty()) {
                out[key] = decodeParam(rawVal)
            }
        }
        return out
    }

    private fun decodeParam(raw: String): String =
        runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)

    private fun buildUrlWithQuery(base: String, params: Map<String, String>): String {
        if (params.isEmpty()) return base
        val query = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        return "$base?$query"
    }

    private fun stripQueryAndFragment(uri: URI): String {
        val scheme = uri.scheme ?: "https"
        val authority = uri.rawAuthority.orEmpty()
        val path = uri.rawPath.orEmpty().ifEmpty { "/" }
        return "$scheme://$authority$path"
    }

    private fun unescapeHtml(raw: String): String =
        htmlEntityRegex.replace(raw) { match ->
            when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "amp" -> "&"
                "quot" -> "\""
                "apos", "#39" -> "'"
                "lt" -> "<"
                "gt" -> ">"
                else -> match.value
            }
        }
}
