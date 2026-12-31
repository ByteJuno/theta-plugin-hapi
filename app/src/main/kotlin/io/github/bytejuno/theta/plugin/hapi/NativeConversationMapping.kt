package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*

internal val HapiSession.terminalOwned get() = active && controlledByUser && !concurrentClients
internal val HapiSession.canChat get() = !readOnly && !archived && !terminalOwned

internal fun HapiSession?.allowsWeb(expectedId: String) = this != null && id == expectedId && canChat

internal fun HapiPermissionRequest.answerPayload(answers: Map<String, List<String>>): JsonObject {
    val nested = tool.equals("request_user_input", ignoreCase = true)
    return buildJsonObject {
        for (question in questions) {
            val values = answers.getValue(question.id)
            require(values.isNotEmpty() && (question.multiSelect || values.size == 1))
            val picks = JsonArray(values.map(::JsonPrimitive))
            if (nested) put(question.id, buildJsonObject { put("answers", picks) })
            else put(question.question, picks)
        }
    }
}

internal fun HapiPermissionRequest.nativeApproval(
    label: (String, String) -> String,
    respond: suspend (String, JsonObject?) -> Unit,
): RemoteApproval {
    val form = isQuestion && questions.isNotEmpty()
    val choices = buildList {
        add(RemoteChoice("approved", if (form) label("提交回答", "Submit") else label("允许", "Allow"), primary = true))
        if (!form) add(RemoteChoice("approved_for_session", label("本会话允许", "Allow session")))
        add(RemoteChoice("denied", label("拒绝", "Deny"), reject = true))
        if (!form) add(RemoteChoice("abort", label("中止", "Abort"), reject = true))
    }
    return RemoteApproval(
        id = "$requestId:$instanceId:$createdAt", title = tool, detail = argumentsPreview, choices = choices,
        questions = if (!form) emptyList() else questions.map { q ->
            RemoteQuestion(q.id, listOf(q.header, q.question).filter(String::isNotBlank).joinToString("\n"),
                q.options.map { it.label }, q.multiSelect, q.options.map { it.description })
        },
    ) { decision, answers ->
        require(choices.any { it.id == decision })
        respond(decision, if (form && decision == "approved") answerPayload(answers) else null)
    }
}

internal fun List<HapiRichTimelineItem>.toNativeMessages(inspect: (Int) -> Unit): List<RemoteChatItem> {
    var index = 0
    fun HapiMessage.item(key: String, kind: RemoteChatKind) = RemoteChatItem(key, kind,
        (listOf(text) + attachments.map { it.filename }).filter(String::isNotBlank).joinToString("\n"),
        timestampMillis = createdAt)
    return flatMap { entry ->
        when (entry) {
            is HapiRichTimelineItem.UserMessage -> listOf(entry.message.item(entry.key, RemoteChatKind.USER))
            is HapiRichTimelineItem.AssistantMessage -> listOf(entry.message.item(entry.key, RemoteChatKind.ASSISTANT))
            is HapiRichTimelineItem.EventChip -> listOf(entry.message.item(entry.key, RemoteChatKind.NOTICE))
            is HapiRichTimelineItem.ToolGroup -> buildList {
                entry.thoughts.forEach { add(it.seq to it.item("thought:" + it.id, RemoteChatKind.REASONING)) }
                entry.tools.forEach { tool ->
                    val target = index++
                    val status = when (tool.status) {
                        HapiToolCallStatus.RUNNING -> RemoteToolState.RUNNING
                        HapiToolCallStatus.COMPLETED -> RemoteToolState.SUCCEEDED
                        HapiToolCallStatus.ERROR -> RemoteToolState.FAILED
                    }
                    add(tool.seq to RemoteChatItem("tool:" + tool.id, RemoteChatKind.TOOL,
                        tool.inputText.ifBlank { tool.summary }, tool.name, tool.outputText,
                        status, tool.createdAt, inspect = { inspect(target) }))
                }
            }.sortedBy { it.first }.map { it.second }
        }
    }
}

/** A resume can replace an ID. Revalidate both the owner and the destination before delivery. */
internal suspend fun deliverHapi(
    expectedId: String,
    current: () -> HapiSession?,
    resume: suspend (String) -> String,
    fetch: suspend (String) -> HapiSession,
    deliver: suspend (String) -> Unit,
): String {
    fun checked() = checkNotNull(current()?.takeIf { it.id == expectedId && it.canChat })
    val target = if (checked().active) expectedId else resume(expectedId).also { id ->
        currentCoroutineContext().ensureActive()
        checked()
        check(id.isNotBlank())
        val destination = fetch(id)
        check(destination.id == id && destination.canChat)
    }
    currentCoroutineContext().ensureActive()
    checked()
    deliver(target)
    return target
}
