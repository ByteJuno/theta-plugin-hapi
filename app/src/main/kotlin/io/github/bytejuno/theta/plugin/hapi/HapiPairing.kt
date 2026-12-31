package io.github.bytejuno.theta.plugin.hapi

import java.net.URI
import java.net.URLDecoder

internal class HapiPairing(val url: String, val token: String)

/** Both QR formats printed by HAPI Hub. Only the explicit hub is a connection target. */
internal fun parseHapiPairing(input: String): HapiPairing? = runCatching {
    val value = input.trim()
    require(value.length in 1..8192)
    val uri = URI(value)
    require(uri.rawUserInfo == null && uri.port == -1 && uri.rawPath.orEmpty() in listOf("", "/"))
    val (params, key) = when {
        uri.scheme == "hapicompanion" && uri.host == "bind" && uri.rawFragment == null ->
            uri.rawQuery to "code"
        uri.scheme == "https" && uri.host == "app.hapi.run" && uri.rawQuery == null ->
            uri.rawFragment to "token"
        else -> return null
    }
    val values = mutableMapOf<String, String>()
    for (entry in requireNotNull(params).split('&')) {
        val name = entry.substringBefore('=')
        require(name !in values && '=' in entry)
        values[name] = URLDecoder.decode(entry.substringAfter('='), "UTF-8")
    }
    val hub = values.getValue("hub")
    val target = URI(hub)
    require(target.scheme in listOf("http", "https") && target.port != 0 && target.port <= 65535)
    val token = values.getValue(key)
    require(token.isNotBlank() && token.none { it.isISOControl() || it.isWhitespace() })
    HapiPairing(HapiUrlPolicy.normalize(hub), token)
}.getOrNull()
