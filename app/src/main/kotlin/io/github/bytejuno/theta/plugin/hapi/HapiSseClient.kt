package io.github.bytejuno.theta.plugin.hapi

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import kotlin.random.Random

internal sealed interface HapiSseEvent {
    data class Connected(val subscriptionId: String, val resume: String) : HapiSseEvent
    data class SessionUpdated(val sessionId: String, val patch: JsonObject) : HapiSseEvent
    data class SessionAdded(val session: HapiSession) : HapiSseEvent
    data class SessionRemoved(val sessionId: String) : HapiSseEvent
    data class MessageReceived(val sessionId: String, val messages: List<HapiMessage>) : HapiSseEvent
    data class MessagesConsumed(val sessionId: String, val localIds: List<String>) : HapiSseEvent
    data class MessageCancelled(val sessionId: String, val localId: String) : HapiSseEvent
    data class MessagesInvalidated(val sessionId: String) : HapiSseEvent
    data class Toast(val title: String, val body: String, val sessionId: String?) : HapiSseEvent
    data object Heartbeat : HapiSseEvent
    data class Disconnected(val reason: String) : HapiSseEvent
}

/**
 * Stateful, unit-testable SSE frame parser honoring sticky `Last-Event-ID` semantics:
 * frames without an `id:` field (such as `connection-changed`, `heartbeat`, `toast`)
 * must never clear or overwrite the previously recorded event cursor.
 */
internal class HapiSseParser {
    @Volatile
    var lastEventId: String? = null
        private set

    private var currentId: String? = null
    private val dataLines = mutableListOf<String>()

    fun feedLine(rawLine: String): HapiSseEvent? {
        val line = rawLine.removeSuffix("\r")
        if (line.isEmpty()) {
            val event = flush()
            return event
        }
        if (line.startsWith(":")) return null
        val colon = line.indexOf(':')
        val field = if (colon >= 0) line.substring(0, colon) else line
        val rawValue = if (colon >= 0) line.substring(colon + 1) else ""
        val value = if (rawValue.startsWith(" ")) rawValue.substring(1) else rawValue
        when (field) {
            "id" -> if (value.isNotEmpty()) currentId = value
            "data" -> dataLines += value
        }
        return null
    }

    private fun flush(): HapiSseEvent? {
        val payload = if (dataLines.isEmpty()) "" else dataLines.joinToString("\n")
        val frameId = currentId
        currentId = null
        dataLines.clear()
        if (frameId != null && frameId.isNotEmpty()) {
            lastEventId = frameId
        }
        if (payload.isBlank()) return null
        return parseSyncEventJson(payload)
    }

    fun parseSyncEventJson(rawJson: String): HapiSseEvent? {
        val obj = runCatching { HapiJsonParser.json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull()
            ?: return null
        val type = with(HapiJsonParser) { obj.str("type") } ?: return null
        val data = obj["data"] as? JsonObject
        val sessionId = with(HapiJsonParser) { obj.str("sessionId") ?: data?.str("sessionId") }
        return with(HapiJsonParser) {
            when (type) {
                "connection-changed" -> {
                    val subId = data?.str("subscriptionId").orEmpty()
                    val resume = data?.str("resume") ?: "ok"
                    HapiSseEvent.Connected(subId, resume)
                }
                "heartbeat" -> HapiSseEvent.Heartbeat
                "toast" -> HapiSseEvent.Toast(
                    title = data?.str("title").orEmpty(),
                    body = data?.str("body") ?: data?.str("message").orEmpty(),
                    sessionId = data?.str("sessionId") ?: sessionId,
                )
                "session-updated" -> {
                    val sid = sessionId ?: return null
                    val patch = data ?: obj
                    HapiSseEvent.SessionUpdated(sid, patch)
                }
                "session-added" -> {
                    val s = (data ?: obj).let { HapiJsonParser.parseSingleSession(it) } ?: return null
                    HapiSseEvent.SessionAdded(s)
                }
                "session-removed", "session-ended" -> {
                    val sid = sessionId ?: return null
                    HapiSseEvent.SessionRemoved(sid)
                }
                "message-received" -> {
                    val sid = sessionId ?: return null
                    val msgObj = (obj["message"] as? JsonObject)
                        ?: (data?.get("message") as? JsonObject)
                        ?: data
                        ?: return null
                    val parsed = HapiJsonParser.parseSingleMessage(msgObj)
                    if (parsed.isEmpty()) null else HapiSseEvent.MessageReceived(sid, parsed)
                }
                "messages-consumed" -> {
                    val sid = sessionId ?: return null
                    val ids = ((data?.get("localIds") ?: obj["localIds"]) as? JsonArray)
                        ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                        .orEmpty()
                    HapiSseEvent.MessagesConsumed(sid, ids)
                }
                "message-cancelled" -> {
                    val sid = sessionId ?: return null
                    val lid = data?.str("localId") ?: obj.str("localId") ?: return null
                    HapiSseEvent.MessageCancelled(sid, lid)
                }
                "messages-invalidated" -> {
                    val sid = sessionId ?: return null
                    HapiSseEvent.MessagesInvalidated(sid)
                }
                else -> null
            }
        }
    }
}

internal class HapiSseClient(
    private val client: HapiClient,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 65_000,
) {
    fun streamSession(sessionId: String): Flow<HapiSseEvent> = flow {
        val parser = HapiSseParser()
        var attempt = 0
        var activeSubId: String? = null
        var authRefreshed = false

        try {
            while (currentCoroutineContext().isActive) {
                var conn: HttpURLConnection? = null
                try {
                    val (baseUrl, jwt) = if (authRefreshed) {
                        authRefreshed = false
                        client.refreshAuth()
                    } else {
                        client.resolveAuth()
                    }
                    val encodedId = URLEncoder.encode(sessionId.trim(), StandardCharsets.UTF_8.name())
                        .replace("+", "%20")
                    val url = URL("$baseUrl/api/events?sessionId=$encodedId&visibility=visible")
                    conn = (url.openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = connectTimeoutMs
                        readTimeout = readTimeoutMs
                        instanceFollowRedirects = false
                        setRequestProperty("Authorization", "Bearer $jwt")
                        setRequestProperty("Accept", "text/event-stream")
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("Cache-Control", "no-cache")
                        parser.lastEventId?.let { setRequestProperty("Last-Event-ID", it) }
                    }

                    val code = conn.responseCode
                    if (code == 401 && !authRefreshed) {
                        authRefreshed = true
                        conn.disconnect()
                        continue
                    }
                    if (code !in 200..299) {
                        emit(HapiSseEvent.Disconnected("HTTP $code"))
                        conn.disconnect()
                        attempt++
                        delay(backoffDelayMs(attempt))
                        continue
                    }

                    BufferedReader(InputStreamReader(conn.inputStream, StandardCharsets.UTF_8)).use { reader ->
                        while (currentCoroutineContext().isActive) {
                            val line = reader.readLine() ?: break
                            val event = parser.feedLine(line) ?: continue
                            if (event is HapiSseEvent.Connected) {
                                attempt = 0
                                if (event.subscriptionId.isNotBlank()) {
                                    activeSubId = event.subscriptionId
                                }
                            }
                            emit(event)
                        }
                    }
                    emit(HapiSseEvent.Disconnected("EOF"))
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Exception) {
                    emit(HapiSseEvent.Disconnected(e.message ?: e.javaClass.simpleName))
                } finally {
                    runCatching { conn?.disconnect() }
                }

                if (!currentCoroutineContext().isActive) break
                attempt++
                delay(backoffDelayMs(attempt))
            }
        } finally {
            activeSubId?.let { subId ->
                runCatching { client.reportVisibility(subId, visible = false) }
            }
        }
    }.flowOn(Dispatchers.IO)

    companion object {
        internal fun backoffDelayMs(attempt: Int): Long {
            if (attempt <= 1) return Random.nextLong(0L, 450L)
            val exp = minOf(attempt - 2, 5)
            val base = minOf(30_000L, 1_000L shl exp)
            val cap = if (attempt > 8) 60_000L else base
            return cap + Random.nextLong(0L, 500L)
        }
    }
}
