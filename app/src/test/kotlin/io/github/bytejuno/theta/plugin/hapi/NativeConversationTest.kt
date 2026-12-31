package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.RemoteChatKind
import io.github.bytejuno.thetacore.sdk.RemoteToolState
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class NativeConversationTest {
    @Test fun parsesBothHubQrCodesAndRejectsWrongOrAmbiguousTargets() {
        val args = "hub=https%3A%2F%2Fhub.example%2Fwork&"
        val native = "hapicompanion://bind?" + args + "code=test%2B1%3Ateam"
        val web = "https://app.hapi.run/#" + args + "token=test%2B1%3Ateam"
        for (code in listOf(native, web)) {
            val pair = checkNotNull(parseHapiPairing(code))
            assertEquals("https://hub.example/work", pair.url)
            assertEquals("test+1:team", pair.token)
            assertFalse(pair.toString().contains(pair.token))
        }
        assertNull(parseHapiPairing(web.replace("app.hapi.run", "other.example")))
        assertNull(parseHapiPairing(native + "&hub=https://other.example"))
        assertNull(parseHapiPairing(native.replace("https%", "http%")))
        assertNull(parseHapiPairing("hapicompanion://bind?hub=https://hub.example"))
        assertNull(parseHapiPairing("theta-pc://pair?v=1&data=invalid"))
    }

    private val session = HapiSession("old", "demo", "", "", "codex", false, false, 1, emptyList())

    @Test fun webAndTerminalNeedTheCurrentWritableSession() {
        assertTrue(session.allowsWeb("old"))
        assertFalse(null.allowsWeb("old"))
        assertFalse(session.allowsWeb("other"))
        assertFalse(session.copy(archived = true).allowsWeb("old"))
        assertFalse(session.copy(readOnly = true).allowsWeb("old"))
        assertFalse(session.copy(active = true, controlledByUser = true).allowsWeb("old"))
    }

    @Test fun resumeUsesConfirmedReplacementExactlyOnce() = runTest {
        val sent = mutableListOf<String>()
        val result = deliverHapi("old", { session }, { "new" }, { session.copy(id = it, active = true) }, { sent += it })
        assertEquals("new", result)
        assertEquals(listOf("new"), sent)
    }

    @Test fun staleResumeOrLockCannotSend() = runTest {
        var sent = 0
        for (locked in listOf(session.copy(id = "another"), session.copy(archived = true),
            session.copy(readOnly = true), session.copy(active = true, controlledByUser = true))) {
            var actual = session
            assertTrue(runCatching {
                deliverHapi("old", { actual }, { actual = locked; "new" }, { session.copy(id = it) }, { sent++ })
            }.isFailure)
        }
        for (target in listOf(session, session.copy(id = "new", readOnly = true))) {
            assertTrue(runCatching { deliverHapi("old", { session }, { "new" }, { target }, { sent++ }) }.isFailure)
        }
        assertEquals(0, sent)
        assertTrue(session.copy(active = true, controlledByUser = true, concurrentClients = true).canChat)
        assertFalse(HapiJsonParser.applySessionPatch(session, buildJsonObject { put("readOnly", true) }).canChat)
    }

    @Test fun requestIdentityAndQuestionFormatsRemainProtocolSpecific() = runTest {
        val request = HapiPermissionRequest("req", "request_user_input", "", 9, instanceId = "one",
            questions = listOf(HapiQuestion("q", "", "Color?", multiSelect = true)), isQuestion = true)
        val answers = mapOf("q" to listOf("red", "other"))
        val picks = JsonArray(listOf(JsonPrimitive("red"), JsonPrimitive("other")))
        assertEquals(picks, request.answerPayload(answers)["q"]!!.jsonObject["answers"])
        assertEquals(picks, request.copy(tool = "AskUserQuestion").answerPayload(answers)["Color?"])
        var sent = ""
        val approval = request.nativeApproval({ _, en -> en }) { choice, payload ->
            sent = choice
            assertNull(payload)
        }
        approval.respond("denied", emptyMap())
        assertEquals("denied", sent)
        assertTrue(runCatching { approval.respond("approved_for_session", answers) }.isFailure)
        assertNotEquals(approval.id, request.copy(instanceId = "two").nativeApproval({ _, en -> en }) { _, _ -> }.id)
        val simple = request.copy(isQuestion = false, questions = emptyList()).nativeApproval({ _, en -> en }) { _, _ -> }
        assertEquals(listOf("approved", "approved_for_session", "denied", "abort"), simple.choices.map { it.id })
    }

    @Test fun timelineKeepsThoughtsAndGlobalToolTargets() {
        val thought = HapiMessage("m", 1, "assistant", "reason", 10)
        val tool = HapiToolCallItem("t", "call", "exec", "exec", "run", "pwd", null, "/tmp", 0,
            HapiToolCallStatus.COMPLETED, 12, 2)
        var selected = -1
        val rows = listOf(HapiRichTimelineItem.ToolGroup("a", listOf(tool), listOf(thought)),
            HapiRichTimelineItem.ToolGroup("b", listOf(tool.copy(id = "b", status = HapiToolCallStatus.ERROR)), emptyList()))
            .toNativeMessages { selected = it }
        assertEquals(RemoteChatKind.REASONING, rows.first().kind)
        assertEquals(RemoteToolState.SUCCEEDED, rows[1].toolState)
        assertEquals(RemoteToolState.FAILED, rows.last().toolState)
        rows.last().inspect!!.invoke()
        assertEquals(1, selected)
    }
}
