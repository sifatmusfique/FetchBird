package org.fetchbird.android.network

import androidx.compose.runtime.Immutable
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URLEncoder
import java.util.Base64

@Immutable
data class ProxyConfig(
    val enabled: Boolean = false,
    val type: String = TYPE_HTTP,
    val host: String = "",
    val port: Int = 8080,
    val username: String = "",
    val password: String = ""
) {
    companion object {
        const val TYPE_HTTP = "HTTP"
        const val TYPE_SOCKS5 = "SOCKS5"
    }

    val normalizedType: String
        get() = if (type.equals(TYPE_SOCKS5, ignoreCase = true) || type.equals("SOCKS", ignoreCase = true)) {
            TYPE_SOCKS5
        } else {
            TYPE_HTTP
        }

    val isActive: Boolean
        get() = enabled && host.trim().isNotEmpty() && port in 1..65535

    fun toJavaProxy(): Proxy {
        if (!isActive) return Proxy.NO_PROXY
        val proxyType = if (normalizedType == TYPE_SOCKS5) Proxy.Type.SOCKS else Proxy.Type.HTTP
        return Proxy(proxyType, InetSocketAddress.createUnresolved(host.trim(), port))
    }

    fun toProxyUrl(): String? {
        if (!isActive) return null
        val scheme = if (normalizedType == TYPE_SOCKS5) "socks5" else "http"
        val cleanHost = host.trim().let { h ->
            if (h.contains(':') && !h.startsWith("[")) "[$h]" else h
        }
        val cleanUser = username.trim()
        val authPart = if (cleanUser.isNotEmpty()) {
            val encUser = URLEncoder.encode(cleanUser, "UTF-8").replace("+", "%20")
            if (password.isNotEmpty()) {
                val encPass = URLEncoder.encode(password, "UTF-8").replace("+", "%20")
                "$encUser:$encPass@"
            } else {
                "$encUser@"
            }
        } else {
            ""
        }
        return "$scheme://$authPart$cleanHost:$port"
    }

    fun toBasicProxyAuthHeader(): String? {
        if (!isActive || normalizedType != TYPE_HTTP) return null
        val cleanUser = username.trim()
        if (cleanUser.isEmpty() && password.isEmpty()) return null
        val raw = "$cleanUser:$password".toByteArray(Charsets.UTF_8)
        return "Basic ${Base64.getEncoder().encodeToString(raw)}"
    }

    fun summaryLabel(): String {
        if (!isActive) return "Off"
        return "$normalizedType · ${host.trim()}:$port"
    }
}
