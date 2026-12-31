package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.Tool
import io.github.bytejuno.thetacore.sdk.ToolEffect
import io.github.bytejuno.thetacore.sdk.ToolEnv
import io.github.bytejuno.thetacore.sdk.ToolResult
import io.github.bytejuno.thetacore.sdk.ToolRisk
import io.github.bytejuno.thetacore.sdk.ToolSpec
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal fun createHapiTools(client: HapiClient): List<Tool> = listOf(
    HapiListMachinesTool(client),
    HapiListSessionsTool(client),
    HapiReadSessionTool(client),
    HapiCreateSessionTool(client),
    HapiSendMessageTool(client),
    HapiRespondPermissionTool(client),
    HapiAbortSessionTool(client),
    HapiGitDiffTool(client),
    HapiManageSessionTool(client),
)

private abstract class BaseHapiTool(protected val client: HapiClient) : Tool {
    protected fun JsonObject.optString(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

    protected fun JsonObject.optInt(key: String): Int? =
        (this[key] as? JsonPrimitive)?.intOrNull

    protected fun JsonObject.optBool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull

    protected fun failure(error: Throwable, effect: ToolEffect = ToolEffect.NONE): ToolResult =
        ToolResult(
            text = error.message ?: "HAPI tool failed (${error.javaClass.simpleName}).",
            isError = true,
            effect = effect,
        )
}

private class HapiListMachinesTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_list_machines"
    override val spec = ToolSpec(
        name = id,
        description = "List connected HAPI runner machines and their online status.",
        inputSchema = buildJsonObject {
            put("type", "object")
            put("additionalProperties", false)
        },
        risk = ToolRisk.READ,
        idempotent = true,
        parallelSafe = true,
        timeoutMs = 20_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val machines = client.listMachines()
        val structured = buildJsonObject {
            put("count", machines.size)
            putJsonArray("machines") {
                machines.forEach { m ->
                    add(buildJsonObject {
                        put("id", m.id)
                        put("host", m.host)
                        put("active", m.active)
                        put("platform", m.platform)
                        put("activeAt", m.activeAt)
                    })
                }
            }
        }
        val summary = if (machines.isEmpty()) {
            "No HAPI runner machines found."
        } else {
            machines.joinToString("\n") { m ->
                val state = if (m.active) "online" else "offline"
                val plat = if (m.platform.isNotBlank()) " (${m.platform})" else ""
                "- ${m.host}$plat [$state] id=${m.id}"
            }
        }
        ToolResult(text = summary, structured = structured, effect = ToolEffect.NONE)
    } catch (error: Exception) {
        failure(error)
    }
}

private class HapiListSessionsTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_list_sessions"
    override val spec = ToolSpec(
        name = id,
        description = "List HAPI coding-agent sessions with status, workspace path, agent flavor, and pending permission requests.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("activeOnly") {
                    put("type", "boolean")
                    put("description", "When true, return only active sessions.")
                }
                putJsonObject("limit") {
                    put("type", "integer")
                    put("description", "Maximum number of sessions to return (1-50, default 20).")
                }
            }
            put("additionalProperties", false)
        },
        risk = ToolRisk.READ,
        idempotent = true,
        parallelSafe = true,
        timeoutMs = 20_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val activeOnly = args.optBool("activeOnly") ?: false
        val limit = (args.optInt("limit") ?: 20).coerceIn(1, 50)
        val sessions = client.listSessions(activeOnly = activeOnly, limit = limit)
        val structured = buildJsonObject {
            put("count", sessions.size)
            putJsonArray("sessions") {
                sessions.forEach { s -> add(sessionToJson(s)) }
            }
        }
        val summary = if (sessions.isEmpty()) {
            if (activeOnly) "No active HAPI sessions found." else "No HAPI sessions found."
        } else {
            sessions.joinToString("\n") { s ->
                val status = when {
                    s.pendingPermissions.isNotEmpty() -> "waiting-approval(${s.pendingPermissions.size})"
                    s.thinking -> "thinking"
                    s.active -> "active"
                    else -> "idle"
                }
                val agent = if (s.agent.isNotBlank()) " [${s.agent}]" else ""
                val path = if (s.path.isNotBlank()) " | ${s.path}" else ""
                "- ${s.name}$agent ($status)$path | id=${s.id}"
            }
        }
        ToolResult(text = summary, structured = structured, effect = ToolEffect.NONE)
    } catch (error: Exception) {
        failure(error)
    }
}

private class HapiReadSessionTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_read_session"
    override val spec = ToolSpec(
        name = id,
        description = "Read a HAPI session's current status, pending permission requests, and recent conversation messages.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "The HAPI session ID.")
                }
                putJsonObject("limit") {
                    put("type", "integer")
                    put("description", "Number of recent messages to fetch (1-50, default 15).")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("sessionId")) }
            put("additionalProperties", false)
        },
        risk = ToolRisk.READ,
        idempotent = true,
        parallelSafe = true,
        timeoutMs = 25_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        val limit = (args.optInt("limit") ?: 15).coerceIn(1, 50)
        val session = client.getSession(sessionId)
        val messages = client.listMessages(sessionId, limit = limit)
        val recent = messages.takeLast(limit)

        val structured = buildJsonObject {
            put("session", sessionToJson(session))
            putJsonArray("messages") {
                recent.forEach { m ->
                    add(buildJsonObject {
                        put("id", m.id)
                        put("seq", m.seq)
                        put("role", m.role)
                        put("text", m.text)
                        put("createdAt", m.createdAt)
                    })
                }
            }
        }

        val text = buildString {
            appendLine("Session: ${session.name} (${session.id})")
            appendLine("Status: active=${session.active}, thinking=${session.thinking}, agent=${session.agent.ifBlank { "unknown" }}")
            if (session.path.isNotBlank()) appendLine("Path: ${session.path}")
            if (session.pendingPermissions.isNotEmpty()) {
                appendLine("Pending permissions:")
                session.pendingPermissions.forEach { p ->
                    appendLine("  - requestId=${p.requestId} tool=${p.tool} args=${p.argumentsPreview}")
                }
            }
            if (recent.isEmpty()) {
                appendLine("Messages: (none)")
            } else {
                appendLine("Recent messages (${recent.size}):")
                recent.forEach { m ->
                    appendLine("[${m.role}] ${m.text}")
                }
            }
        }.trim()

        ToolResult(text = text, structured = structured, effect = ToolEffect.NONE)
    } catch (error: Exception) {
        failure(error)
    }
}

private class HapiCreateSessionTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_create_session"
    override val spec = ToolSpec(
        name = id,
        description = "Create a new remote coding-agent session on a HAPI runner machine, optionally sending an initial prompt.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("directory") {
                    put("type", "string")
                    put("description", "Working directory on the runner machine (falls back to plugin default directory if omitted).")
                }
                putJsonObject("machineId") {
                    put("type", "string")
                    put("description", "Runner machine ID (auto-selected when exactly one machine is online).")
                }
                putJsonObject("agent") {
                    put("type", "string")
                    put("description", "Agent flavor, e.g. claude, codex, gemini.")
                }
                putJsonObject("model") {
                    put("type", "string")
                    put("description", "Optional model identifier.")
                }
                putJsonObject("permissionMode") {
                    put("type", "string")
                    put("description", "Optional permission mode.")
                }
                putJsonObject("initialMessage") {
                    put("type", "string")
                    put("description", "Optional first prompt to send right after the session starts.")
                }
            }
            put("additionalProperties", false)
        },
        risk = ToolRisk.WRITE,
        idempotent = false,
        parallelSafe = false,
        timeoutMs = 35_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = client.spawnSession(
            machineId = args.optString("machineId"),
            directory = args.optString("directory"),
            agent = args.optString("agent"),
            model = args.optString("model"),
            permissionMode = args.optString("permissionMode"),
        )
        val initial = args.optString("initialMessage")
        val localId = if (initial != null) {
            client.sendMessage(sessionId = sessionId, text = initial)
        } else null
        val structured = buildJsonObject {
            put("sessionId", sessionId)
            if (localId != null) put("initialMessageLocalId", localId)
        }
        val summary = if (localId != null) {
            "Created HAPI session $sessionId and sent initial message (localId=$localId)."
        } else {
            "Created HAPI session $sessionId."
        }
        ToolResult(text = summary, structured = structured, effect = ToolEffect.APPLIED)
    } catch (error: Exception) {
        failure(error, effect = ToolEffect.UNKNOWN)
    }
}

private class HapiSendMessageTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_send_message"
    override val spec = ToolSpec(
        name = id,
        description = "Send a user message or follow-up instruction to a HAPI session.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "Target HAPI session ID.")
                }
                putJsonObject("text") {
                    put("type", "string")
                    put("description", "Instruction or message to send.")
                }
                putJsonObject("deliveryMode") {
                    put("type", "string")
                    put("description", "Optional delivery mode: default, queue, or steer.")
                }
                putJsonObject("resumeIfInactive") {
                    put("type", "boolean")
                    put("description", "If true, attempt to resume the session when inactive before sending.")
                }
            }
            putJsonArray("required") {
                add(JsonPrimitive("sessionId"))
                add(JsonPrimitive("text"))
            }
            put("additionalProperties", false)
        },
        risk = ToolRisk.WRITE,
        idempotent = false,
        parallelSafe = false,
        timeoutMs = 30_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        val text = args.optString("text")
            ?: return ToolResult(text = "Missing required parameter 'text'.", isError = true, effect = ToolEffect.NONE)
        val localId = client.sendMessage(
            sessionId = sessionId,
            text = text,
            deliveryMode = args.optString("deliveryMode"),
            resumeIfInactive = args.optBool("resumeIfInactive") ?: false,
        )
        ToolResult(
            text = "Message delivered to HAPI session $sessionId (localId=$localId). Call hapi_read_session later to inspect the reply.",
            structured = buildJsonObject {
                put("sessionId", sessionId)
                put("localId", localId)
                put("ok", true)
            },
            effect = ToolEffect.APPLIED,
        )
    } catch (error: Exception) {
        failure(error, effect = ToolEffect.UNKNOWN)
    }
}

private class HapiRespondPermissionTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_respond_permission"
    override val spec = ToolSpec(
        name = id,
        description = "Approve or deny a pending tool permission request in a HAPI session.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "Target HAPI session ID.")
                }
                putJsonObject("requestId") {
                    put("type", "string")
                    put("description", "Pending permission request ID from hapi_list_sessions or hapi_read_session.")
                }
                putJsonObject("decision") {
                    put("type", "string")
                    put("description", "Decision: approved, approved_for_session, denied, or abort.")
                }
            }
            putJsonArray("required") {
                add(JsonPrimitive("sessionId"))
                add(JsonPrimitive("requestId"))
                add(JsonPrimitive("decision"))
            }
            put("additionalProperties", false)
        },
        risk = ToolRisk.WRITE,
        idempotent = true,
        parallelSafe = false,
        timeoutMs = 20_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        val requestId = args.optString("requestId")
            ?: return ToolResult(text = "Missing required parameter 'requestId'.", isError = true, effect = ToolEffect.NONE)
        val decision = args.optString("decision")
            ?: return ToolResult(text = "Missing required parameter 'decision'.", isError = true, effect = ToolEffect.NONE)
        client.respondPermission(sessionId, requestId, decision)
        ToolResult(
            text = "Submitted permission decision '$decision' for request $requestId in session $sessionId.",
            structured = buildJsonObject {
                put("sessionId", sessionId)
                put("requestId", requestId)
                put("decision", decision)
                put("ok", true)
            },
            effect = ToolEffect.APPLIED,
        )
    } catch (error: Exception) {
        failure(error, effect = ToolEffect.UNKNOWN)
    }
}

private class HapiAbortSessionTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_abort_session"
    override val spec = ToolSpec(
        name = id,
        description = "Abort or interrupt the currently running turn in a HAPI session.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "Target HAPI session ID.")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("sessionId")) }
            put("additionalProperties", false)
        },
        risk = ToolRisk.WRITE,
        idempotent = true,
        parallelSafe = false,
        timeoutMs = 20_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        client.abortSession(sessionId)
        ToolResult(
            text = "Sent abort request to HAPI session $sessionId.",
            structured = buildJsonObject {
                put("sessionId", sessionId)
                put("ok", true)
            },
            effect = ToolEffect.APPLIED,
        )
    } catch (error: Exception) {
        failure(error, effect = ToolEffect.UNKNOWN)
    }
}

private class HapiGitDiffTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_git_diff"
    override val spec = ToolSpec(
        name = id,
        description = "Inspect Git status or a file's unified diff inside a HAPI session workspace.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "Target HAPI session ID.")
                }
                putJsonObject("path") {
                    put("type", "string")
                    put("description", "Optional workspace-relative file path to fetch its unified diff.")
                }
                putJsonObject("staged") {
                    put("type", "boolean")
                    put("description", "When path is set, fetch staged diff if true (default false).")
                }
            }
            putJsonArray("required") { add(JsonPrimitive("sessionId")) }
            put("additionalProperties", false)
        },
        risk = ToolRisk.READ,
        idempotent = true,
        parallelSafe = true,
        timeoutMs = 25_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        val path = args.optString("path")
        if (path != null) {
            val staged = args.optBool("staged") ?: false
            val diff = client.getGitDiffFile(sessionId, path, staged = staged)
            val body = buildString {
                appendLine("File: ${diff.filePath.ifBlank { path }} (+${diff.additions} -${diff.deletions})")
                diff.hunks.forEach { hunk ->
                    appendLine(hunk.header)
                    hunk.lines.take(200).forEach { line ->
                        val p = when (line.kind) {
                            HapiDiffLineKind.ADD -> "+"
                            HapiDiffLineKind.DELETE -> "-"
                            HapiDiffLineKind.CONTEXT -> " "
                            HapiDiffLineKind.META -> ""
                        }
                        appendLine("$p${line.text}")
                    }
                }
            }.trim().take(12_000)
            ToolResult(
                text = body.ifBlank { "No diff for $path." },
                structured = buildJsonObject {
                    put("path", diff.filePath.ifBlank { path })
                    put("additions", diff.additions)
                    put("deletions", diff.deletions)
                    put("staged", staged)
                    put("isBinary", diff.isBinary)
                },
                effect = ToolEffect.NONE,
            )
        } else {
            val status = client.getGitStatus(sessionId)
            val text = buildString {
                appendLine("Branch: ${status.branch.ifBlank { "HEAD" }} (staged=${status.staged.size}, unstaged=${status.unstaged.size})")
                if (status.staged.isNotEmpty()) {
                    appendLine("Staged:")
                    status.staged.forEach { f -> appendLine("  [${f.statusCode}] ${f.path} (+${f.additions} -${f.deletions})") }
                }
                if (status.unstaged.isNotEmpty()) {
                    appendLine("Unstaged:")
                    status.unstaged.forEach { f -> appendLine("  [${f.statusCode}] ${f.path} (+${f.additions} -${f.deletions})") }
                }
            }.trim()
            ToolResult(
                text = text,
                structured = buildJsonObject {
                    put("branch", status.branch)
                    put("stagedCount", status.staged.size)
                    put("unstagedCount", status.unstaged.size)
                },
                effect = ToolEffect.NONE,
            )
        }
    } catch (error: Exception) {
        failure(error)
    }
}

private class HapiManageSessionTool(client: HapiClient) : BaseHapiTool(client) {
    override val id = "hapi_manage_session"
    override val spec = ToolSpec(
        name = id,
        description = "Manage a HAPI session's lifecycle or metadata: rename, pin, archive, reopen, or switch to remote control.",
        inputSchema = buildJsonObject {
            put("type", "object")
            putJsonObject("properties") {
                putJsonObject("sessionId") {
                    put("type", "string")
                    put("description", "Target HAPI session ID.")
                }
                putJsonObject("action") {
                    put("type", "string")
                    put("description", "One of: rename, pin, archive, reopen, switch.")
                }
                putJsonObject("name") {
                    put("type", "string")
                    put("description", "New title when action=rename.")
                }
                putJsonObject("pinMode") {
                    put("type", "string")
                    put("description", "Pin mode when action=pin: none, project, or global.")
                }
            }
            putJsonArray("required") {
                add(JsonPrimitive("sessionId"))
                add(JsonPrimitive("action"))
            }
            put("additionalProperties", false)
        },
        risk = ToolRisk.WRITE,
        idempotent = true,
        parallelSafe = false,
        timeoutMs = 25_000L,
    )

    override suspend fun call(args: JsonObject, env: ToolEnv): ToolResult = try {
        val sessionId = args.optString("sessionId")
            ?: return ToolResult(text = "Missing required parameter 'sessionId'.", isError = true, effect = ToolEffect.NONE)
        val action = args.optString("action")?.lowercase()
            ?: return ToolResult(text = "Missing required parameter 'action'.", isError = true, effect = ToolEffect.NONE)
        var resultingSessionId = sessionId
        val msg = when (action) {
            "rename" -> {
                val name = args.optString("name")
                    ?: return ToolResult(text = "Missing 'name' for action=rename.", isError = true, effect = ToolEffect.NONE)
                client.renameSession(sessionId, name, titleLocked = true)
                "Renamed HAPI session $sessionId to '$name'."
            }
            "pin" -> {
                val mode = args.optString("pinMode") ?: "project"
                client.setSessionPin(sessionId, mode)
                "Updated pin mode of session $sessionId to '$mode'."
            }
            "archive" -> {
                client.archiveSession(sessionId)
                "Archived HAPI session $sessionId."
            }
            "reopen" -> {
                resultingSessionId = client.reopenSession(sessionId)
                if (resultingSessionId != sessionId) {
                    "Reopened HAPI session $sessionId (now active as $resultingSessionId)."
                } else {
                    "Reopened HAPI session $sessionId."
                }
            }
            "switch" -> {
                client.switchToRemote(sessionId)
                "Switched HAPI session $sessionId to remote control."
            }
            else -> return ToolResult(
                text = "Unsupported action '$action'. Expected rename, pin, archive, reopen, or switch.",
                isError = true,
                effect = ToolEffect.NONE,
            )
        }
        ToolResult(
            text = msg,
            structured = buildJsonObject {
                put("sessionId", resultingSessionId)
                put("action", action)
                put("ok", true)
            },
            effect = ToolEffect.APPLIED,
        )
    } catch (error: Exception) {
        failure(error, effect = ToolEffect.UNKNOWN)
    }
}

private fun sessionToJson(s: HapiSession): JsonObject = buildJsonObject {
    put("id", s.id)
    put("name", s.name)
    put("path", s.path)
    put("host", s.host)
    put("agent", s.agent)
    put("active", s.active)
    put("thinking", s.thinking)
    put("updatedAt", s.updatedAt)
    put("pendingPermissions", JsonArray(s.pendingPermissions.map { p ->
        buildJsonObject {
            put("requestId", p.requestId)
            put("tool", p.tool)
            put("arguments", p.argumentsPreview)
            put("createdAt", p.createdAt)
        }
    }))
}
