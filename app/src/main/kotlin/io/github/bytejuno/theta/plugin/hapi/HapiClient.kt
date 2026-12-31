package io.github.bytejuno.theta.plugin.hapi

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import java.util.UUID

internal class HapiApiException(
    val statusCode: Int?,
    override val message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

internal class HapiClient(
    private val configStore: HapiConfigStore,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 30_000,
) {
    private class Auth(val url: String, val jwt: String)
    @Volatile private var cachedAuth: Auth? = null

    private val nativeDrafts = java.util.concurrent.ConcurrentHashMap<String, HapiNativeDraft>()
    internal fun draftFor(id: String) = nativeDrafts.computeIfAbsent(id) { HapiNativeDraft() }

    fun clearAuthCache(resetDrafts: Boolean = true) {
        if (resetDrafts) nativeDrafts.clear()
        cachedAuth = null
    }

    internal suspend fun resolveAuth(): Pair<String, String> = withContext(Dispatchers.IO) {
        val baseUrl = requireBaseUrl()
        baseUrl to ensureJwt(baseUrl, forceRefresh = false)
    }

    internal suspend fun refreshAuth(): Pair<String, String> = withContext(Dispatchers.IO) {
        val baseUrl = requireBaseUrl()
        baseUrl to ensureJwt(baseUrl, forceRefresh = true)
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        val baseUrl = requireBaseUrl()
        val response = rawRequest("GET", "$baseUrl/health", body = null, bearerToken = null, extraHeaders = emptyMap())
        response.code in 200..299
    }

    suspend fun testConnection(refreshAuth: Boolean = true): HapiOverview = withContext(Dispatchers.IO) {
        val baseUrl = requireBaseUrl()
        val healthResp = runCatching {
            rawRequest("GET", "$baseUrl/health", null, null, emptyMap())
        }.getOrNull()
        val healthy = healthResp != null && healthResp.code in 200..299
        val healthJson = healthResp?.body?.let(::parseJsonObjectOrNull)
        val hubVersion = healthJson?.let { with(HapiJsonParser) { it.str("version") } }.orEmpty()
        val protocolVersion = healthJson?.let { with(HapiJsonParser) { it.int("protocolVersion") } }
        if (refreshAuth) clearAuthCache(resetDrafts = false)
        val machines = listMachines()
        val sessions = listSessions(activeOnly = false, limit = 50)
        HapiOverview(
            serverUrl = baseUrl,
            healthy = healthy,
            machines = machines,
            sessions = sessions,
            hubVersion = hubVersion,
            protocolVersion = protocolVersion,
        )
    }

    suspend fun reportVisibility(subscriptionId: String, visible: Boolean) = withContext(Dispatchers.IO) {
        if (subscriptionId.isBlank()) return@withContext
        val payload = buildJsonObject {
            put("subscriptionId", subscriptionId)
            put("visibility", if (visible) "visible" else "hidden")
        }
        runCatching { authedJson("POST", "/api/visibility", payload) }
    }

    suspend fun listMachines(): List<HapiMachine> = withContext(Dispatchers.IO) {
        val obj = authedJson("GET", "/api/machines")
        HapiJsonParser.parseMachines(obj)
    }

    suspend fun getAgentAvailability(machineId: String): List<HapiAgentAvailability> = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(machineId)
        val obj = authedJson("GET", "/api/machines/$encoded/agent-availability")
        HapiJsonParser.parseAgentAvailability(obj)
    }

    suspend fun listMachineDirectory(machineId: String, path: String, includeHidden: Boolean = false): List<HapiDirectoryEntry> =
        withContext(Dispatchers.IO) {
            val encoded = encodeSegment(machineId)
            val payload = buildJsonObject {
                put("path", path)
                put("includeHidden", includeHidden)
            }
            val obj = authedJson("POST", "/api/machines/$encoded/list-directory", payload)
            HapiJsonParser.parseDirectoryEntries(obj)
        }

    suspend fun listSessions(activeOnly: Boolean = false, limit: Int = 50): List<HapiSession> = withContext(Dispatchers.IO) {
        val bounded = limit.coerceIn(1, 500)
        val obj = authedJson("GET", "/api/sessions?limit=$bounded")
        val all = HapiJsonParser.sortSessionsOfficial(HapiJsonParser.parseSessions(obj))
        val filtered = if (activeOnly) all.filter { it.active } else all
        filtered.take(limit.coerceIn(1, 500))
    }

    suspend fun getSession(sessionId: String): HapiSession = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(sessionId)
        val obj = authedJson("GET", "/api/sessions/$encoded")
        HapiJsonParser.parseSingleSession(obj)?.takeIf { it.id == sessionId }
            ?: throw HapiApiException(null, "Unexpected session response from HAPI.")
    }

    suspend fun listMessages(
        sessionId: String,
        limit: Int = 20,
        maxCharsPerMessage: Int = 800,
    ): List<HapiMessage> = listMessagesPage(
        sessionId = sessionId,
        limit = limit,
        maxCharsPerMessage = maxCharsPerMessage,
    ).messages

    suspend fun listMessagesPage(
        sessionId: String,
        limit: Int = 50,
        beforeSeq: Long? = null,
        beforeAt: Long? = null,
        maxCharsPerMessage: Int = 12_000,
    ): HapiMessagePage = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(sessionId)
        val bounded = limit.coerceIn(1, 200)
        val query = buildString {
            append("limit=").append(bounded)
            if (beforeSeq != null && beforeAt != null) {
                append("&beforeSeq=").append(beforeSeq)
                append("&beforeAt=").append(beforeAt)
            }
        }
        val obj = authedJson("GET", "/api/sessions/$encoded/messages?$query")
        HapiJsonParser.parseMessagesPage(obj, maxCharsPerMessage = maxCharsPerMessage)
    }

    fun sessionWebUrl(sessionId: String): String {
        val baseUrl = requireBaseUrl()
        val encoded = encodeSegment(sessionId)
        return "$baseUrl/sessions/$encoded"
    }

    fun sessionTerminalWebUrl(sessionId: String): String {
        val baseUrl = requireBaseUrl()
        val encoded = encodeSegment(sessionId)
        return "$baseUrl/sessions/$encoded/terminal"
    }

    fun configuredAccessToken(): String? = configStore.accessToken()

    fun defaultDirectory(): String = configStore.load().defaultDirectory

    fun preferWebView(): Boolean = configStore.preferWebView()

    fun setPreferWebView(value: Boolean) = configStore.setPreferWebView(value)

    fun sessionDisplayLimit(): Int = configStore.sessionDisplayLimit()

    fun setSessionDisplayLimit(limit: Int): Int = configStore.setSessionDisplayLimit(limit)

    suspend fun spawnSession(
        machineId: String?,
        directory: String?,
        agent: String? = null,
        model: String? = null,
        permissionMode: String? = null,
        yolo: Boolean? = null,
        sessionType: String? = null,
        worktreeName: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val settings = configStore.load()
        val targetDir = directory?.trim()?.takeIf { it.isNotEmpty() }
            ?: settings.defaultDirectory.trim().takeIf { it.isNotEmpty() }
            ?: throw HapiApiException(null, "Missing directory. Specify 'directory' or set a default directory in HAPI plugin settings.")
        val targetMachineId = machineId?.trim()?.takeIf { it.isNotEmpty() } ?: run {
            val online = listMachines().filter { it.active }
            when (online.size) {
                0 -> throw HapiApiException(null, "No online HAPI runner machine found.")
                1 -> online.single().id
                else -> throw HapiApiException(
                    null,
                    "Multiple online machines found (${online.joinToString { "${it.host}(${it.id})" }}). Specify machineId.",
                )
            }
        }
        val payload = buildJsonObject {
            put("directory", targetDir)
            agent?.trim()?.takeIf { it.isNotEmpty() }?.let { put("agent", it) }
            model?.trim()?.takeIf { it.isNotEmpty() }?.let { put("model", it) }
            permissionMode?.trim()?.takeIf { it.isNotEmpty() }?.let { put("permissionMode", it) }
            if (yolo != null) put("yolo", yolo)
            sessionType?.trim()?.takeIf { it.isNotEmpty() }?.let { put("sessionType", it) }
            worktreeName?.trim()?.takeIf { it.isNotEmpty() }?.let { put("worktreeName", it) }
        }
        val encoded = encodeSegment(targetMachineId)
        val obj = authedJson("POST", "/api/machines/$encoded/spawn", payload)
        val sessionId = with(HapiJsonParser) { obj.str("sessionId") ?: (obj["session"] as? JsonObject)?.str("id") }
        sessionId ?: throw HapiApiException(
            null,
            with(HapiJsonParser) { obj.str("message") ?: obj.str("error") } ?: "Failed to create HAPI session.",
        )
    }

    private enum class WriteMode { NORMAL, REOPEN, TAKE_CONTROL }

    // Tools and plugin-owned sheets can operate without a visible chat. Re-read the server lock
    // at the same boundary for every path and never issue a mutation after navigation cancellation.
    private suspend fun writableSession(id: String, mode: WriteMode = WriteMode.NORMAL): HapiSession {
        require(id.isNotBlank())
        val current = getSession(id)
        currentCoroutineContext().ensureActive()
        val allowed = when (mode) {
            WriteMode.NORMAL -> current.canChat
            WriteMode.REOPEN -> !current.terminalOwned
            WriteMode.TAKE_CONTROL -> !current.archived
        }
        if (current.readOnly || !allowed) throw HapiApiException(null, "HAPI session is read-only.")
        return current
    }

    private suspend fun checkedSegment(id: String, mode: WriteMode = WriteMode.NORMAL) =
        encodeSegment(writableSession(id, mode).id)

    suspend fun resumeSession(sessionId: String, permissionMode: String? = null): String = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        val payload = buildJsonObject {
            permissionMode?.trim()?.takeIf { it.isNotEmpty() }?.let { put("permissionMode", it) }
        }
        val obj = authedJson("POST", "/api/sessions/$encoded/resume", payload)
        with(HapiJsonParser) { obj.str("sessionId") }?.takeIf { it.isNotBlank() } ?: sessionId
    }

    suspend fun reopenSession(sessionId: String): String = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId, WriteMode.REOPEN)
        val obj = authedJson("POST", "/api/sessions/$encoded/reopen", buildJsonObject {})
        with(HapiJsonParser) { obj.str("sessionId") }?.takeIf { it.isNotBlank() } ?: sessionId
    }

    suspend fun renameSession(sessionId: String, name: String, titleLocked: Boolean? = null): JsonObject =
        withContext(Dispatchers.IO) {
            val encoded = checkedSegment(sessionId)
            val payload = buildJsonObject {
                put("name", name.trim())
                if (titleLocked != null) put("titleLocked", titleLocked)
            }
            authedJson("PATCH", "/api/sessions/$encoded", payload)
        }

    suspend fun setSessionPin(sessionId: String, mode: String): JsonObject = withContext(Dispatchers.IO) {
        val normalized = mode.trim().lowercase()
        require(normalized in setOf("none", "project", "global")) {
            "Unsupported pin mode '$mode'. Expected none, project, or global."
        }
        val encoded = checkedSegment(sessionId)
        authedJson("PUT", "/api/sessions/$encoded/pin", buildJsonObject { put("mode", normalized) })
    }

    suspend fun archiveSession(sessionId: String): JsonObject = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        authedJson("POST", "/api/sessions/$encoded/archive", buildJsonObject {})
    }

    suspend fun deleteSession(sessionId: String): JsonObject = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        authedJson("DELETE", "/api/sessions/$encoded", null)
    }

    suspend fun switchToRemote(sessionId: String): JsonObject = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId, WriteMode.TAKE_CONTROL)
        authedJson("POST", "/api/sessions/$encoded/switch", buildJsonObject {})
    }

    suspend fun setPermissionMode(sessionId: String, mode: String): JsonObject = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        authedJson("POST", "/api/sessions/$encoded/permission-mode", buildJsonObject { put("mode", mode.trim()) })
    }

    suspend fun setSessionModel(sessionId: String, model: String?, effort: String? = null): JsonObject =
        withContext(Dispatchers.IO) {
            val encoded = checkedSegment(sessionId)
            val payload = buildJsonObject {
                if (model.isNullOrBlank()) put("model", kotlinx.serialization.json.JsonNull)
                else put("model", model.trim())
                if (!effort.isNullOrBlank()) put("effort", effort.trim())
            }
            authedJson("POST", "/api/sessions/$encoded/model", payload)
        }

    suspend fun setSessionEffort(sessionId: String, flavor: String, effort: String?): JsonObject =
        withContext(Dispatchers.IO) {
            val encoded = checkedSegment(sessionId)
            val f = flavor.lowercase()
            if (f == "codex" || f == "opencode") {
                val payload = buildJsonObject {
                    if (effort.isNullOrBlank()) put("modelReasoningEffort", kotlinx.serialization.json.JsonNull)
                    else put("modelReasoningEffort", effort.trim())
                }
                authedJson("POST", "/api/sessions/$encoded/model-reasoning-effort", payload)
            } else {
                val payload = buildJsonObject {
                    if (effort.isNullOrBlank()) put("effort", kotlinx.serialization.json.JsonNull)
                    else put("effort", effort.trim())
                }
                authedJson("POST", "/api/sessions/$encoded/effort", payload)
            }
        }

    suspend fun listSessionModels(sessionId: String, flavor: String): List<String> = withContext(Dispatchers.IO) {
        val slug = when (flavor.lowercase()) {
            "codex" -> "codex-models"
            "opencode" -> "opencode-models"
            "cursor" -> "cursor-models"
            "grok" -> "grok-models"
            "copilot" -> "copilot-models"
            "kimi" -> "kimi-models"
            "pi" -> "pi-models"
            "dsh" -> "dsh-models"
            else -> return@withContext emptyList()
        }
        val encoded = encodeSegment(sessionId)
        val obj = authedJson("GET", "/api/sessions/$encoded/$slug")
        HapiJsonParser.parseModelCatalog(obj)
    }

    suspend fun sendMessage(
        sessionId: String,
        text: String,
        deliveryMode: String? = null,
        resumeIfInactive: Boolean = false,
        scheduledAt: Long? = null,
    ): String = withContext(Dispatchers.IO) {
        val trimmed = text.trim()
        require(trimmed.isNotEmpty()) { "Message text must not be blank." }
        var targetSessionId = sessionId
        if (resumeIfInactive) {
            val session = getSession(sessionId)
            if (!session.active) targetSessionId = resumeSession(sessionId)
        }
        val localId = UUID.randomUUID().toString()
        val payload = buildJsonObject {
            put("text", trimmed)
            put("localId", localId)
            if (scheduledAt != null && scheduledAt > 0L) {
                put("scheduledAt", scheduledAt)
            } else {
                deliveryMode?.trim()?.takeIf { it.isNotEmpty() }?.let { put("deliveryMode", it) }
            }
        }
        val encoded = checkedSegment(targetSessionId)
        authedJson("POST", "/api/sessions/$encoded/messages", payload)
        localId
    }

    suspend fun cancelQueuedMessage(sessionId: String, messageId: String): JsonObject = withContext(Dispatchers.IO) {
        val encodedS = checkedSegment(sessionId)
        val encodedM = encodeSegment(messageId)
        authedJson("DELETE", "/api/sessions/$encodedS/messages/$encodedM", null)
    }

    suspend fun steerQueuedMessage(sessionId: String, messageId: String): JsonObject = withContext(Dispatchers.IO) {
        val encodedS = checkedSegment(sessionId)
        val encodedM = encodeSegment(messageId)
        authedJson("POST", "/api/sessions/$encodedS/messages/$encodedM/steer", buildJsonObject {})
    }

    suspend fun listSlashCommands(sessionId: String): List<HapiSlashCommand> = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(sessionId)
        val obj = authedJson("GET", "/api/sessions/$encoded/slash-commands")
        HapiJsonParser.parseSlashCommands(obj)
    }

    suspend fun listSkills(sessionId: String): List<HapiSlashCommand> = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(sessionId)
        val obj = authedJson("GET", "/api/sessions/$encoded/skills")
        HapiJsonParser.parseSlashCommands(obj).map { it.copy(source = "skill") }
    }

    suspend fun listScratchlist(sessionId: String): List<HapiScratchlistEntry> = withContext(Dispatchers.IO) {
        val encoded = encodeSegment(sessionId)
        val obj = authedJson("GET", "/api/sessions/$encoded/scratchlist")
        HapiJsonParser.parseScratchlist(obj)
    }

    suspend fun createScratchlistEntry(sessionId: String, text: String): HapiScratchlistEntry? = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        val payload = buildJsonObject {
            put("text", text.trim())
            put("entryId", UUID.randomUUID().toString())
        }
        val obj = authedJson("POST", "/api/sessions/$encoded/scratchlist", payload)
        val entryObj = (obj["entry"] as? JsonObject) ?: obj
        with(HapiJsonParser) {
            val id = entryObj.str("entryId") ?: entryObj.str("id") ?: return@withContext null
            HapiScratchlistEntry(
                entryId = id,
                text = entryObj.str("text") ?: text.trim(),
                createdAt = entryObj.long("createdAt") ?: System.currentTimeMillis(),
                updatedAt = entryObj.long("updatedAt") ?: System.currentTimeMillis(),
            )
        }
    }

    suspend fun deleteScratchlistEntry(sessionId: String, entryId: String): JsonObject = withContext(Dispatchers.IO) {
        val encodedS = checkedSegment(sessionId)
        val encodedE = encodeSegment(entryId)
        authedJson("DELETE", "/api/sessions/$encodedS/scratchlist/$encodedE", null)
    }

    suspend fun getGitStatus(sessionId: String): HapiGitStatus = coroutineScope {
        val encoded = encodeSegment(sessionId)
        val statusDeferred = async(Dispatchers.IO) { authedJson("GET", "/api/sessions/$encoded/git-status") }
        val unstagedDeferred = async(Dispatchers.IO) {
            runCatching { authedJson("GET", "/api/sessions/$encoded/git-diff-numstat?staged=false") }.getOrNull()
        }
        val stagedDeferred = async(Dispatchers.IO) {
            runCatching { authedJson("GET", "/api/sessions/$encoded/git-diff-numstat?staged=true") }.getOrNull()
        }
        val statusObj = statusDeferred.await()
        val rawStatus = with(HapiJsonParser) { statusObj.str("stdout").orEmpty() }
        val errMsg = with(HapiJsonParser) {
            if (statusObj.bool("success") == false) statusObj.str("error") ?: statusObj.str("stderr") else null
        }
        if (!errMsg.isNullOrBlank() && rawStatus.isBlank()) {
            throw HapiApiException(null, errMsg)
        }
        val parsed = HapiGitParser.parseGitStatus(rawStatus)
        val unstagedStats = unstagedDeferred.await()
            ?.let { with(HapiJsonParser) { it.str("stdout").orEmpty() } }
            ?.let(HapiGitParser::parseGitNumstat)
            .orEmpty()
        val stagedStats = stagedDeferred.await()
            ?.let { with(HapiJsonParser) { it.str("stdout").orEmpty() } }
            ?.let(HapiGitParser::parseGitNumstat)
            .orEmpty()
        HapiGitParser.mergeGitStatusWithNumstat(parsed, stagedStats, unstagedStats)
    }

    suspend fun getGitDiffFile(sessionId: String, path: String, staged: Boolean = false): HapiParsedDiff =
        withContext(Dispatchers.IO) {
            val encodedS = encodeSegment(sessionId)
            val encodedP = encodeSegment(path)
            val obj = authedJson("GET", "/api/sessions/$encodedS/git-diff-file?path=$encodedP&staged=$staged")
            val stdout = with(HapiJsonParser) { obj.str("stdout").orEmpty() }
            if (with(HapiJsonParser) { obj.bool("success") == false } && stdout.isBlank()) {
                val err = with(HapiJsonParser) { obj.str("error") ?: obj.str("stderr") } ?: "Diff unavailable."
                throw HapiApiException(null, err)
            }
            HapiGitParser.parseUnifiedDiff(stdout, fallbackPath = path)
        }

    suspend fun listSessionDirectory(sessionId: String, path: String = ""): List<HapiDirectoryEntry> =
        withContext(Dispatchers.IO) {
            val encodedS = encodeSegment(sessionId)
            val q = if (path.isBlank()) "" else "?path=${encodeSegment(path)}"
            val obj = authedJson("GET", "/api/sessions/$encodedS/directory$q")
            if (with(HapiJsonParser) { obj.bool("success") == false }) {
                throw HapiApiException(null, with(HapiJsonParser) { obj.str("error") } ?: "Directory unavailable.")
            }
            HapiJsonParser.parseDirectoryEntries(obj)
        }

    suspend fun searchSessionFiles(sessionId: String, query: String = "", limit: Int = 120): List<HapiSessionFileEntry> =
        withContext(Dispatchers.IO) {
            val encodedS = encodeSegment(sessionId)
            val bounded = limit.coerceIn(1, 500)
            val q = buildString {
                append("limit=").append(bounded)
                if (query.isNotBlank()) append("&query=").append(encodeSegment(query.trim()))
            }
            val obj = authedJson("GET", "/api/sessions/$encodedS/files?$q")
            if (with(HapiJsonParser) { obj.bool("success") == false }) {
                throw HapiApiException(null, with(HapiJsonParser) { obj.str("error") } ?: "File search unavailable.")
            }
            HapiJsonParser.parseSessionFiles(obj)
        }

    suspend fun readSessionFile(sessionId: String, path: String): HapiFileContent = withContext(Dispatchers.IO) {
        val encodedS = encodeSegment(sessionId)
        val encodedP = encodeSegment(path)
        val obj = authedJson("GET", "/api/sessions/$encodedS/file?path=$encodedP")
        if (with(HapiJsonParser) { obj.bool("success") == false }) {
            throw HapiApiException(null, with(HapiJsonParser) { obj.str("error") } ?: "Unable to read file.")
        }
        val b64 = with(HapiJsonParser) { obj.str("content").orEmpty() }
        val bytes = if (b64.isEmpty()) ByteArray(0) else runCatching {
            Base64.getMimeDecoder().decode(b64)
        }.getOrElse {
            b64.toByteArray(StandardCharsets.UTF_8)
        }
        val isBinary = bytes.take(4096).any { it == 0.toByte() }
        val text = if (isBinary) "" else String(bytes, StandardCharsets.UTF_8)
        HapiFileContent(
            path = path,
            content = text,
            size = with(HapiJsonParser) { obj.long("size") } ?: bytes.size.toLong(),
            modified = with(HapiJsonParser) { obj.long("modified") },
            isBinary = isBinary,
        )
    }

    suspend fun respondPermission(
        sessionId: String,
        requestId: String,
        decision: String,
        answers: JsonObject? = null,
        mode: String? = null,
        instanceId: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val normalized = decision.trim().lowercase()
        val action = when (normalized) {
            "approved", "approved_for_session" -> "approve"
            "denied", "abort" -> "deny"
            else -> throw IllegalArgumentException("Unsupported decision '$decision'. Expected approved, approved_for_session, denied, or abort.")
        }
        val current = writableSession(sessionId)
        val pending = current.pendingPermissions.firstOrNull { it.requestId == requestId }
        if (pending == null || (instanceId != null && instanceId != pending.instanceId)) {
            throw HapiApiException(null, "HAPI permission request has expired.")
        }
        val encodedSession = encodeSegment(sessionId)
        val encodedReq = encodeSegment(requestId)
        val payload = buildJsonObject {
            put("decision", normalized)
            if (answers != null) put("answers", answers)
            mode?.trim()?.takeIf { it.isNotEmpty() }?.let { put("mode", it) }
            pending.instanceId?.trim()?.takeIf { it.isNotEmpty() }?.let { put("instanceId", it) }
        }
        authedJson("POST", "/api/sessions/$encodedSession/permissions/$encodedReq/$action", payload)
    }

    suspend fun abortSession(sessionId: String): JsonObject = withContext(Dispatchers.IO) {
        val encoded = checkedSegment(sessionId)
        authedJson("POST", "/api/sessions/$encoded/abort", buildJsonObject {})
    }

    private fun requireBaseUrl(): String {
        val raw = configStore.load().serverUrl
        if (raw.isBlank()) {
            throw HapiApiException(null, "HAPI server URL is not configured. Open Extensions -> HAPI to configure it.")
        }
        return HapiUrlPolicy.normalize(raw)
    }

    private fun authedJson(method: String, path: String, body: JsonObject? = null): JsonObject {
        val baseUrl = requireBaseUrl()
        val payload = body?.toString()
        var jwt = ensureJwt(baseUrl, forceRefresh = false)
        var response = rawRequest(method, "$baseUrl$path", payload, jwt, emptyMap())
        if (response.code == 401) {
            jwt = ensureJwt(baseUrl, forceRefresh = true)
            response = rawRequest(method, "$baseUrl$path", payload, jwt, emptyMap())
        }
        val parsed = parseJsonObjectOrNull(response.body)
        if (response.code !in 200..299) {
            val detail = parsed?.let { with(HapiJsonParser) { it.str("error") ?: it.str("message") } }
                ?: response.body.take(240).ifBlank { "HTTP ${response.code}" }
            throw HapiApiException(response.code, "HAPI request failed (${response.code}): $detail")
        }
        return parsed ?: buildJsonObject { put("ok", true) }
    }

    /** A failed scan must leave both the current account and its auth cache intact. */
    internal suspend fun connectPair(pair: HapiPairing, directory: String): HapiSettings = withContext(Dispatchers.IO) {
        val url = HapiUrlPolicy.normalize(pair.url)
        val jwt = authenticate(url, pair.token)
        currentCoroutineContext().ensureActive()
        configStore.save(url, false, directory, pair.token).also {
            cachedAuth = Auth(url, jwt)
        }
    }

    private fun ensureJwt(baseUrl: String, forceRefresh: Boolean): String {
        if (!forceRefresh) cachedAuth?.takeIf { it.url == baseUrl }?.let { return it.jwt }
        val jwt = authenticate(baseUrl, resolveAccessToken(baseUrl))
        cachedAuth = Auth(baseUrl, jwt)
        return jwt
    }

    private fun authenticate(baseUrl: String, accessToken: String): String {
        val authBody = buildJsonObject { put("accessToken", accessToken) }.toString()
        val authResp = rawRequest("POST", "$baseUrl/api/auth", authBody, null, emptyMap())
        val authJson = parseJsonObjectOrNull(authResp.body)
        if (authResp.code !in 200..299) {
            val detail = authJson?.let { with(HapiJsonParser) { it.str("error") ?: it.str("message") } }
                ?: "HTTP ${authResp.code}"
            throw HapiApiException(authResp.code, "HAPI authentication failed (${authResp.code}): $detail")
        }
        val jwt = authJson?.let { with(HapiJsonParser) { it.str("token") } }
            ?.takeIf { it.isNotBlank() }
            ?: throw HapiApiException(null, "HAPI /api/auth did not return a JWT token.")
        return jwt
    }

    private fun resolveAccessToken(baseUrl: String): String {
        val settings = synchronized(configStore) {
            val current = configStore.load()
            check(current.serverUrl == baseUrl) { "HAPI settings changed. Reopen the session." }
            configStore.accessToken()?.let { return it }
            current
        }
        if (!settings.autoLogin) {
            throw HapiApiException(
                null,
                "HAPI access token is not configured. Enter an Access Token or enable Tailscale auto-login in HAPI settings.",
            )
        }
        val resp = rawRequest(
            method = "GET",
            fullUrl = "$baseUrl/__hapi_device_login",
            body = null,
            bearerToken = null,
            extraHeaders = mapOf("X-Hapi-Device-Login" to "1"),
        )
        val json = parseJsonObjectOrNull(resp.body)
        if (resp.code !in 200..299) {
            throw HapiApiException(
                resp.code,
                "Tailscale auto-login failed (${resp.code}). Verify Tailscale/home Wi-Fi access or configure an Access Token.",
            )
        }
        return json?.let { with(HapiJsonParser) { it.str("accessToken") } }
            ?.takeIf { it.isNotBlank() }
            ?: throw HapiApiException(null, "Auto-login endpoint did not return an accessToken.")
    }

    private data class RawResponse(val code: Int, val body: String)

    private fun rawRequest(
        method: String,
        fullUrl: String,
        body: String?,
        bearerToken: String?,
        extraHeaders: Map<String, String>,
    ): RawResponse {
        val connection = (URL(fullUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = connectTimeoutMs
            readTimeout = readTimeoutMs
            instanceFollowRedirects = false
            setRequestProperty("Accept", "application/json")
            setRequestProperty("Accept-Encoding", "identity")
            if (bearerToken != null) setRequestProperty("Authorization", "Bearer $bearerToken")
            extraHeaders.forEach { (k, v) -> setRequestProperty(k, v) }
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        return try {
            if (body != null) {
                connection.outputStream.use { it.write(body.toByteArray(StandardCharsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..399) connection.inputStream else connection.errorStream
            val text = stream?.use { readBoundedUtf8(it, MAX_RESPONSE_BYTES) }.orEmpty()
            RawResponse(code, text)
        } catch (error: IOException) {
            throw HapiApiException(null, "Network error reaching HAPI: ${error.message ?: error.javaClass.simpleName}", error)
        } finally {
            connection.disconnect()
        }
    }

    private fun readBoundedUtf8(input: java.io.InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            val allowed = minOf(read, maxBytes - total)
            if (allowed > 0) {
                out.write(buf, 0, allowed)
                total += allowed
            }
            if (total >= maxBytes) break
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    private fun parseJsonObjectOrNull(text: String): JsonObject? {
        if (text.isBlank()) return null
        return runCatching { HapiJsonParser.json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    }

    private fun encodeSegment(value: String): String =
        URLEncoder.encode(value.trim(), StandardCharsets.UTF_8.name()).replace("+", "%20")

    private companion object {
        const val MAX_RESPONSE_BYTES = 12 * 1024 * 1024
    }
}
