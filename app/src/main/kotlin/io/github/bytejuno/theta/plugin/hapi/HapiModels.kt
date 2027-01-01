package io.github.bytejuno.theta.plugin.hapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

internal data class HapiMachine(
    val id: String,
    val active: Boolean,
    val host: String,
    val platform: String,
    val activeAt: Long,
    val displayName: String = "",
    val homeDir: String = "",
    val workspaceRoots: List<String> = emptyList(),
)

internal data class HapiQuestionOption(
    val label: String,
    val description: String = "",
)

internal data class HapiQuestion(
    val id: String,
    val header: String,
    val question: String,
    val options: List<HapiQuestionOption> = emptyList(),
    val multiSelect: Boolean = false,
)

internal data class HapiPermissionRequest(
    val requestId: String,
    val tool: String,
    val argumentsPreview: String,
    val createdAt: Long,
    val toolCallId: String? = null,
    val argumentsJson: JsonElement? = null,
    val instanceId: String? = null,
    val questions: List<HapiQuestion> = emptyList(),
    val isQuestion: Boolean = false,
)

internal data class HapiSession(
    val id: String,
    val name: String,
    val path: String,
    val host: String,
    val agent: String,
    val active: Boolean,
    val thinking: Boolean,
    val updatedAt: Long,
    val pendingPermissions: List<HapiPermissionRequest>,
    val pinned: Boolean = false,
    val globalPinned: Boolean = false,
    val archived: Boolean = false,
    val lifecycleState: String = "",
    val controlledByUser: Boolean = false,
    val concurrentClients: Boolean = false,
    val readOnly: Boolean = false,
    val permissionMode: String = "",
    val model: String = "",
    val reasoningEffort: String = "",
    val createdAt: Long = 0L,
    val lastUserMessageAt: Long? = null,
    val pendingRequestsCount: Int = 0,
    val unread: Boolean = false,
    val futureScheduledMessageCount: Int = 0,
    val waitingReason: String? = null,
    val contextUsedTokens: Long? = null,
    val contextWindowTokens: Long? = null,
)

internal data class HapiAttachment(
    val id: String,
    val filename: String,
    val mimeType: String,
    val size: Long,
    val path: String,
)

internal data class HapiMessage(
    val id: String,
    val seq: Long,
    val role: String,
    val text: String,
    val createdAt: Long,
    val kind: String = "message",
    val localId: String? = null,
    val invokedAt: Long? = null,
    val scheduledAt: Long? = null,
    val deliveryMode: String? = null,
    val deliveryState: String? = null,
    val toolCallId: String? = null,
    val toolName: String? = null,
    val toolTitle: String? = null,
    val toolInput: String? = null,
    val toolInputJson: JsonObject? = null,
    val toolOutput: String? = null,
    val toolExitCode: Int? = null,
    val toolIsError: Boolean = false,
    val usageContextTokens: Long? = null,
    val usageContextWindow: Long? = null,
    val attachments: List<HapiAttachment> = emptyList(),
    val eventType: String? = null,
    val model: String? = null,
)

internal data class HapiMessagePage(
    val messages: List<HapiMessage>,
    val hasMore: Boolean = false,
    val nextBeforeSeq: Long? = null,
    val nextBeforeAt: Long? = null,
    val epoch: Long? = null,
    val reset: Boolean = false,
)

internal data class HapiOverview(
    val serverUrl: String,
    val healthy: Boolean,
    val machines: List<HapiMachine>,
    val sessions: List<HapiSession>,
    val hubVersion: String = "",
    val protocolVersion: Int? = null,
)

internal enum class HapiToolCallStatus {
    RUNNING,
    COMPLETED,
    ERROR,
}

internal data class HapiToolCallItem(
    val id: String,
    val callId: String?,
    val name: String,
    val canonicalName: String,
    val summary: String,
    val inputText: String,
    val inputJson: JsonObject?,
    val outputText: String,
    val exitCode: Int?,
    val status: HapiToolCallStatus,
    val createdAt: Long,
    val seq: Long,
    val diffOldText: String? = null,
    val diffNewText: String? = null,
    val diffFilePath: String? = null,
)

internal data class HapiQueuedMessage(
    val id: String,
    val localId: String?,
    val text: String,
    val createdAt: Long,
    val scheduledAt: Long?,
    val deliveryMode: String?,
    val deliveryState: String?,
)

internal data class HapiScratchlistEntry(
    val entryId: String,
    val text: String,
    val createdAt: Long,
    val updatedAt: Long,
)

internal data class HapiSlashCommand(
    val name: String,
    val description: String = "",
    val source: String = "command",
)

internal data class HapiAgentAvailability(
    val agent: String,
    val available: Boolean,
    val reason: String? = null,
)

internal data class HapiDirectoryEntry(
    val name: String,
    val type: String,
    val size: Long? = null,
    val modified: Long? = null,
    val isGitRepo: Boolean = false,
)

internal data class HapiSessionFileEntry(
    val fileName: String,
    val filePath: String,
    val fullPath: String,
    val fileType: String = "file",
    val size: Long? = null,
)

internal data class HapiFileContent(
    val path: String,
    val content: String,
    val size: Long? = null,
    val modified: Long? = null,
    val isBinary: Boolean = false,
)

internal sealed interface HapiRichTimelineItem {
    val key: String

    data class UserMessage(val message: HapiMessage) : HapiRichTimelineItem {
        override val key: String = "u:${message.seq}:${message.id}:${message.createdAt}"
    }

    data class AssistantMessage(val message: HapiMessage) : HapiRichTimelineItem {
        override val key: String = "a:${message.seq}:${message.id}:${message.createdAt}"
    }

    data class ToolGroup(
        override val key: String,
        val tools: List<HapiToolCallItem>,
        val thoughts: List<HapiMessage>,
    ) : HapiRichTimelineItem

    data class EventChip(val message: HapiMessage) : HapiRichTimelineItem {
        override val key: String = "e:${message.seq}:${message.id}:${message.createdAt}"
    }
}

internal object HapiJsonParser {
    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val agyTaskTrailerRegex = Regex("\\n*\\[Message\\]\\s+timestamp=[^\\n]*[\\s\\S]*$")

    fun parseMachines(root: JsonObject): List<HapiMachine> {
        val array = root["machines"] as? JsonArray ?: return emptyList()
        return array.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val meta = obj["metadata"] as? JsonObject
            val host = meta?.str("displayName")?.takeIf { it.isNotBlank() }
                ?: obj.str("displayName")?.takeIf { it.isNotBlank() }
                ?: meta?.str("host")
                ?: meta?.str("hostname")
                ?: obj.str("host")
                ?: id
            val displayName = meta?.str("displayName") ?: obj.str("displayName") ?: ""
            val platform = meta?.str("platform") ?: meta?.str("os") ?: ""
            val homeDir = meta?.str("homeDir") ?: ""
            val roots = (meta?.get("workspaceRoots") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank) }
                .orEmpty()
            HapiMachine(
                id = id,
                active = obj.bool("active") ?: false,
                host = host,
                platform = platform,
                activeAt = obj.long("activeAt") ?: obj.long("updatedAt") ?: 0L,
                displayName = displayName,
                homeDir = homeDir,
                workspaceRoots = roots,
            )
        }
    }

    fun parseSessions(root: JsonObject): List<HapiSession> {
        val array = root["sessions"] as? JsonArray ?: return emptyList()
        return array.mapNotNull { (it as? JsonObject)?.let(::parseSessionObject) }
    }

    fun parseSingleSession(root: JsonObject): HapiSession? {
        val candidate = (root["session"] as? JsonObject) ?: root
        return parseSessionObject(candidate)
    }

    fun sortSessionsOfficial(sessions: List<HapiSession>): List<HapiSession> =
        sessions.sortedWith(
            compareByDescending<HapiSession> { it.globalPinned }
                .thenByDescending { it.pinned }
                .thenByDescending { it.lastUserMessageAt ?: it.createdAt.takeIf { c -> c > 0L } ?: it.updatedAt }
                .thenByDescending { it.createdAt }
                .thenBy { it.id },
        )

    fun parseSessionObject(obj: JsonObject): HapiSession? {
        val id = obj.str("id") ?: return null
        val meta = obj["metadata"] as? JsonObject
        val path = meta?.str("path") ?: obj.str("path") ?: ""
        val fallbackName = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { id.take(8) }
        val summaryText = when (val summary = meta?.get("summary")) {
            is JsonObject -> summary.str("text")
            is JsonPrimitive -> summary.contentOrNull
            else -> null
        }?.takeIf { it.isNotBlank() }
        val promptTitle = meta?.str("promptTitle")?.takeIf { it.isNotBlank() }
        val name = obj.str("name")?.takeIf { it.isNotBlank() }
            ?: meta?.str("name")?.takeIf { it.isNotBlank() }
            ?: summaryText
            ?: promptTitle
            ?: fallbackName
        val host = meta?.str("machineName")?.takeIf { it.isNotBlank() }
            ?: meta?.str("host")?.takeIf { it.isNotBlank() }
            ?: meta?.str("machineId").orEmpty()
        val agent = meta?.str("flavor") ?: meta?.str("agent") ?: obj.str("flavor") ?: ""
        val agentState = obj["agentState"] as? JsonObject
        val requests = parsePendingPermissions(agentState?.get("requests") as? JsonObject).ifEmpty {
            parsePendingRequestsArray(obj["pendingRequests"] as? JsonArray)
        }
        val lifecycleState = meta?.str("lifecycleState") ?: obj.str("lifecycleState") ?: ""
        val archived = obj.bool("archived") == true || lifecycleState.equals("archived", ignoreCase = true)
        val capabilities = meta?.get("capabilities") as? JsonObject
        val waitingObj = meta?.get("waiting") as? JsonObject
        val pinned = obj.bool("pinned") == true || meta?.bool("pinned") == true || obj.str("pinMode") == "project"
        val globalPinned = obj.bool("globalPinned") == true || meta?.bool("globalPinned") == true || obj.str("pinMode") == "global"
        val model = obj.str("model")
            ?: obj.str("modelMode")
            ?: meta?.str("model")
            ?: meta?.str("modelMode")
            ?: ""
        val permissionMode = obj.str("permissionMode")
            ?: meta?.str("permissionMode")
            ?: ""
        val effort = obj.str("reasoningEffort")
            ?: obj.str("modelReasoningEffort")
            ?: obj.str("effort")
            ?: meta?.str("reasoningEffort")
            ?: meta?.str("effort")
            ?: ""
        val pendingCount = obj.int("pendingRequestsCount") ?: requests.size
        val unread = obj.bool("unread") == true ||
            obj.bool("hasUnread") == true ||
            ((obj["readState"] as? JsonObject)?.bool("unread") == true)
        val usageObj = (obj["contextUsage"] as? JsonObject) ?: (obj["usage"] as? JsonObject)
        val usedTokens = usageObj?.long("used") ?: usageObj?.long("contextTokens") ?: usageObj?.long("inputTokens")
        val windowTokens = usageObj?.long("window") ?: usageObj?.long("contextWindow") ?: usageObj?.long("modelContextWindow")

        return HapiSession(
            id = id,
            name = name,
            path = path,
            host = host,
            agent = agent,
            active = obj.bool("active") ?: false,
            thinking = obj.bool("thinking") ?: false,
            updatedAt = obj.long("updatedAt") ?: obj.long("activeAt") ?: obj.long("createdAt") ?: 0L,
            pendingPermissions = requests,
            pinned = pinned,
            globalPinned = globalPinned,
            archived = archived,
            lifecycleState = lifecycleState,
            controlledByUser = agentState?.bool("controlledByUser") == true,
            concurrentClients = capabilities?.bool("concurrentClients") == true,
            readOnly = obj.bool("readOnly") ?: agentState?.bool("readOnly") ?: false,
            permissionMode = permissionMode,
            model = model,
            reasoningEffort = effort,
            createdAt = obj.long("createdAt") ?: 0L,
            lastUserMessageAt = obj.long("lastUserMessageAt"),
            pendingRequestsCount = pendingCount,
            unread = unread,
            futureScheduledMessageCount = obj.int("futureScheduledMessageCount") ?: 0,
            waitingReason = waitingObj?.str("reason"),
            contextUsedTokens = usedTokens,
            contextWindowTokens = windowTokens,
        )
    }

    fun applySessionPatch(current: HapiSession, patch: JsonObject): HapiSession {
        val meta = patch["metadata"] as? JsonObject
        val agentState = patch["agentState"] as? JsonObject
        val nextName = patch.str("name")?.takeIf { it.isNotBlank() }
            ?: meta?.str("name")?.takeIf { it.isNotBlank() }
            ?: (meta?.get("summary") as? JsonObject)?.str("text")?.takeIf { it.isNotBlank() }
            ?: current.name
        val nextLifecycle = meta?.str("lifecycleState") ?: patch.str("lifecycleState") ?: current.lifecycleState
        val nextArchived = patch.bool("archived")
            ?: if (meta?.containsKey("lifecycleState") == true || patch.containsKey("lifecycleState")) {
                nextLifecycle.equals("archived", ignoreCase = true)
            } else current.archived
        val nextRequests = if (agentState != null && agentState.containsKey("requests")) {
            parsePendingPermissions(agentState["requests"] as? JsonObject)
        } else if (patch.containsKey("pendingRequests")) {
            parsePendingRequestsArray(patch["pendingRequests"] as? JsonArray)
        } else current.pendingPermissions
        val nextPinMode = patch.str("pinMode")
        val nextPinned = when {
            nextPinMode != null -> nextPinMode == "project"
            patch.containsKey("pinned") -> patch.bool("pinned") == true
            else -> current.pinned
        }
        val nextGlobalPinned = when {
            nextPinMode != null -> nextPinMode == "global"
            patch.containsKey("globalPinned") -> patch.bool("globalPinned") == true
            else -> current.globalPinned
        }
        return current.copy(
            name = nextName,
            path = meta?.str("path") ?: current.path,
            host = meta?.str("machineName") ?: meta?.str("host") ?: current.host,
            agent = meta?.str("flavor") ?: current.agent,
            active = patch.bool("active") ?: current.active,
            thinking = patch.bool("thinking") ?: current.thinking,
            updatedAt = patch.long("updatedAt") ?: current.updatedAt,
            pendingPermissions = nextRequests,
            pendingRequestsCount = patch.int("pendingRequestsCount") ?: nextRequests.size,
            pinned = nextPinned,
            globalPinned = nextGlobalPinned,
            archived = nextArchived,
            readOnly = patch.bool("readOnly") ?: agentState?.bool("readOnly") ?: current.readOnly,
            lifecycleState = nextLifecycle,
            controlledByUser = agentState?.bool("controlledByUser") ?: current.controlledByUser,
            concurrentClients = (meta?.get("capabilities") as? JsonObject)?.bool("concurrentClients") ?: current.concurrentClients,
            permissionMode = patch.str("permissionMode") ?: meta?.str("permissionMode") ?: current.permissionMode,
            model = patch.str("model") ?: patch.str("modelMode") ?: meta?.str("model") ?: current.model,
            reasoningEffort = patch.str("reasoningEffort") ?: patch.str("modelReasoningEffort") ?: patch.str("effort") ?: current.reasoningEffort,
            lastUserMessageAt = patch.long("lastUserMessageAt") ?: current.lastUserMessageAt,
            unread = patch.bool("unread") ?: patch.bool("hasUnread") ?: current.unread,
            futureScheduledMessageCount = patch.int("futureScheduledMessageCount") ?: current.futureScheduledMessageCount,
        )
    }

    private fun parsePendingPermissions(requests: JsonObject?): List<HapiPermissionRequest> {
        if (requests == null) return emptyList()
        return requests.entries.mapNotNull { (requestId, value) ->
            val obj = value as? JsonObject ?: return@mapNotNull null
            parsePermissionEntry(requestId, obj)
        }
    }

    private fun parsePendingRequestsArray(arr: JsonArray?): List<HapiPermissionRequest> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val requestId = obj.str("id") ?: obj.str("requestId") ?: return@mapNotNull null
            parsePermissionEntry(requestId, obj)
        }
    }

    private fun parsePermissionEntry(requestId: String, obj: JsonObject): HapiPermissionRequest {
        val tool = obj.str("tool") ?: "unknown"
        val argsElem = obj["arguments"]
        val argsPreview = argsElem?.let { compactJson(it, 240) }.orEmpty()
        val questions = parseQuestions(tool, argsElem)
        return HapiPermissionRequest(
            requestId = requestId,
            tool = tool,
            argumentsPreview = argsPreview,
            createdAt = obj.long("createdAt") ?: 0L,
            toolCallId = obj.str("toolCallId"),
            argumentsJson = argsElem,
            instanceId = obj.str("instanceId"),
            questions = questions,
            isQuestion = questions.isNotEmpty() ||
                tool.equals("AskUserQuestion", ignoreCase = true) ||
                tool.equals("request_user_input", ignoreCase = true),
        )
    }

    private fun parseQuestions(tool: String, argsElem: JsonElement?): List<HapiQuestion> {
        val args = argsElem as? JsonObject ?: return emptyList()
        val lower = tool.lowercase()
        if (lower != "askuserquestion" && lower != "request_user_input" && !args.containsKey("questions")) {
            return emptyList()
        }
        val arr = args["questions"] as? JsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { idx, elem ->
            val qObj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val qText = qObj.str("question") ?: qObj.str("prompt") ?: return@mapIndexedNotNull null
            val id = qObj.str("id") ?: qObj.str("header") ?: qText.take(64).ifBlank { "q$idx" }
            val header = qObj.str("header") ?: qObj.str("title") ?: ""
            val opts = (qObj["options"] as? JsonArray)?.mapNotNull { o ->
                when (o) {
                    is JsonPrimitive -> o.contentOrNull?.takeIf(String::isNotBlank)?.let { HapiQuestionOption(it) }
                    is JsonObject -> {
                        val label = o.str("label") ?: o.str("text") ?: o.str("value") ?: return@mapNotNull null
                        HapiQuestionOption(label = label, description = o.str("description").orEmpty())
                    }
                    else -> null
                }
            }.orEmpty()
            HapiQuestion(
                id = id,
                header = header,
                question = qText,
                options = opts,
                multiSelect = qObj.bool("multiSelect") == true || qObj.bool("multi_select") == true,
            )
        }
    }

    fun parseMessagesPage(root: JsonObject, maxCharsPerMessage: Int = 800): HapiMessagePage {
        val pageObj = root["page"] as? JsonObject
        return HapiMessagePage(
            messages = parseMessages(root, maxCharsPerMessage),
            hasMore = pageObj?.bool("hasMore") ?: false,
            nextBeforeSeq = pageObj?.long("nextBeforeSeq"),
            nextBeforeAt = pageObj?.long("nextBeforeAt"),
            epoch = pageObj?.long("epoch"),
            reset = pageObj?.bool("reset") == true,
        )
    }

    fun parseMessages(root: JsonObject, maxCharsPerMessage: Int = 800): List<HapiMessage> {
        val array = root["messages"] as? JsonArray ?: return emptyList()
        val out = ArrayList<HapiMessage>(array.size)
        for (elem in array) {
            val obj = elem as? JsonObject ?: continue
            out.addAll(parseMessageObject(obj, maxCharsPerMessage))
        }
        return out
    }

    fun parseSingleMessage(obj: JsonObject, maxCharsPerMessage: Int = 12_000): List<HapiMessage> =
        parseMessageObject(obj, maxCharsPerMessage)

    private fun parseMessageObject(obj: JsonObject, maxChars: Int): List<HapiMessage> {
        val id = obj.str("id") ?: ""
        val seq = obj.long("seq") ?: 0L
        val createdAt = obj.long("createdAt") ?: 0L
        val localId = obj.str("localId")
        val invokedAt = obj.long("invokedAt")
        val scheduledAt = obj.long("scheduledAt")
        val deliveryState = obj.str("deliveryState")

        val rawContent = obj["content"] ?: return emptyList()
        val envelope = unwrapRoleEnvelope(rawContent)
        if (envelope == null) {
            val raw = when (rawContent) {
                is JsonPrimitive -> rawContent.contentOrNull.orEmpty()
                else -> compactJson(rawContent, maxChars)
            }.trim()
            if (raw.isBlank()) return emptyList()
            return listOf(
                HapiMessage(
                    id = id, seq = seq, role = "agent", text = bound(raw, maxChars),
                    createdAt = createdAt, kind = "message", localId = localId,
                    invokedAt = invokedAt, scheduledAt = scheduledAt, deliveryState = deliveryState,
                ),
            )
        }

        val role = envelope.str("role") ?: "unknown"
        val meta = envelope["meta"] as? JsonObject
        val deliveryMode = meta?.str("deliveryMode")
        val sentFrom = meta?.str("sentFrom")
        val payload = envelope["content"]

        val container = payload as? JsonObject
        val messageId = id.ifBlank { "block:$seq:$createdAt" }
        val blockType = container?.str("type")
        if (blockType == "tool_result") return listOf(toolResult(messageId, seq, createdAt, container, maxChars))
        val blocks = when {
            payload is JsonArray -> payload
            blockType == "tool_use" -> JsonArray(listOf(container))
            else -> container?.get("content") as? JsonArray
        }
        if (role.equals("user", ignoreCase = true)) {
            // Some hubs put tool results next to real user text and attachments. Keep the
            // delivery receipt only on the user message, never on an individual result.
            val results = blocks.orEmpty().mapIndexedNotNull { index, item ->
                val block = item as? JsonObject ?: return@mapIndexedNotNull null
                if (block.str("type") != "tool_result") return@mapIndexedNotNull null
                toolResult("$messageId:result:$index", seq, createdAt, block, maxChars)
            }
            val userContent = if (results.isEmpty()) payload else {
                val text = container?.str("text")?.takeIf(String::isNotBlank) ?: blocks.orEmpty().mapNotNull { item ->
                    val block = item as? JsonObject
                    block?.takeIf { it.str("type") == "text" }?.str("text")
                }.joinToString("\n")
                JsonObject(container.orEmpty() + ("text" to JsonPrimitive(text)))
            }
            return results + listOfNotNull(
                parseUserPayload(
                    id, seq, createdAt, localId, invokedAt, scheduledAt,
                    deliveryMode, deliveryState, sentFrom, userContent, maxChars,
                ),
            )
        }
        if (blocks != null && container?.get("data") == null && blocks.any { it.isToolBlock() }) {
            val parsed = assistantBlocks(messageId, seq, createdAt, blocks, maxChars, container?.str("model"))
            val text = container?.str("text")?.trim().orEmpty()
            if (text.isEmpty() || parsed.any { it.kind == "message" && it.text == bound(text, maxChars) }) return parsed
            return parsed + HapiMessage("$messageId:text", seq, "agent", bound(text, maxChars), createdAt)
        }

        return parseAgentPayload(id, seq, createdAt, payload, maxChars)
    }

    private fun JsonElement.isToolBlock(): Boolean = when ((this as? JsonObject)?.str("type")) {
        "tool_use", "tool_result" -> true
        else -> false
    }

    private fun unwrapRoleEnvelope(element: JsonElement): JsonObject? {
        val obj = parseEmbeddedObject(element) ?: return null
        if (obj.str("role") != null && obj.containsKey("content")) return obj
        val nested = obj["content"] as? JsonObject ?: return null
        for (candidate in listOf(
            nested["message"],
            (nested["data"] as? JsonObject)?.get("message"),
            (nested["payload"] as? JsonObject)?.get("message"),
        )) {
            val inner = candidate as? JsonObject ?: continue
            if (inner.str("role") != null && inner.containsKey("content")) return inner
        }
        return null
    }

    private fun parseUserPayload(
        id: String,
        seq: Long,
        createdAt: Long,
        localId: String?,
        invokedAt: Long?,
        scheduledAt: Long?,
        deliveryMode: String?,
        deliveryState: String?,
        sentFrom: String?,
        payload: JsonElement?,
        maxChars: Int,
    ): HapiMessage? {
        var attachments: List<HapiAttachment> = emptyList()
        val text = when (payload) {
            is JsonPrimitive -> payload.contentOrNull.orEmpty()
            is JsonObject -> {
                attachments = parseAttachments(payload["attachments"] as? JsonArray)
                payload.str("text") ?: extractBlocks(payload["content"]).ifBlank { compactJson(payload, maxChars) }
            }
            is JsonArray -> extractBlocks(payload).ifBlank { compactJson(payload, maxChars) }
            null -> ""
        }.trim()
        if (text.isBlank() && attachments.isEmpty()) return null
        val isCliEcho = sentFrom == "cli" && (
            text.contains("<command-name>") ||
                text.contains("<local-command-stdout>") ||
                text.contains("<command-args>")
            )
        val isReceipt = sentFrom == "hapi-system" && text.startsWith("[hapi receipt]")
        val kind = when {
            isReceipt -> "event"
            isCliEcho -> "cli"
            else -> "message"
        }
        val eventType = if (isReceipt) "receipt" else null
        return HapiMessage(
            id = id,
            seq = seq,
            role = "user",
            text = bound(text, maxChars),
            createdAt = createdAt,
            kind = kind,
            localId = localId,
            invokedAt = invokedAt,
            scheduledAt = scheduledAt,
            deliveryMode = deliveryMode,
            deliveryState = deliveryState,
            attachments = attachments,
            eventType = eventType,
        )
    }

    private fun parseAttachments(arr: JsonArray?): List<HapiAttachment> {
        if (arr == null) return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("id") ?: return@mapNotNull null
            val filename = obj.str("filename") ?: return@mapNotNull null
            val mimeType = obj.str("mimeType") ?: return@mapNotNull null
            val size = obj.long("size") ?: return@mapNotNull null
            val path = obj.str("path") ?: return@mapNotNull null
            HapiAttachment(id = id, filename = filename, mimeType = mimeType, size = size, path = path)
        }
    }

    private fun parseAgentPayload(
        id: String,
        seq: Long,
        createdAt: Long,
        payload: JsonElement?,
        maxChars: Int,
    ): List<HapiMessage> {
        if (payload == null) return emptyList()
        if (payload is JsonPrimitive) {
            val txt = payload.contentOrNull.orEmpty().trim()
            if (txt.isBlank()) return emptyList()
            return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt))
        }
        if (payload is JsonArray) {
            val txt = extractBlocks(payload).trim()
            if (txt.isBlank()) return emptyList()
            return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt))
        }
        val obj = payload as? JsonObject ?: return emptyList()
        val directText = obj.str("text")
        if (!directText.isNullOrBlank() && obj["data"] == null) {
            return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(directText.trim(), maxChars), createdAt = createdAt))
        }
        val type = obj.str("type").orEmpty()
        val data = obj["data"] as? JsonObject

        return when {
            type == "event" -> parseEventPayload(id, seq, createdAt, data ?: obj, maxChars)
            type == "codex" && data != null -> parseCodexData(id, seq, createdAt, data, maxChars)
            type == "output" && data != null -> parseOutputData(id, seq, createdAt, data, maxChars)
            type == "result" -> {
                val res = (obj.str("result") ?: data?.str("result")).orEmpty().trim()
                if (res.isBlank()) emptyList()
                else listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(res, maxChars), createdAt = createdAt))
            }
            data != null -> parseCodexData(id, seq, createdAt, data, maxChars)
            else -> {
                val txt = extractBlocks(obj["content"]).trim()
                if (txt.isBlank()) emptyList()
                else listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt))
            }
        }
    }

    private fun parseEventPayload(
        id: String,
        seq: Long,
        createdAt: Long,
        data: JsonObject,
        maxChars: Int,
    ): List<HapiMessage> {
        val evType = data.str("type") ?: data.str("event") ?: return emptyList()
        val msg = when (evType) {
            "switch" -> {
                val mode = data.str("mode") ?: "remote"
                if (mode == "local") HapiL10n.tr("已切回终端本地模式", "Switched to local terminal")
                else HapiL10n.tr("已切换到远程控制模式", "Switched to remote mode")
            }
            "title-changed" -> {
                val title = data.str("title").orEmpty()
                if (title.isBlank()) "" else HapiL10n.tr("会话标题已更新：$title", "Title changed: $title")
            }
            "compact", "context_compacted" -> HapiL10n.tr("上下文已压缩", "Context compacted")
            "compact-summary" -> data.str("summary")?.takeIf { it.isNotBlank() }
                ?.let { HapiL10n.tr("压缩摘要：${it.take(180)}", "Summary: ${it.take(180)}") }
                ?: HapiL10n.tr("上下文已压缩", "Context compacted")
            "microcompact" -> {
                val saved = data.long("tokensSaved")
                if (saved != null) HapiL10n.tr("轻量压缩 · 节省 $saved tokens", "Microcompacted · saved $saved tokens")
                else HapiL10n.tr("上下文已轻量压缩", "Context microcompacted")
            }
            "turn-duration" -> {
                val ms = data.long("durationMs") ?: 0L
                val sec = ms / 1000.0
                val label = if (sec >= 60) "${(sec / 60).toInt()}m ${(sec % 60).toInt()}s" else "${String.format(java.util.Locale.ROOT, "%.1f", sec)}s"
                HapiL10n.tr("本轮耗时 $label", "Turn finished in $label")
            }
            "limit-reached" -> HapiL10n.tr("已达额度上限", "Usage limit reached")
            "limit-warning" -> {
                val pct = ((data["utilization"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()?.times(100))?.toInt()
                if (pct != null) HapiL10n.tr("额度提醒：$pct%", "Usage warning: $pct%")
                else HapiL10n.tr("额度提醒", "Usage warning")
            }
            "api-error" -> data.str("message") ?: (data["error"] as? JsonPrimitive)?.contentOrNull ?: HapiL10n.tr("API 调用异常，正在重试", "API error, retrying")
            "error" -> data.str("message") ?: HapiL10n.tr("执行出错", "Execution error")
            "recap" -> data.str("text").orEmpty()
            "ready" -> ""
            else -> data.str("message") ?: data.str("text") ?: ""
        }.trim()
        if (msg.isBlank()) return emptyList()
        return listOf(
            HapiMessage(
                id = id, seq = seq, role = "agent", text = bound(msg, maxChars),
                createdAt = createdAt, kind = "event", eventType = evType,
            ),
        )
    }

    private fun parseCodexData(
        id: String,
        seq: Long,
        createdAt: Long,
        data: JsonObject,
        maxChars: Int,
    ): List<HapiMessage> {
        when (val dataType = data.str("type").orEmpty()) {
            "token_count" -> {
                val info = data["info"] as? JsonObject ?: return emptyList()
                val last = (info["last"] as? JsonObject) ?: (info["last_token_usage"] as? JsonObject)
                val total = (info["total"] as? JsonObject) ?: (info["total_token_usage"] as? JsonObject)
                val used = last?.long("context_tokens")
                    ?: last?.long("input_tokens")
                    ?: total?.long("context_tokens")
                    ?: total?.long("input_tokens")
                val window = info.long("modelContextWindow")
                    ?: info.long("model_context_window")
                    ?: info.long("context_window")
                    ?: last?.long("modelContextWindow")
                if (used == null && window == null) return emptyList()
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent", text = "", createdAt = createdAt,
                        kind = "usage", usageContextTokens = used, usageContextWindow = window,
                    ),
                )
            }
            "round-summary" -> return emptyList()
            "context_compacted", "compact-summary" -> return parseEventPayload(id, seq, createdAt, data, maxChars)
            "error" -> {
                val msg = data.str("message").orEmpty().trim()
                if (msg.isBlank()) return emptyList()
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent", text = bound(msg, maxChars),
                        createdAt = createdAt, kind = "event", eventType = "error",
                    ),
                )
            }
            "result" -> {
                val txt = (data.str("result") ?: data.str("resultSummary")).orEmpty().trim()
                if (txt.isBlank()) return emptyList()
                return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt))
            }
            "message" -> {
                val txt = (data.str("message") ?: data.str("text")).orEmpty().trim()
                if (txt.isBlank()) return emptyList()
                return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt))
            }
            "reasoning", "thinking" -> {
                val thought = (data.str("message") ?: data.str("text")).orEmpty().trim()
                if (thought.isBlank()) return emptyList()
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent", text = bound(thought, maxChars),
                        createdAt = createdAt, kind = "thinking",
                    ),
                )
            }
            "tool-call" -> {
                val name = data.str("name") ?: "tool"
                val callId = data.str("callId") ?: data.str("call_id") ?: data.str("id")
                val inputObj = data["input"] as? JsonObject
                val title = data.str("nativeTitle") ?: data.str("title") ?: data.str("description")
                val detail = inputObj?.str("description")
                    ?: inputObj?.str("command")
                    ?: inputObj?.str("file_path")
                    ?: inputObj?.str("path")
                    ?: inputObj?.str("query")
                    ?: inputObj?.str("pattern")
                    ?: title
                    ?: data["input"]?.let { compactJson(it, 180) }
                    ?: ""
                val flatDetail = detail.replace(Regex("\\s+"), " ").trim()
                val summary = if (flatDetail.isNotBlank()) "[$name] ${flatDetail.take(180)}" else "[$name]"
                val fullInput = when {
                    inputObj?.str("command") != null -> inputObj.str("command").orEmpty()
                    data["input"] != null -> formatJsonOrText(data["input"]!!, maxChars)
                    else -> ""
                }
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent", text = summary, createdAt = createdAt,
                        kind = "tool", toolCallId = callId, toolName = name, toolTitle = title ?: flatDetail.take(80),
                        toolInput = fullInput, toolInputJson = inputObj,
                    ),
                )
            }
            "tool-call-result" -> {
                val callId = data.str("callId") ?: data.str("call_id") ?: data.str("id")
                val out = data["output"]
                val exitCode = (out as? JsonObject)?.int("exit_code") ?: (out as? JsonObject)?.int("exitCode")
                val preview = extractToolOutput(out).trim()
                val isError = data.bool("is_error") == true || data.bool("isError") == true || (exitCode != null && exitCode != 0)
                val formatted = if (preview.isNotBlank()) {
                    bound(if (isError) "${HapiL10n.tr("[错误]", "[Error]")} $preview" else preview, maxChars)
                } else ""
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent", text = formatted, createdAt = createdAt,
                        kind = "tool_result", toolCallId = callId,
                        toolOutput = bound(preview, maxChars), toolExitCode = exitCode, toolIsError = isError,
                    ),
                )
            }
            "generated-image" -> {
                val fileName = data.str("fileName") ?: data.str("file_name") ?: "image"
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent",
                        text = HapiL10n.tr("生成图片：$fileName（可在网页视图查看）", "Generated image: $fileName (view in Web mode)"),
                        createdAt = createdAt, kind = "event", eventType = "generated-image",
                    ),
                )
            }
            "plan", "plan_update" -> {
                val steps = (data["entries"] ?: data["items"] ?: data["steps"] ?: data["plan"] ?: data["update"]) as? JsonArray
                if (steps == null || steps.isEmpty()) return emptyList()
                val lines = steps.mapNotNull { s ->
                    val sObj = s as? JsonObject ?: return@mapNotNull null
                    val label = sObj.str("step") ?: sObj.str("content") ?: sObj.str("text") ?: sObj.str("title") ?: return@mapNotNull null
                    val st = (sObj.str("status") ?: sObj.str("state") ?: "pending").lowercase()
                    val mark = when (st) {
                        "completed", "done" -> "✓"
                        "in_progress", "running" -> "●"
                        else -> "○"
                    }
                    "$mark $label"
                }
                if (lines.isEmpty()) return emptyList()
                val planBody = lines.joinToString("\n")
                return listOf(
                    HapiMessage(
                        id = id, seq = seq, role = "agent",
                        text = "[update_plan] ${lines.first().take(120)}",
                        createdAt = createdAt, kind = "tool",
                        toolCallId = "plan:$id", toolName = "update_plan",
                        toolTitle = HapiL10n.tr("执行计划", "Plan"),
                        toolInput = "", toolOutput = planBody,
                    ),
                )
            }
            else -> {
                // Unknown codex event types drop silently unless they carry a nested message
                if (dataType.isNotEmpty()) return emptyList()
            }
        }
        val nestedMsg = data["message"]
        if (nestedMsg is JsonObject) {
            val fromBlocks = extractBlocks(nestedMsg["content"])
            if (fromBlocks.isNotBlank()) {
                return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(fromBlocks, maxChars), createdAt = createdAt))
            }
        } else if (nestedMsg is JsonPrimitive) {
            nestedMsg.contentOrNull?.takeIf { it.isNotBlank() }?.let {
                return listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(it, maxChars), createdAt = createdAt))
            }
        }
        val fallback = (data.str("text") ?: data.str("resultSummary") ?: extractBlocks(data["content"])).trim()
        return if (fallback.isBlank()) emptyList()
        else listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(fallback, maxChars), createdAt = createdAt))
    }

    private fun toolResult(
        id: String, seq: Long, createdAt: Long, block: JsonObject, maxChars: Int, output: JsonElement? = null,
    ): HapiMessage {
        val raw = output ?: block["content"]
        val preview = extractToolOutput(raw).trim()
        val exit = (raw as? JsonObject)?.let { it.int("exit_code") ?: it.int("exitCode") }
        val error = block.bool("is_error") == true || block.bool("isError") == true || (exit != null && exit != 0)
        val label = if (error && preview.isNotEmpty()) HapiL10n.tr("[错误] ", "[Error] ") else ""
        return HapiMessage(
            id = id, seq = seq, role = "agent", text = bound(label + preview, maxChars), createdAt = createdAt,
            kind = "tool_result", toolCallId = block.str("tool_use_id"), toolOutput = bound(preview, maxChars),
            toolExitCode = exit, toolIsError = error,
        )
    }

    private fun assistantBlocks(
        id: String, seq: Long, createdAt: Long, content: JsonArray, maxChars: Int, model: String?,
    ): List<HapiMessage> {
        val out = mutableListOf<HapiMessage>()
        content.forEachIndexed { idx, item ->
            val block = item as? JsonObject ?: return@forEachIndexed
            val blockId = if (idx == 0) id else "$id:$idx"
            when (block.str("type")) {
                "text" -> {
                    val txt = block.str("text").orEmpty().trim()
                    if (txt.isNotBlank()) {
                        out += HapiMessage(id = blockId, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt, model = model)
                    }
                }
                "thinking" -> {
                    val txt = block.str("thinking").orEmpty().trim()
                    if (txt.isNotBlank()) {
                        out += HapiMessage(id = blockId, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt, kind = "thinking", model = model)
                    }
                }
                "tool_result" -> out += toolResult(blockId, seq, createdAt, block, maxChars)
                "tool_use" -> {
                    val toolName = block.str("name") ?: "tool"
                    val callId = block.str("id") ?: blockId
                    val inputObj = block["input"] as? JsonObject
                    val desc = inputObj?.str("description")
                        ?: inputObj?.str("command")
                        ?: inputObj?.str("file_path")
                        ?: inputObj?.str("pattern")
                        ?: inputObj?.str("query")
                        ?: block["input"]?.let { compactJson(it, 160) }
                        ?: ""
                    val flat = desc.replace(Regex("\\s+"), " ").trim()
                    val fullInput = when {
                        inputObj?.str("command") != null -> inputObj.str("command").orEmpty()
                        block["input"] != null -> formatJsonOrText(block["input"]!!, maxChars)
                        else -> ""
                    }
                    out += HapiMessage(
                        id = blockId, seq = seq, role = "agent",
                        text = if (flat.isNotBlank()) "[$toolName] ${flat.take(180)}" else "[$toolName]",
                        createdAt = createdAt, kind = "tool",
                        toolCallId = callId, toolName = toolName,
                        toolTitle = flat.take(80),
                        toolInput = fullInput, toolInputJson = inputObj, model = model,
                    )
                }
            }
        }
        return out
    }

    private fun parseOutputData(
        id: String,
        seq: Long,
        createdAt: Long,
        data: JsonObject,
        maxChars: Int,
    ): List<HapiMessage> {
        if (data.bool("isMeta") == true || data.bool("isCompactSummary") == true) return emptyList()
        val dataType = data.str("type").orEmpty()
        if (dataType == "rate_limit_event" || dataType == "tool_progress") return emptyList()

        return when (dataType) {
            "assistant" -> {
                val message = data["message"] as? JsonObject ?: return emptyList()
                val model = message.str("model") ?: data.str("model")
                val out = mutableListOf<HapiMessage>()
                val usage = message["usage"] as? JsonObject
                if (usage != null) {
                    val used = (usage.long("input_tokens") ?: 0L) +
                        (usage.long("cache_read_input_tokens") ?: 0L) +
                        (usage.long("cache_creation_input_tokens") ?: 0L)
                    val window = usage.long("context_window")
                    if (used > 0L) {
                        out += HapiMessage(
                            id = "$id:usage", seq = seq, role = "agent", text = "",
                            createdAt = createdAt, kind = "usage",
                            usageContextTokens = used, usageContextWindow = window, model = model,
                        )
                    }
                }
                val content = message["content"]
                when (content) {
                    is JsonPrimitive -> {
                        val txt = content.contentOrNull.orEmpty().trim()
                        if (txt.isNotBlank()) {
                            out += HapiMessage(id = id, seq = seq, role = "agent", text = bound(txt, maxChars), createdAt = createdAt, model = model)
                        }
                    }
                    is JsonArray -> out += assistantBlocks(id, seq, createdAt, content, maxChars, model)
                    else -> {}
                }
                out
            }
            "user" -> {
                val message = data["message"] as? JsonObject ?: return emptyList()
                val content = message["content"] as? JsonArray ?: return emptyList()
                val out = mutableListOf<HapiMessage>()
                val toolUseResult = data["toolUseResult"]?.takeUnless { it is JsonNull }?.takeIf {
                    content.count { (it as? JsonObject)?.str("type") == "tool_result" } == 1
                }
                content.forEachIndexed { idx, item ->
                    val block = item as? JsonObject ?: return@forEachIndexed
                    val blockId = if (idx == 0) id else "$id:$idx"
                    when (block.str("type")) {
                        "tool_result" -> out += toolResult(blockId, seq, createdAt, block, maxChars, toolUseResult)
                        "text" -> {
                            val txt = block.str("text").orEmpty().trim()
                            if (txt.isNotBlank()) {
                                val isSidechain = data.bool("isSidechain") == true
                                out += HapiMessage(
                                    id = blockId, seq = seq,
                                    role = if (isSidechain) "agent" else "user",
                                    text = bound(txt, maxChars),
                                    createdAt = createdAt,
                                    kind = if (isSidechain) "thinking" else "message",
                                )
                            }
                        }
                    }
                }
                out
            }
            "system" -> {
                val sub = data.str("subtype").orEmpty()
                if (sub !in setOf("api_error", "turn_duration", "microcompact_boundary", "compact_boundary", "away_summary")) {
                    return emptyList()
                }
                val synthetic = JsonObject(data.toMutableMap().apply {
                    put("type", JsonPrimitive(when (sub) {
                        "api_error" -> "api-error"
                        "turn_duration" -> "turn-duration"
                        "microcompact_boundary" -> "microcompact"
                        "compact_boundary" -> "compact"
                        "away_summary" -> "recap"
                        else -> sub
                    }))
                    if (sub == "away_summary" && data.str("content") != null) {
                        put("text", JsonPrimitive(data.str("content")!!))
                    }
                })
                parseEventPayload(id, seq, createdAt, synthetic, maxChars)
            }
            "summary" -> {
                val s = data.str("summary").orEmpty().trim()
                if (s.isBlank()) emptyList()
                else listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(s, maxChars), createdAt = createdAt, kind = "event", eventType = "summary"))
            }
            "agy_message" -> {
                val raw = data.str("content").orEmpty()
                val cleaned = raw.replace(agyTaskTrailerRegex, "").trim()
                if (cleaned.isBlank()) return emptyList()
                val model = data.str("model")
                if (cleaned.startsWith("Inside the task-")) {
                    return listOf(
                        HapiMessage(
                            id = id, seq = seq, role = "agent",
                            text = "[TaskLog] ${cleaned.lineSequence().first().take(120)}",
                            createdAt = createdAt, kind = "tool",
                            toolCallId = id, toolName = "TaskLog",
                            toolTitle = cleaned.lineSequence().first().take(80),
                            toolOutput = bound(cleaned, maxChars), model = model,
                        ),
                    )
                }
                listOf(HapiMessage(id = id, seq = seq, role = "agent", text = bound(cleaned, maxChars), createdAt = createdAt, model = model))
            }
            "agy_tool_action" -> {
                val rawName = data.str("name") ?: "tool"
                val canonical = canonicalizeToolName(rawName)
                val callId = data.str("toolUseId") ?: id
                val isError = rawName == "ERROR_MESSAGE" || data.bool("isError") == true || data.bool("is_error") == true
                val rawArgs = data["input"] ?: data["args"] ?: data["arguments"]
                val inputObj = (rawArgs as? JsonObject)?.let(::translateAgyArgs)
                val summaryDetail = inputObj?.str("command")
                    ?: inputObj?.str("file_path")
                    ?: inputObj?.str("query")
                    ?: inputObj?.str("pattern")
                    ?: data.str("description")
                    ?: data.str("title")
                    ?: rawArgs?.let { compactJson(it, 160) }
                    ?: ""
                val flat = summaryDetail.replace(Regex("\\s+"), " ").trim()
                val rawOutput = data["output"]?.takeUnless { it is JsonNull } ?: data["result"]?.takeUnless { it is JsonNull }
                val outputText = extractToolOutput(rawOutput).replace(agyTaskTrailerRegex, "").trim()
                val inputText = when {
                    inputObj?.str("command") != null -> inputObj.str("command").orEmpty()
                    rawArgs != null -> formatJsonOrText(rawArgs, maxChars)
                    else -> ""
                }
                listOf(
                    HapiMessage(
                        id = "$id:call", seq = seq, role = "agent",
                        text = if (flat.isNotBlank()) "[$canonical] ${flat.take(180)}" else "[$canonical]",
                        createdAt = createdAt, kind = "tool",
                        toolCallId = callId, toolName = canonical,
                        toolTitle = flat.take(80),
                        toolInput = inputText, toolInputJson = inputObj,
                        toolOutput = bound(outputText, maxChars).takeIf { rawOutput != null },
                        toolIsError = isError,
                    ),
                )
            }
            else -> parseCodexData(id, seq, createdAt, data, maxChars)
        }
    }

    private fun canonicalizeToolName(raw: String): String = when (raw) {
        "run_command" -> "Bash"
        "view_file", "read_file" -> "Read"
        "write_to_file", "write_file" -> "Write"
        "replace_file_content", "edit_file" -> "Edit"
        "grep_search" -> "Grep"
        "list_dir" -> "LS"
        "SYSTEM_MESSAGE" -> "AsyncTask"
        "ERROR_MESSAGE" -> "Error"
        else -> raw
    }

    private fun translateAgyArgs(raw: JsonObject): JsonObject {
        val mapped = LinkedHashMap<String, JsonElement>(raw.size)
        raw.forEach { (k, v) ->
            val targetKey = when (k) {
                "CommandLine" -> "command"
                "TargetFile", "Path" -> "file_path"
                "TargetContent", "Target" -> "old_string"
                "ReplacementContent", "Replacement" -> "new_string"
                "CodeContent", "Content" -> "content"
                else -> k
            }
            mapped[targetKey] = v
        }
        return JsonObject(mapped)
    }

    private fun extractToolOutput(out: JsonElement?): String = when (out) {
        is JsonPrimitive -> out.contentOrNull.orEmpty()
        is JsonObject -> {
            val stdout = out.str("stdout")
            val stderr = out.str("stderr")
            when {
                !stdout.isNullOrBlank() && !stderr.isNullOrBlank() -> "$stdout\n$stderr"
                !stdout.isNullOrBlank() -> stdout
                !out.str("output").isNullOrBlank() -> out.str("output").orEmpty()
                !out.str("result").isNullOrBlank() -> out.str("result").orEmpty()
                !stderr.isNullOrBlank() -> stderr
                !out.str("error").isNullOrBlank() -> out.str("error").orEmpty()
                else -> extractBlocks(out["content"]).ifBlank { compactJson(out, 2000) }
            }
        }
        is JsonArray -> extractBlocks(out)
        null -> ""
    }

    private fun parseEmbeddedObject(element: JsonElement?): JsonObject? = when (element) {
        is JsonObject -> element
        is JsonPrimitive -> element.contentOrNull?.let { raw ->
            runCatching { json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        }
        else -> null
    }

    private fun extractBlocks(element: JsonElement?): String {
        if (element == null) return ""
        if (element is JsonPrimitive) return element.contentOrNull.orEmpty()
        if (element !is JsonArray) return ""
        val parts = mutableListOf<String>()
        for (item in element) {
            val block = item as? JsonObject ?: continue
            when (block.str("type")) {
                "text" -> block.str("text")?.takeIf { it.isNotBlank() }?.let(parts::add)
                "tool_use" -> {
                    val toolName = block.str("name") ?: "tool"
                    val input = block["input"]?.let { compactJson(it, 120) }.orEmpty()
                    parts.add("[tool:$toolName] $input".trim())
                }
                "tool_result" -> {
                    val preview = extractBlocks(block["content"]).ifBlank {
                        (block["content"] as? JsonPrimitive)?.contentOrNull.orEmpty()
                    }.take(160)
                    if (preview.isNotBlank()) parts.add("[result] $preview")
                }
            }
        }
        return parts.joinToString("\n")
    }

    fun extractContextUsage(messages: List<HapiMessage>, session: HapiSession? = null): Pair<Long, Long>? {
        val latest = messages.lastOrNull { it.kind == "usage" && (it.usageContextTokens ?: 0L) > 0L }
        val used = latest?.usageContextTokens ?: session?.contextUsedTokens
        val window = latest?.usageContextWindow ?: session?.contextWindowTokens
        if (used != null && used > 0L && window != null && window > 0L) {
            return used to window
        }
        return null
    }

    fun extractQueuedMessages(messages: List<HapiMessage>): List<HapiQueuedMessage> =
        messages.filter {
            it.role.equals("user", ignoreCase = true) &&
                it.kind == "message" &&
                it.invokedAt == null &&
                (it.scheduledAt != null || it.deliveryState == "indeterminate")
        }.map {
            HapiQueuedMessage(
                id = it.id,
                localId = it.localId,
                text = it.text,
                createdAt = it.createdAt,
                scheduledAt = it.scheduledAt,
                deliveryMode = it.deliveryMode,
                deliveryState = it.deliveryState,
            )
        }

    fun parseSlashCommands(root: JsonObject): List<HapiSlashCommand> {
        val arr = (root["commands"] ?: root["skills"] ?: root["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.contentOrNull?.takeIf(String::isNotBlank)?.let {
                    HapiSlashCommand(name = it.trimStart('/', '$'))
                }
                is JsonObject -> {
                    val name = (elem.str("name") ?: elem.str("command") ?: elem.str("id"))
                        ?.trimStart('/', '$')
                        ?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                    HapiSlashCommand(
                        name = name,
                        description = elem.str("description").orEmpty(),
                        source = elem.str("source") ?: "command",
                    )
                }
                else -> null
            }
        }
    }

    fun parseScratchlist(root: JsonObject): List<HapiScratchlistEntry> {
        val arr = root["entries"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val id = obj.str("entryId") ?: obj.str("id") ?: return@mapNotNull null
            HapiScratchlistEntry(
                entryId = id,
                text = obj.str("text").orEmpty(),
                createdAt = obj.long("createdAt") ?: 0L,
                updatedAt = obj.long("updatedAt") ?: 0L,
            )
        }
    }

    fun parseAgentAvailability(root: JsonObject): List<HapiAgentAvailability> {
        val arr = root["agents"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val agent = obj.str("agent") ?: return@mapNotNull null
            HapiAgentAvailability(
                agent = agent,
                available = obj.bool("available") == true,
                reason = obj.str("reason"),
            )
        }
    }

    fun parseDirectoryEntries(root: JsonObject): List<HapiDirectoryEntry> {
        val arr = root["entries"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val name = obj.str("name") ?: return@mapNotNull null
            HapiDirectoryEntry(
                name = name,
                type = obj.str("type") ?: "file",
                size = obj.long("size"),
                modified = obj.long("modified"),
                isGitRepo = obj.bool("isGitRepo") == true,
            )
        }
    }

    fun parseSessionFiles(root: JsonObject): List<HapiSessionFileEntry> {
        val arr = root["files"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            val obj = elem as? JsonObject ?: return@mapNotNull null
            val filePath = obj.str("filePath") ?: obj.str("path") ?: return@mapNotNull null
            val fileName = obj.str("fileName") ?: filePath.substringAfterLast('/')
            HapiSessionFileEntry(
                fileName = fileName,
                filePath = filePath,
                fullPath = obj.str("fullPath") ?: filePath,
                fileType = obj.str("fileType") ?: "file",
                size = obj.long("size"),
            )
        }
    }

    fun parseModelCatalog(root: JsonObject): List<String> {
        val arr = (root["models"] ?: root["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { elem ->
            when (elem) {
                is JsonPrimitive -> elem.contentOrNull?.takeIf(String::isNotBlank)
                is JsonObject -> elem.str("id") ?: elem.str("model") ?: elem.str("name")
                else -> null
            }
        }.distinct()
    }

    private fun bound(text: String, maxChars: Int): String =
        if (text.length > maxChars) text.take(maxChars) + "…" else text

    private fun formatJsonOrText(element: JsonElement, maxLen: Int): String = when (element) {
        is JsonPrimitive -> bound(element.contentOrNull.orEmpty(), maxLen)
        else -> bound(element.toString(), maxLen)
    }

    private fun compactJson(element: JsonElement, maxLen: Int): String {
        val raw = element.toString().replace(Regex("\\s+"), " ").trim()
        return if (raw.length > maxLen) raw.take(maxLen) + "…" else raw
    }

    internal fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    internal fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
    internal fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
    internal fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
}

// Pair before grouping so a result can update a call across narration or page boundaries.
// The list is rebuilt from the messages on every page merge. Never guess between parallel calls.
private fun pairToolResults(messages: List<HapiMessage>): List<HapiMessage?> {
    val ordered = if ((1 until messages.size).any { messages[it].seq < messages[it - 1].seq }) {
        messages.sortedBy { it.seq }
    } else messages
    val rows = ordered.toMutableList<HapiMessage?>()
    val pending = mutableMapOf<String, MutableSet<Int>>()
    val running = mutableSetOf<Int>()
    fun resolve(index: Int) {
        val msg = ordered[index]
        val callId = msg.toolCallId?.takeIf(String::isNotBlank)
        val target = if (callId != null) pending[callId]?.singleOrNull() else running.singleOrNull()
        if (target == null) {
            // An earlier page may not be loaded. Keep the output available in details only.
            val label = HapiL10n.tr("工具结果", "Tool result")
            rows[index] = msg.copy(kind = "tool", text = label, toolName = label, toolOutput = msg.toolOutput ?: msg.text)
            return
        }
        val call = ordered[target]
        rows[target] = call.copy(
            toolOutput = msg.toolOutput ?: msg.text,
            toolExitCode = msg.toolExitCode,
            toolIsError = msg.toolIsError,
        )
        running.remove(target)
        pending.remove(call.toolCallId)
        rows[index] = null
    }

    // Blocks within one envelope share a sequence. A result may precede its request.
    // Delay only unmatched named results, never across a new user turn or a new sequence.
    val deferred = mutableListOf<Int>()
    fun flushDeferred() {
        deferred.forEach(::resolve)
        deferred.clear()
    }
    for ((index, msg) in ordered.withIndex()) {
        if (deferred.isNotEmpty() && ordered[deferred.first()].seq != msg.seq) flushDeferred()
        val callId = msg.toolCallId?.takeIf(String::isNotBlank)
        when (msg.kind) {
            "tool" -> if (msg.toolOutput == null && !msg.toolIsError && msg.toolExitCode == null) {
                if (callId != null) pending.getOrPut(callId) { mutableSetOf() }.add(index)
                running.add(index)
            }
            "tool_result" -> if (callId != null && callId !in pending) deferred.add(index) else resolve(index)
            "usage", "meta", "thinking" -> Unit
            else -> {
                if (msg.role.equals("user", ignoreCase = true) && msg.kind != "event") {
                    flushDeferred()
                    pending.clear()
                }
                running.clear()
            }
        }
    }
    flushDeferred()
    return rows
}

internal fun buildRichHapiTimeline(messages: List<HapiMessage>): List<HapiRichTimelineItem> {
    val result = mutableListOf<HapiRichTimelineItem>()
    val pendingThoughts = mutableListOf<HapiMessage>()
    val pendingTools = mutableListOf<HapiToolCallItem>()
    var toolCount = 0

    fun flushTools() {
        if (pendingTools.isNotEmpty() || pendingThoughts.isNotEmpty()) {
            val anchor = pendingTools.firstOrNull()?.seq ?: pendingThoughts.first().seq
            val count = pendingTools.size + pendingThoughts.size
            val key = "tg:$anchor:$count:${pendingTools.lastOrNull()?.id ?: pendingThoughts.last().id}"
            result += HapiRichTimelineItem.ToolGroup(
                key = key,
                tools = pendingTools.toList(),
                thoughts = pendingThoughts.toList(),
            )
            pendingTools.clear()
            pendingThoughts.clear()
        }
    }

    for (msg in pairToolResults(messages)) {
        if (msg == null) continue
        if (msg.kind == "usage" || msg.kind == "meta") continue
        when {
            msg.role.equals("user", ignoreCase = true) && msg.kind == "event" -> {
                flushTools()
                result += HapiRichTimelineItem.EventChip(msg)
            }
            msg.role.equals("user", ignoreCase = true) -> {
                flushTools()
                result += HapiRichTimelineItem.UserMessage(msg)
            }
            msg.kind == "thinking" -> {
                pendingThoughts += msg
            }
            msg.kind == "tool" -> {
                val rawName = msg.toolName ?: "tool"
                val canonical = when (rawName.lowercase()) {
                    "bash", "shell", "exec", "run_command" -> "bash"
                    "read", "view_file", "read_file" -> "Read"
                    "edit", "replace_file_content", "edit_file" -> "Edit"
                    "write", "write_to_file", "write_file" -> "Write"
                    "grep", "grep_search" -> "Grep"
                    "ls", "list_dir" -> "LS"
                    else -> rawName
                }
                val inputJson = msg.toolInputJson
                val diffOld = inputJson?.let { obj -> (obj["old_string"] ?: obj["oldString"]) as? JsonPrimitive }?.contentOrNull
                val diffNew = inputJson?.let { obj ->
                    (obj["new_string"] ?: obj["newString"] ?: if (canonical == "Write") obj["content"] else null) as? JsonPrimitive
                }?.contentOrNull
                val diffPath = inputJson?.let { obj -> (obj["file_path"] ?: obj["path"]) as? JsonPrimitive }?.contentOrNull
                val summary = msg.toolTitle?.takeIf { it.isNotBlank() }
                    ?: msg.text.removePrefix("[$rawName]").trim().ifBlank { canonical }
                val hasInlineOutput = msg.toolOutput != null || msg.toolExitCode != null
                val status = when {
                    msg.toolIsError || (msg.toolExitCode != null && msg.toolExitCode != 0) -> HapiToolCallStatus.ERROR
                    hasInlineOutput -> HapiToolCallStatus.COMPLETED
                    else -> HapiToolCallStatus.RUNNING
                }
                val item = HapiToolCallItem(
                    id = msg.id.ifBlank { "tool:${msg.seq}:${toolCount}" },
                    callId = msg.toolCallId,
                    name = rawName,
                    canonicalName = canonical,
                    summary = summary,
                    inputText = msg.toolInput.orEmpty(),
                    inputJson = inputJson,
                    outputText = msg.toolOutput.orEmpty(),
                    exitCode = msg.toolExitCode,
                    status = status,
                    createdAt = msg.createdAt,
                    seq = msg.seq,
                    diffOldText = diffOld,
                    diffNewText = diffNew,
                    diffFilePath = diffPath,
                )
                // A pending call must stay visible without keeping its finished neighbours open.
                val wasRunning = pendingTools.lastOrNull()?.status == HapiToolCallStatus.RUNNING
                if (pendingTools.isNotEmpty() && wasRunning != (status == HapiToolCallStatus.RUNNING)) flushTools()
                pendingTools += item
                toolCount++
            }
            msg.kind == "event" -> {
                flushTools()
                result += HapiRichTimelineItem.EventChip(msg)
            }
            else -> {
                flushTools()
                result += HapiRichTimelineItem.AssistantMessage(msg)
            }
        }
    }
    flushTools()
    return result
}

// Only used by the standalone screen. The native host owns its own lazy timeline.
internal fun answeredHapiGroups(timeline: List<HapiRichTimelineItem>): Set<String> = buildSet {
    var answered = false
    for (item in timeline.asReversed()) {
        when (item) {
            is HapiRichTimelineItem.UserMessage -> answered = false
            is HapiRichTimelineItem.AssistantMessage -> if (item.message.text.isNotBlank()) answered = true
            is HapiRichTimelineItem.EventChip -> Unit
            is HapiRichTimelineItem.ToolGroup -> if (answered && item.tools.none { it.status == HapiToolCallStatus.RUNNING }) {
                add(item.key)
            }
        }
    }
}

internal data class HapiToolGroupCounts(
    val total: Int,
    val running: Int,
    val completed: Int,
    val failed: Int,
    val reasoning: Int,
)

internal fun HapiRichTimelineItem.ToolGroup.counts() = HapiToolGroupCounts(
    total = tools.size,
    running = tools.count { it.status == HapiToolCallStatus.RUNNING },
    completed = tools.count { it.status == HapiToolCallStatus.COMPLETED },
    failed = tools.count { it.status == HapiToolCallStatus.ERROR },
    reasoning = thoughts.size,
)

internal fun HapiToolGroupCounts.summary(answered: Boolean, chinese: Boolean): String {
    val main = when {
        running > 0 -> if (chinese) "工具执行中 $running/$total" else "$running of $total tools running"
        failed > 0 -> if (chinese) "工具调用 $total 次 · 失败 $failed 次" else "$total tools · $failed failed"
        answered && total > 0 -> if (chinese) "已调用工具 $total 次" else "Tools used ($total)"
        total > 0 -> if (chinese) "工具调用 $total 次" else "$total tool calls"
        else -> if (chinese) "思考过程 $reasoning 段" else "Reasoning ($reasoning)"
    }
    val details = buildList {
        if (running > 0 && failed > 0) add(if (chinese) "$failed 次失败" else "$failed failed")
        if (reasoning > 0 && total > 0) add(if (chinese) "思考 $reasoning 段" else "$reasoning reasoning")
    }
    return listOf(main).plus(details).joinToString(" · ")
}

internal fun collectTimelineTools(timeline: List<HapiRichTimelineItem>): List<HapiToolCallItem> =
    timeline.filterIsInstance<HapiRichTimelineItem.ToolGroup>().flatMap { it.tools }
