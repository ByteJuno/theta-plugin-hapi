package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.PluginPrefs
import io.github.bytejuno.thetacore.sdk.PluginSecrets
import java.net.InetAddress
import java.net.URI
import java.util.Locale

internal data class HapiSettings(
    val serverUrl: String = "",
    val autoLogin: Boolean = false,
    val defaultDirectory: String = "",
    val hasAccessToken: Boolean = false,
    val sessionDisplayLimit: Int = HapiConfigStore.DEFAULT_SESSION_DISPLAY_LIMIT,
)

internal object HapiUrlPolicy {
    private const val SCHEME_HTTPS = "https"
    private const val SCHEME_HTTP = "http"
    private const val SCHEME_SEP = "://"

    /**
     * Normalize and validate a user-configured HAPI server URL.
     * HTTPS is accepted for any valid host; cleartext HTTP is restricted strictly to
     * loopback, RFC 1918 LAN, link-local, Tailscale CGNAT (100.64.0.0/10), and IPv6 ULA.
     */
    fun normalize(rawInput: String): String {
        val trimmed = rawInput.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "HAPI server URL is not configured." }

        val candidate = if (trimmed.contains(SCHEME_SEP)) {
            trimmed
        } else {
            val bareHost = extractBareHost(trimmed)
            val defaultScheme = if (isPrivateOrLocalHost(bareHost)) SCHEME_HTTP else SCHEME_HTTPS
            "$defaultScheme$SCHEME_SEP$trimmed"
        }

        val uri = try {
            URI(candidate)
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid HAPI server URL: ${error.message}")
        }

        val scheme = uri.scheme?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("HAPI server URL must include a valid host.")
        require(scheme == SCHEME_HTTPS || scheme == SCHEME_HTTP) {
            "Unsupported URL scheme '$scheme'. Only HTTPS (or local/Tailscale HTTP) is allowed."
        }
        require(uri.userInfo == null) { "URL must not contain embedded user credentials." }
        require(uri.query == null && uri.fragment == null) {
            "HAPI server base URL must not include query parameters or fragments."
        }

        val host = uri.host?.trim()?.lowercase(Locale.ROOT)
            ?: throw IllegalArgumentException("HAPI server URL has no valid host.")
        if (scheme == SCHEME_HTTP) {
            require(isPrivateOrLocalHost(host)) {
                "Cleartext HTTP is only allowed for localhost, LAN, or Tailscale addresses. Use HTTPS for public hosts."
            }
        }

        val normalizedPath = uri.rawPath.orEmpty().trimEnd('/')
        val portSegment = if (uri.port > 0) ":${uri.port}" else ""
        val hostSegment = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        return "$scheme$SCHEME_SEP$hostSegment$portSegment$normalizedPath"
    }

    internal fun isPrivateOrLocalHost(rawHost: String): Boolean {
        val host = rawHost.trim().lowercase(Locale.ROOT).removePrefix("[").removeSuffix("]")
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".local") || host.endsWith(".ts.net")) return true
        val bytes = parseLiteralIp(host) ?: return false
        return when (bytes.size) {
            4 -> isPrivateOrLocalIpv4(bytes)
            16 -> isPrivateOrLocalIpv6(bytes)
            else -> false
        }
    }

    private fun extractBareHost(authorityAndPath: String): String {
        val authority = authorityAndPath.substringBefore('/')
        if (authority.startsWith("[")) {
            return authority.substringAfter('[').substringBefore(']')
        }
        return authority.substringBefore(':')
    }

    private fun parseLiteralIp(host: String): ByteArray? {
        if (host.all { it.isDigit() || it == '.' }) {
            val parts = host.split('.')
            if (parts.size != 4) return null
            val out = ByteArray(4)
            for (i in 0 until 4) {
                val value = parts[i].toIntOrNull() ?: return null
                if (value !in 0..255) return null
                out[i] = value.toByte()
            }
            return out
        }
        if (host.contains(':')) {
            return runCatching { InetAddress.getByName(host).address }.getOrNull()
        }
        return null
    }

    private fun isPrivateOrLocalIpv4(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return when {
            b0 == 127 -> true // 127.0.0.0/8 loopback
            b0 == 10 -> true // 10.0.0.0/8 RFC 1918
            b0 == 172 && b1 in 16..31 -> true // 172.16.0.0/12 RFC 1918
            b0 == 192 && b1 == 168 -> true // 192.168.0.0/16 RFC 1918
            b0 == 169 && b1 == 254 -> true // 169.254.0.0/16 link-local
            b0 == 100 && b1 in 64..127 -> true // 100.64.0.0/10 Tailscale CGNAT
            else -> false
        }
    }

    private fun isPrivateOrLocalIpv6(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        val isLoopback = (0 until 15).all { b[it] == 0.toByte() } && b[15] == 1.toByte()
        val isUla = (b0 and 0xFE) == 0xFC // fc00::/7 (includes Tailscale fd7a::/48)
        val isLinkLocal = b0 == 0xFE && (b1 and 0xC0) == 0x80 // fe80::/10
        return isLoopback || isUla || isLinkLocal
    }
}

internal class HapiConfigStore(
    private val prefs: PluginPrefs,
    private val secrets: PluginSecrets,
    private val onChanged: () -> Unit = {},
) {
    fun load(): HapiSettings = HapiSettings(
        serverUrl = prefs.get(KEY_SERVER_URL).orEmpty(),
        autoLogin = prefs.get(KEY_AUTO_LOGIN) == "true",
        defaultDirectory = prefs.get(KEY_DEFAULT_DIR).orEmpty(),
        hasAccessToken = !secrets.get(KEY_ACCESS_TOKEN).isNullOrBlank(),
        sessionDisplayLimit = sessionDisplayLimit(),
    )

    fun accessToken(): String? = secrets.get(KEY_ACCESS_TOKEN)?.trim()?.takeIf { it.isNotEmpty() }

    fun preferWebView(): Boolean = prefs.get(KEY_PREFER_WEB) == "true"

    fun setPreferWebView(value: Boolean) {
        prefs.put(KEY_PREFER_WEB, if (value) "true" else "false")
    }

    fun sessionDisplayLimit(): Int =
        prefs.get(KEY_SESSION_DISPLAY_LIMIT)?.toIntOrNull()?.let(::clampSessionDisplayLimit)
            ?: DEFAULT_SESSION_DISPLAY_LIMIT

    fun setSessionDisplayLimit(limit: Int): Int {
        val clamped = clampSessionDisplayLimit(limit)
        prefs.put(KEY_SESSION_DISPLAY_LIMIT, clamped.toString())
        return clamped
    }

    @Synchronized
    fun save(
        serverUrl: String,
        autoLogin: Boolean,
        defaultDirectory: String,
        newAccessToken: String?,
        clearAccessToken: Boolean = false,
        sessionDisplayLimit: Int? = null,
    ): HapiSettings {
        val normalizedUrl = if (serverUrl.isBlank()) "" else HapiUrlPolicy.normalize(serverUrl)
        val changedServer = normalizedUrl != prefs.get(KEY_SERVER_URL).orEmpty()
        if (changedServer && newAccessToken.isNullOrBlank() && !clearAccessToken && accessToken() != null) {
            require(autoLogin || normalizedUrl.isEmpty()) { "Enter a new Access Token for the new HAPI server." }
            secrets.remove(KEY_ACCESS_TOKEN)
        }
        prefs.put(KEY_SERVER_URL, normalizedUrl.ifEmpty { null })
        prefs.put(KEY_AUTO_LOGIN, if (autoLogin) "true" else "false")
        prefs.put(KEY_DEFAULT_DIR, defaultDirectory.trim().ifEmpty { null })
        if (sessionDisplayLimit != null) {
            prefs.put(KEY_SESSION_DISPLAY_LIMIT, clampSessionDisplayLimit(sessionDisplayLimit).toString())
        }
        when {
            clearAccessToken -> secrets.remove(KEY_ACCESS_TOKEN)
            !newAccessToken.isNullOrBlank() -> secrets.put(KEY_ACCESS_TOKEN, newAccessToken.trim())
        }
        onChanged()
        return load()
    }

    companion object {
        const val KEY_SERVER_URL = "server_url"
        const val KEY_AUTO_LOGIN = "auto_login"
        const val KEY_DEFAULT_DIR = "default_directory"
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_PREFER_WEB = "prefer_web_view"
        const val KEY_SESSION_DISPLAY_LIMIT = "session_display_limit"
        const val MIN_SESSION_DISPLAY_LIMIT = 1
        const val MAX_SESSION_DISPLAY_LIMIT = 200
        const val DEFAULT_SESSION_DISPLAY_LIMIT = 25

        fun clampSessionDisplayLimit(value: Int): Int =
            value.coerceIn(MIN_SESSION_DISPLAY_LIMIT, MAX_SESSION_DISPLAY_LIMIT)
    }
}
