package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.RemoteChatKind
import io.github.bytejuno.thetacore.sdk.RemoteToolState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class StructuredSessionToolsTest {
    private fun parse(id: Int, role: String, content: String) = HapiJsonParser.parseSingleMessage(
        Json.parseToJsonElement(
            """{"id":"m$id","seq":$id,"localId":"local$id","content":{"role":"$role","content":$content}}""",
        ).jsonObject,
    )

    private val call = """{"type":"tool_use","id":"s1","name":"screen_capture","input":{"path":"a.png"}}"""
    private val result = """{"type":"tool_result","tool_use_id":"s1","content":[{"type":"text","text":"line one\nline two"}]}"""

    @Test fun rawBlocksBecomeOneInspectableToolAndSeparateReply() {
        val request = parse(1, "assistant", "[$call]")
        val response = parse(2, "agent", """{"content":[$result,{"type":"text","text":"Done"}]}""")
        var selected = -1
        val rows = buildRichHapiTimeline(request + response).toNativeMessages { selected = it }
        assertEquals(listOf(RemoteChatKind.TOOL, RemoteChatKind.ASSISTANT), rows.map { it.kind })
        assertEquals("screen_capture", rows.first().title)
        assertTrue(rows.first().text.contains("a.png"))
        assertEquals("line one\nline two", rows.first().detail)
        assertEquals(RemoteToolState.SUCCEEDED, rows.first().toolState)
        rows.first().inspect!!.invoke()
        assertEquals(0, selected)
        assertEquals("Done", rows.last().text)
    }

    @Test fun resultInUserEnvelopeKeepsAttachmentsAndActualUserTextOnlyOnce() {
        val response = parse(2, "user", """{"attachments":[{"id":"f","filename":"note","mimeType":"text/plain","size":8,"path":"a"}],
            "content":[$result,{"type":"text","text":"next"}]}""")
        assertEquals(listOf("tool_result", "message"), response.map { it.kind })
        assertNull(response.first().localId)
        assertEquals("local2", response.last().localId)
        assertEquals("note", response.last().attachments.single().filename)
        val rows = buildRichHapiTimeline(parse(1, "agent", "[$call]") + response).toNativeMessages {}
        assertEquals(listOf(RemoteChatKind.TOOL, RemoteChatKind.USER), rows.map { it.kind })
        assertEquals("next\nnote", rows.last().text)
        assertEquals("line one\nline two", rows.first().detail)
    }

    @Test fun loadingEarlierPageMergesOrphanAndKeepsFailure() {
        val later = parse(2, "agent", """{"type":"codex","data":{"type":"tool-call-result","callId":"s1","output":{"stderr":"oops","exit_code":3}}}""")
        val earlier = parse(1, "agent", """{"type":"codex","data":{"type":"tool-call","name":"exec","callId":"s1","input":{"command":"pwd"}}}""")
        for (messages in listOf(later, mergeHapiMessages(earlier, later), later + earlier)) {
            val row = buildRichHapiTimeline(messages).toNativeMessages {}.single()
            assertEquals(RemoteChatKind.TOOL, row.kind)
            assertEquals(RemoteToolState.FAILED, row.toolState)
            assertEquals("oops", row.detail)
            assertFalse(row.text.contains("oops"))
            if (messages.size == 2) assertEquals("pwd", row.text)
        }
    }

    @Test fun missingIdDoesNotAssignOutputToAnArbitraryParallelCall() {
        val calls = (1..2).map { HapiMessage("m$it", it.toLong(), "agent", "call", 0, kind = "tool", toolCallId = "id$it") }
        val orphan = HapiMessage("m3", 3, "agent", "result", 0, kind = "tool_result")
        val rows = buildRichHapiTimeline(calls + orphan).toNativeMessages {}
        assertEquals(listOf(RemoteToolState.RUNNING, RemoteToolState.RUNNING, RemoteToolState.SUCCEEDED), rows.map { it.toolState })
        assertEquals("result", rows.last().detail)
        assertEquals("result", buildRichHapiTimeline(calls.take(1) + orphan).toNativeMessages {}.single().detail)
    }

    @Test fun literalExamplesInChatStayLiteral() {
        val text = "[tool:exec] echo foo [result] text"
        for (role in listOf("user", "agent")) {
            val message = parse(1, role, """[{"type":"text","text":"$text"}]""").single()
            assertEquals("message", message.kind)
            assertEquals(text, message.text)
        }
    }

    @Test fun standaloneBlocksWithEmptyOutputFinishAndNoExtraUserBubbleAppears() {
        val empty = """{"type":"tool_result","tool_use_id":"s1","content":""}"""
        val messages = parse(1, "assistant", call) + parse(2, "user", empty)
        val row = buildRichHapiTimeline(messages).toNativeMessages {}.single()
        assertEquals("screen_capture", row.title)
        assertEquals(RemoteToolState.SUCCEEDED, row.toolState)
        assertEquals("", row.detail)
    }

    @Test fun twoWrappedResultsUseTheirOwnPayloadsAcrossNarration() {
        val second = call.replace("s1", "s2")
        val input = parse(1, "agent", """{"type":"output","data":{"type":"assistant","message":{"content":[$call,$second]}}}""")
        val narration = parse(2, "agent", """{"text":"reading"}""")
        val results = parse(3, "agent", """{"type":"output","data":{"type":"user","toolUseResult":"not both",
            "message":{"content":[{"type":"tool_result","tool_use_id":"s2","content":"two","is_error":true},$result]}}}""")
        val rows = buildRichHapiTimeline(input + narration + results).toNativeMessages {}
        assertEquals(listOf("line one\nline two", "two", ""), rows.map { it.detail })
        assertEquals(RemoteToolState.FAILED, rows[1].toolState)
        assertEquals("reading", rows.last().text)
    }

    @Test fun anonymousResultsDoNotJumpAcrossUserTurns() {
        val previous = parse(1, "agent", "[$call]")
        val next = parse(2, "user", """{"text":"new question"}""")
        val noId = parse(3, "user", """[{"type":"tool_result","content":"new output"}]""")
        val rows = buildRichHapiTimeline(previous + next + noId).toNativeMessages {}
        assertEquals(listOf(RemoteChatKind.TOOL, RemoteChatKind.USER, RemoteChatKind.TOOL), rows.map { it.kind })
        assertEquals(RemoteToolState.RUNNING, rows.first().toolState)
        assertEquals("new output", rows.last().detail)
    }

    @Test fun standaloneFoldsOnlyAfterSameTurnReplyAndKeepsRunningCallsVisible() {
        val request = parse(1, "agent", "[$call]")
        val completed = request + parse(2, "user", "[$result]")
        val answer = parse(4, "agent", """{"text":"reply"}""")
        val next = parse(3, "user", """{"text":"next"}""")
        assertTrue(answeredHapiGroups(buildRichHapiTimeline(completed)).isEmpty())
        assertTrue(answeredHapiGroups(buildRichHapiTimeline(request + answer)).isEmpty())
        assertTrue(answeredHapiGroups(buildRichHapiTimeline(completed + next + answer)).isEmpty())
        val withAnswer = buildRichHapiTimeline(completed + answer + parse(5, "agent", "[$call]"))
        assertEquals(setOf(withAnswer.first().key), answeredHapiGroups(withAnswer))
    }

    @Test fun activeAndSettledToolGroupsExposeOneSummaryWithAccurateCounts() {
        fun tool(id: String, status: HapiToolCallStatus) = HapiToolCallItem(
            id = id,
            callId = id,
            name = "exec",
            canonicalName = "bash",
            summary = "test",
            inputText = "pwd",
            inputJson = null,
            outputText = "",
            exitCode = null,
            status = status,
            createdAt = 0L,
            seq = 1L,
        )
        val active = HapiRichTimelineItem.ToolGroup(
            key = "active",
            tools = listOf(tool("failed", HapiToolCallStatus.ERROR), tool("running", HapiToolCallStatus.RUNNING)),
            thoughts = listOf(HapiMessage("reasoning", 1, "agent", "checking", 0, kind = "thinking")),
        )
        assertEquals(HapiToolGroupCounts(total = 2, running = 1, completed = 0, failed = 1, reasoning = 1), active.counts())
        assertEquals("1 of 2 tools running · 1 failed · 1 reasoning", active.counts().summary(answered = false, chinese = false))
        assertEquals("工具执行中 1/2 · 1 次失败 · 思考 1 段", active.counts().summary(answered = false, chinese = true))

        val settled = HapiRichTimelineItem.ToolGroup(
            key = "settled",
            tools = listOf(tool("failed", HapiToolCallStatus.ERROR), tool("done", HapiToolCallStatus.COMPLETED)),
            thoughts = emptyList(),
        )
        assertEquals(HapiToolGroupCounts(total = 2, running = 0, completed = 1, failed = 1, reasoning = 0), settled.counts())
        assertEquals("2 tools · 1 failed", settled.counts().summary(answered = true, chinese = false))
    }

    @Test fun messageLevelReplySurvivesMixedBlocksWithoutEchoingAnIdenticalTextBlock() {
        val request = parse(1, "agent", "[$call]")
        for (blocks in listOf(result, """$result,{"type":"text","text":"done"}""")) {
            val mixed = parse(2, "assistant", """{"text":"done","content":[$blocks]}""")
            val rows = buildRichHapiTimeline(request + mixed).toNativeMessages {}
            assertEquals(listOf(RemoteChatKind.TOOL, RemoteChatKind.ASSISTANT), rows.map { it.kind })
            assertEquals("done", rows.last().text)
        }
    }

    @Test fun agyDistinguishesMissingOutputFromSuccessfulEmptyOutput() {
        fun action(field: String) = parse(1, "agent", """{"type":"output","data":{"type":"agy_tool_action","name":"Read"$field}}""")
        fun stateOf(field: String) = buildRichHapiTimeline(action(field)).toNativeMessages {}.single().toolState
        assertEquals(RemoteToolState.RUNNING, stateOf(""))
        assertEquals(RemoteToolState.RUNNING, stateOf(""", "output":null"""))
        assertEquals(RemoteToolState.SUCCEEDED, stateOf(", \"result\":\"\""))
    }

    @Test fun reversedBlocksWithSameSequencePairBeforeGrouping() {
        val rows = buildRichHapiTimeline(parse(1, "agent", "[$result,$call]")).toNativeMessages {}
        assertEquals("screen_capture", rows.single().title)
        assertEquals(RemoteToolState.SUCCEEDED, rows.single().toolState)
    }

    @Test fun completedRowsFoldAroundAStillRunningCallAndKeepTheirDetailIndices() {
        val three = parse(1, "agent", "[$call,${call.replace("s1", "s2")},${call.replace("s1", "s3")}]")
        val results = parse(2, "user", "[$result,${result.replace("s1", "s3")}]")
        val reply = parse(3, "agent", """{"text":"ok"}""")
        val timeline = buildRichHapiTimeline(three + results + reply)
        val answered = answeredHapiGroups(timeline)
        val groups = timeline.filterIsInstance<HapiRichTimelineItem.ToolGroup>()
        assertEquals(listOf(true, false, true), groups.map { it.key in answered })
        assertEquals(listOf("s1", "s2", "s3"), collectTimelineTools(timeline).map { it.callId })
        var inspected = -1
        val rows = timeline.toNativeMessages { inspected = it }
        for (index in 0..2) {
            rows[index].inspect!!.invoke()
            assertEquals(index, inspected)
        }
        val completed = buildRichHapiTimeline(three + results + reply + parse(4, "user", result.replace("s1", "s2")))
        val group = completed.filterIsInstance<HapiRichTimelineItem.ToolGroup>().single()
        assertEquals(setOf(group.key), answeredHapiGroups(completed))
        assertEquals(3, group.tools.size)
    }

    @Test fun repeatedIdsNeverOverwriteCompletedRowsOrChooseBetweenParallelCalls() {
        val first = parse(1, "agent", call)
        val second = parse(2, "agent", call)
        val done = parse(3, "user", result)
        val extra = parse(4, "user", result.replace("line one", "extra"))
        val parallel = buildRichHapiTimeline(first + second + done).toNativeMessages {}
        assertEquals(listOf(RemoteToolState.RUNNING, RemoteToolState.RUNNING, RemoteToolState.SUCCEEDED), parallel.map { it.toolState })
        val repeated = buildRichHapiTimeline(first + done + extra).toNativeMessages {}
        assertEquals(listOf("line one\nline two", "extra\nline two"), repeated.map { it.detail })
        val timeline = buildRichHapiTimeline(first + done + second.map { it.copy(seq = 4) } + extra)
        var inspected = -1
        val reused = timeline.toNativeMessages { inspected = it }
        for (index in listOf(1, 0, 1)) {
            reused[index].inspect!!.invoke()
            assertEquals(index, inspected)
            assertEquals(reused[index].detail, collectTimelineTools(timeline)[inspected].outputText)
        }
        assertEquals(repeated.map { it.detail }, reused.map { it.detail })
        assertEquals(listOf("screen_capture", "screen_capture"), reused.map { it.title })
    }
}
