package io.github.bytejuno.theta.plugin.hapi

import com.sun.net.httpserver.HttpServer
import io.github.bytejuno.thetacore.sdk.PluginPrefs
import io.github.bytejuno.thetacore.sdk.PluginSecrets
import io.github.bytejuno.thetacore.sdk.ToolEnv
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger

class HapiPluginTest {

    private class MemoryStore : PluginPrefs, PluginSecrets {
        private val map = linkedMapOf<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    @Test
    fun pairingChecksTheNewHubBeforeReplacingTheExistingAccount() = runTest {
        val store = HapiConfigStore(MemoryStore(), MemoryStore())
        val old = store.save("https://old.example.com", false, "/old", "previous-token")
        val client = HapiClient(store)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/api/auth") { exchange ->
            val ok = exchange.requestBody.bufferedReader().use { it.readText() }.contains("accepted-token")
            val reply = (if (ok) """{"token":"test-jwt"}""" else "{}").toByteArray()
            exchange.sendResponseHeaders(if (ok) 200 else 401, reply.size.toLong())
            exchange.responseBody.use { it.write(reply) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:" + server.address.port
            assertTrue(runCatching { client.connectPair(HapiPairing(url, "rejected"), "") }.isFailure)
            assertEquals(old, store.load())
            assertEquals("previous-token", store.accessToken())
            client.connectPair(HapiPairing(url, "accepted-token"), "")
            assertEquals(url, store.load().serverUrl)
            assertEquals("accepted-token", store.accessToken())
            assertEquals(url to "test-jwt", client.resolveAuth())
        } finally {
            server.stop(0)
        }
    }

    private fun testEnv(): ToolEnv = ToolEnv(
        runId = "run-1",
        sessionId = "sess-1",
        callId = "call-1",
        unattended = false,
        onProgress = { _, _ -> },
    )

    @Test
    fun urlPolicyAllowsHttpsAndPrivateOrTailscaleHttpButRejectsPublicCleartext() {
        assertEquals("https://hapi.example.com", HapiUrlPolicy.normalize("hapi.example.com/"))
        assertEquals("https://hapi.example.com:8443/sub", HapiUrlPolicy.normalize("https://hapi.example.com:8443/sub/"))
        assertEquals("http://100.120.32.105:3006", HapiUrlPolicy.normalize("100.120.32.105:3006"))
        assertEquals("http://192.168.31.10:3006", HapiUrlPolicy.normalize("192.168.31.10:3006"))
        assertEquals("http://127.0.0.1:3007", HapiUrlPolicy.normalize("127.0.0.1:3007"))

        val rejectedPublic = runCatching { HapiUrlPolicy.normalize("http" + "://public.example.com:3006") }
        assertTrue(rejectedPublic.isFailure)
        val rejectedCreds = runCatching { HapiUrlPolicy.normalize("https://user:pass@hapi.example.com") }
        assertTrue(rejectedCreds.isFailure)
    }

    @Test
    fun endToEndToolsAndAutoLoginWorkAgainstMockHapiHub() = runTest {
        val authCalls = AtomicInteger()
        val deviceLoginCalls = AtomicInteger()
        val sentMessages = mutableListOf<String>()
        val permissionCalls = mutableListOf<Pair<String, String>>()
        val aborted = mutableListOf<String>()
        val resumed = mutableListOf<String>()
        var expiredOnce = false

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun respond(exchange: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "application/json")
            exchange.sendResponseHeaders(code, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        fun readBody(exchange: com.sun.net.httpserver.HttpExchange): String =
            exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8)

        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            when {
                path == "/health" -> respond(ex, 200, """{"ok":true}""")
                path == "/__hapi_device_login" && method == "GET" -> {
                    deviceLoginCalls.incrementAndGet()
                    if (ex.requestHeaders.getFirst("X-Hapi-Device-Login") == "1") {
                        respond(ex, 200, """{"accessToken":"auto-secret"}""")
                    } else {
                        respond(ex, 403, """{"error":"forbidden"}""")
                    }
                }
                path == "/api/auth" && method == "POST" -> {
                    val count = authCalls.incrementAndGet()
                    val body = Json.parseToJsonElement(readBody(ex)) as JsonObject
                    val tok = body["accessToken"].toString()
                    if (tok.contains("auto-secret")) {
                        respond(ex, 200, """{"token":"jwt-$count"}""")
                    } else {
                        respond(ex, 401, """{"error":"Invalid access token"}""")
                    }
                }
                else -> {
                    val auth = ex.requestHeaders.getFirst("Authorization")
                    if (!expiredOnce && path == "/api/sessions" && auth == "Bearer jwt-1") {
                        expiredOnce = true
                        respond(ex, 401, """{"error":"expired"}""")
                        return@createContext
                    }
                    if (auth != "Bearer jwt-${authCalls.get()}") {
                        respond(ex, 401, """{"error":"unauthorized"}""")
                        return@createContext
                    }
                    when {
                        path == "/api/machines" && method == "GET" -> respond(
                            ex,
                            200,
                            """{"machines":[{"id":"m-1","active":true,"activeAt":1000,"metadata":{"host":"osaka-lab","platform":"linux-arm64"}}]}""",
                        )
                        path == "/api/sessions" && method == "GET" -> respond(
                            ex,
                            200,
                            """{"sessions":[
                              {"id":"s-1","active":true,"thinking":true,"updatedAt":2000,
                               "metadata":{"name":"Theta Plugin","path":"/home/ubuntu/ai-work/theta","host":"osaka-lab","flavor":"claude"},
                               "agentState":{"requests":{"req-9":{"tool":"Bash","arguments":{"command":"ls"},"createdAt":1999}}}},
                              {"id":"s-2","active":false,"thinking":false,"updatedAt":1500,
                               "metadata":{"name":"Old Task","path":"/home/ubuntu/ai-work/old","flavor":"codex"}}
                            ]}""",
                        )
                        path == "/api/sessions/s-1" && method == "GET" -> respond(
                            ex,
                            200,
                            """{"session":{"id":"s-1","active":true,"thinking":false,"updatedAt":2000,
                               "metadata":{"name":"Theta Plugin","path":"/home/ubuntu/ai-work/theta","flavor":"claude"},
                               "agentState":{"requests":{"req-9":{"tool":"Bash","arguments":{"command":"ls"}}}}}}""",
                        )
                        path == "/api/sessions/s-2" && method == "GET" -> respond(
                            ex,
                            200,
                            """{"session":{"id":"s-2","active":false,"thinking":false,"updatedAt":1500,
                               "metadata":{"name":"Old Task","path":"/home/ubuntu/ai-work/old","flavor":"codex"}}}""",
                        )
                        path == "/api/sessions/s-1/messages" && method == "GET" -> respond(
                            ex,
                            200,
                            """{"messages":[
                              {"id":"msg-1","seq":1,"createdAt":100,"content":{"role":"user","content":{"text":"Check git status"}}},
                              {"id":"msg-2","seq":2,"createdAt":101,"content":{"role":"agent","content":{"data":{"message":{"content":[{"type":"text","text":"Working tree is clean."}]}}}}}
                            ]}""",
                        )
                        path == "/api/machines/m-1/spawn" && method == "POST" -> respond(
                            ex,
                            200,
                            """{"type":"success","sessionId":"s-new"}""",
                        )
                        path == "/api/sessions/s-new" && method == "GET" ->
                            respond(ex, 200, """{"session":{"id":"s-new","active":true}}""")
                        path == "/api/sessions/s-new/messages" && method == "POST" -> {
                            sentMessages += readBody(ex)
                            respond(ex, 200, """{"ok":true}""")
                        }
                        path == "/api/sessions/s-2/resume" && method == "POST" -> {
                            resumed += "s-2"
                            respond(ex, 200, """{"ok":true}""")
                        }
                        path == "/api/sessions/s-2/messages" && method == "POST" -> {
                            sentMessages += readBody(ex)
                            respond(ex, 200, """{"ok":true}""")
                        }
                        path == "/api/sessions/s-1/permissions/req-9/approve" && method == "POST" -> {
                            permissionCalls += ("approve" to readBody(ex))
                            respond(ex, 200, """{"ok":true}""")
                        }
                        path == "/api/sessions/s-1/permissions/req-9/deny" && method == "POST" -> {
                            permissionCalls += ("deny" to readBody(ex))
                            respond(ex, 200, """{"ok":true}""")
                        }
                        path == "/api/sessions/s-1/abort" && method == "POST" -> {
                            aborted += "s-1"
                            respond(ex, 200, """{"ok":true}""")
                        }
                        else -> respond(ex, 404, """{"error":"not found: $method $path"}""")
                    }
                }
            }
        }
        server.start()
        try {
            val prefs = MemoryStore()
            val secrets = MemoryStore()
            val store = HapiConfigStore(prefs, secrets)
            store.save(
                serverUrl = "127.0.0.1:${server.address.port}",
                autoLogin = true,
                defaultDirectory = "/home/ubuntu/ai-work",
                newAccessToken = null,
            )
            val client = HapiClient(store)
            val tools = createHapiTools(client).associateBy { it.id }

            // 1. list machines (triggers auto-login + jwt-1)
            val machinesRes = tools.getValue("hapi_list_machines").call(buildJsonObject {}, testEnv())
            assertFalse(machinesRes.isError)
            assertTrue(machinesRes.text.contains("osaka-lab"))
            assertEquals(1, deviceLoginCalls.get())
            assertEquals(1, authCalls.get())

            // 2. list sessions (first call gets 401 -> automatic JWT refresh to jwt-2!)
            val sessionsRes = tools.getValue("hapi_list_sessions").call(
                buildJsonObject { put("activeOnly", true) },
                testEnv(),
            )
            assertFalse(sessionsRes.isError)
            assertTrue(sessionsRes.text.contains("Theta Plugin"))
            assertTrue(sessionsRes.text.contains("waiting-approval(1)"))
            assertFalse(sessionsRes.text.contains("Old Task"))
            assertEquals(2, authCalls.get())

            // 3. read session
            val readRes = tools.getValue("hapi_read_session").call(
                buildJsonObject { put("sessionId", "s-1") },
                testEnv(),
            )
            assertFalse(readRes.isError)
            assertTrue(readRes.text.contains("Working tree is clean."))
            assertTrue(readRes.text.contains("req-9"))

            // 4. create session + initialMessage
            val createRes = tools.getValue("hapi_create_session").call(
                buildJsonObject {
                    put("agent", "claude")
                    put("initialMessage", "Run tests")
                },
                testEnv(),
            )
            assertFalse(createRes.isError)
            assertTrue(createRes.text.contains("s-new"))
            assertTrue(sentMessages.any { it.contains("Run tests") })

            // 5. send message to inactive session with resumeIfInactive=true
            val sendRes = tools.getValue("hapi_send_message").call(
                buildJsonObject {
                    put("sessionId", "s-2")
                    put("text", "Continue")
                    put("resumeIfInactive", true)
                },
                testEnv(),
            )
            assertFalse(sendRes.isError)
            assertEquals(listOf("s-2"), resumed)

            // 6. approve & deny permission
            val approveRes = tools.getValue("hapi_respond_permission").call(
                buildJsonObject {
                    put("sessionId", "s-1")
                    put("requestId", "req-9")
                    put("decision", "approved")
                },
                testEnv(),
            )
            assertFalse(approveRes.isError)
            val denyRes = tools.getValue("hapi_respond_permission").call(
                buildJsonObject {
                    put("sessionId", "s-1")
                    put("requestId", "req-9")
                    put("decision", "denied")
                },
                testEnv(),
            )
            assertFalse(denyRes.isError)
            assertEquals(listOf("approve", "deny"), permissionCalls.map { it.first })

            // 7. abort session
            val abortRes = tools.getValue("hapi_abort_session").call(
                buildJsonObject { put("sessionId", "s-1") },
                testEnv(),
            )
            assertFalse(abortRes.isError)
            assertEquals(listOf("s-1"), aborted)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun parsesCodexAgyMessagesAndSummaryObjectTitles() {
        val sessionsJson = Json.parseToJsonElement(
            """{"sessions":[
              {"id":"s-agy","active":true,"thinking":false,"updatedAt":5000,
               "metadata":{"path":"/home/ubuntu/ai-work","flavor":"agy","summary":{"text":"运维流程读取与分析","updatedAt":4999}}}
            ]}""",
        ) as JsonObject
        val sessions = HapiJsonParser.parseSessions(sessionsJson)
        assertEquals(1, sessions.size)
        assertEquals("运维流程读取与分析", sessions[0].name)

        val messagesJson = Json.parseToJsonElement(
            """{"messages":[
              {"id":"m1","seq":1,"createdAt":10,"content":{"role":"agent","content":{"type":"codex","data":{"type":"reasoning","message":"Checking logs"}}}},
              {"id":"m2","seq":2,"createdAt":11,"content":{"role":"agent","content":{"type":"codex","data":{"type":"tool-call","name":"Bash","input":{"command":"ls -la","description":"List files"}}}}},
              {"id":"m3","seq":3,"createdAt":12,"content":{"role":"agent","content":{"type":"codex","data":{"type":"tool-call-result","output":{"stdout":"README.md","exit_code":0},"is_error":false}}}},
              {"id":"m4","seq":4,"createdAt":13,"content":{"role":"agent","content":{"type":"codex","data":{"type":"token_count","info":{"total":{"totalTokens":100}}}}}},
              {"id":"m5","seq":5,"createdAt":14,"content":{"role":"agent","content":{"type":"codex","data":{"type":"message","message":"升级已完成。"}}}}
            ]}""",
        ) as JsonObject
        val parsed = HapiJsonParser.parseMessages(messagesJson)
        assertEquals(4, parsed.size)
        assertEquals("thinking", parsed[0].kind)
        assertEquals("Checking logs", parsed[0].text)
        assertEquals("tool", parsed[1].kind)
        assertEquals("[Bash] List files", parsed[1].text)
        assertEquals("tool_result", parsed[2].kind)
        assertEquals("README.md", parsed[2].text)
        assertEquals("message", parsed[3].kind)
        assertEquals("升级已完成。", parsed[3].text)

        val timeline = groupHapiTimeline(parsed)
        assertEquals(2, timeline.size)
        assertTrue(timeline[0] is HapiTimelineItem.Steps)
        assertEquals(3, (timeline[0] as HapiTimelineItem.Steps).steps.size)
        assertTrue(timeline[1] is HapiTimelineItem.Message)
    }

    @Test
    fun parsesMarkdownHeadingsTablesCodeAndLists() {
        val md = """
            ### 收尾检查
            - **监控**：Uptime Kuma **28/28 全部 UP**。
            - **配置**：[compose.yaml](file:///home/ubuntu/compose.yaml)

            | 项 | 状态 |
            |---|---|
            | `docker` | 正常 |

            ```bash
            echo ok
            ```
        """.trimIndent()
        val blocks = HapiMarkdownParser.parse(md)
        assertTrue(blocks[0] is HapiMdBlock.Heading)
        assertEquals("收尾检查", (blocks[0] as HapiMdBlock.Heading).text)
        assertTrue(blocks[1] is HapiMdBlock.BulletItem)
        assertTrue(blocks[2] is HapiMdBlock.BulletItem)
        val table = blocks[3] as HapiMdBlock.Table
        assertEquals(listOf("项", "状态"), table.headers)
        assertEquals(listOf(listOf("`docker`", "正常")), table.rows)
        val code = blocks[4] as HapiMdBlock.CodeBlock
        assertEquals("bash", code.language)
        assertEquals("echo ok", code.code)
    }

    @Test
    fun parsesMessagePaginationAndMergesWithoutDuplicates() {
        val pageJson = Json.parseToJsonElement(
            """{
              "page": {"hasMore": true, "nextBeforeSeq": 100, "nextBeforeAt": 1700000000},
              "messages": [
                {"id":"m1","seq":100,"createdAt":1700000000,"content":{"role":"user","content":{"text":"first"}}},
                {"id":"m2","seq":101,"createdAt":1700000005,"content":{"role":"agent","content":{"type":"codex","data":{"type":"message","message":"reply"}}}}
              ]
            }""",
        ) as JsonObject
        val page = HapiJsonParser.parseMessagesPage(pageJson)
        assertTrue(page.hasMore)
        assertEquals(100L, page.nextBeforeSeq)
        assertEquals(1700000000L, page.nextBeforeAt)
        assertEquals(2, page.messages.size)

        val newer = listOf(
            HapiMessage("m2", 101, "agent", "reply updated", 1700000005),
            HapiMessage("m3", 102, "user", "next", 1700000010),
        )
        val merged = mergeHapiMessages(page.messages, newer)
        assertEquals(3, merged.size)
        assertEquals("reply updated", merged[1].text)
        assertEquals("next", merged[2].text)
    }

    @Test
    fun settingsSummaryAndSessionBadgesSwitchDynamicallyByLocale() {
        val prev = java.util.Locale.getDefault()
        val store = HapiConfigStore(MemoryStore(), MemoryStore())
        val page = HapiSettingsPage(store, HapiClient(store), appContext = null)
        try {
            java.util.Locale.setDefault(java.util.Locale.SIMPLIFIED_CHINESE)
            assertTrue(HapiL10n.isChinese())
            assertEquals("连接远程 HAPI Hub · 管理开发会话与工具审批", page.summary)
            assertEquals("待审批", HapiL10n.sessionBadge(true, false, true))
            assertEquals("思考中", HapiL10n.sessionBadge(false, true, true))
            assertEquals("运行中", HapiL10n.sessionBadge(false, false, true))
            assertEquals("空闲", HapiL10n.sessionBadge(false, false, false))

            java.util.Locale.setDefault(java.util.Locale.ENGLISH)
            assertFalse(HapiL10n.isChinese())
            assertEquals("Connect remote HAPI Hub · Manage dev sessions & tool approvals", page.summary)
            assertEquals("Approval", HapiL10n.sessionBadge(true, false, true))
            assertEquals("Thinking", HapiL10n.sessionBadge(false, true, true))
            assertEquals("Active", HapiL10n.sessionBadge(false, false, true))
            assertEquals("Idle", HapiL10n.sessionBadge(false, false, false))
        } finally {
            java.util.Locale.setDefault(prev)
        }
    }

    @Test
    fun sortsSessionsOfficiallyAndUsesPromptTitleFallback() {
        val json = Json.parseToJsonElement(
            """{"sessions":[
              {"id":"s-normal-old","active":true,"thinking":false,"createdAt":100,"lastUserMessageAt":1000,"metadata":{"path":"/w/a","promptTitle":"Prompt Fallback"}},
              {"id":"s-normal-new","active":false,"thinking":false,"createdAt":200,"lastUserMessageAt":5000,"metadata":{"path":"/w/b","name":"Named"}},
              {"id":"s-proj-pin","active":false,"thinking":false,"pinned":true,"createdAt":50,"lastUserMessageAt":500,"metadata":{"path":"/w/c","name":"Pinned"}},
              {"id":"s-glob-pin","active":false,"thinking":false,"globalPinned":true,"createdAt":10,"lastUserMessageAt":100,"metadata":{"path":"/w/d","name":"Global"}}
            ]}""",
        ) as JsonObject
        val parsed = HapiJsonParser.parseSessions(json)
        val sorted = HapiJsonParser.sortSessionsOfficial(parsed)
        assertEquals(listOf("s-glob-pin", "s-proj-pin", "s-normal-new", "s-normal-old"), sorted.map { it.id })
        assertEquals("Prompt Fallback", parsed.first { it.id == "s-normal-old" }.name)
    }

    @Test
    fun buildsRichTimelineWithToolPairingAgyMappingEventsUsageAndQuestions() {
        val sessionJson = Json.parseToJsonElement(
            """{"session":{"id":"s-q","active":true,"thinking":false,"updatedAt":1,
              "metadata":{"path":"/w/app","flavor":"claude"},
              "agentState":{"requests":{"r1":{"tool":"AskUserQuestion","instanceId":"inst-7","arguments":{"questions":[
                {"header":"Scope","question":"Which approach?","options":[{"label":"Fast","description":"Quick"},{"label":"Full","description":"Complete"}],"multiSelect":false}
              ]}}}}}}""",
        ) as JsonObject
        val session = HapiJsonParser.parseSingleSession(sessionJson)!!
        assertEquals(1, session.pendingPermissions.size)
        assertTrue(session.pendingPermissions[0].isQuestion)
        assertEquals("inst-7", session.pendingPermissions[0].instanceId)
        assertEquals(2, session.pendingPermissions[0].questions[0].options.size)

        val msgsJson = Json.parseToJsonElement(
            """{"messages":[
              {"id":"u1","seq":1,"createdAt":10,"content":{"role":"user","content":{"text":"Fix README"}}},
              {"id":"c1","seq":2,"createdAt":11,"content":{"role":"agent","content":{"type":"codex","data":{"type":"tool-call","callId":"tc-1","name":"Bash","input":{"command":"pytest -q"}}}}},
              {"id":"c2","seq":3,"createdAt":12,"content":{"role":"agent","content":{"type":"codex","data":{"type":"tool-call-result","callId":"tc-1","output":{"stdout":"17 passed","exit_code":0}}}}},
              {"id":"c3","seq":4,"createdAt":13,"content":{"role":"agent","content":{"type":"output","data":{"type":"agy_tool_action","toolUseId":"ag-1","name":"replace_file_content","input":{"TargetFile":"README.md","TargetContent":"old","ReplacementContent":"new"},"output":"ok"}}}},
              {"id":"c4","seq":5,"createdAt":14,"content":{"role":"agent","content":{"type":"codex","data":{"type":"token_count","info":{"last":{"context_tokens":42000},"modelContextWindow":100000}}}}},
              {"id":"c5","seq":6,"createdAt":15,"content":{"role":"agent","content":{"type":"event","data":{"type":"switch","mode":"remote"}}}},
              {"id":"c6","seq":7,"createdAt":16,"content":{"role":"agent","content":{"type":"codex","data":{"type":"message","message":"Done."}}}}
            ]}""",
        ) as JsonObject
        val parsed = HapiJsonParser.parseMessages(msgsJson)
        val usage = HapiJsonParser.extractContextUsage(parsed)
        assertEquals(42_000L to 100_000L, usage)

        val timeline = buildRichHapiTimeline(parsed)
        assertEquals(4, timeline.size)
        assertTrue(timeline[0] is HapiRichTimelineItem.UserMessage)
        val tg = timeline[1] as HapiRichTimelineItem.ToolGroup
        assertEquals(2, tg.tools.size)
        assertEquals("bash", tg.tools[0].canonicalName)
        assertEquals(HapiToolCallStatus.COMPLETED, tg.tools[0].status)
        assertEquals(0, tg.tools[0].exitCode)
        assertEquals("17 passed", tg.tools[0].outputText)
        assertEquals("Edit", tg.tools[1].canonicalName)
        assertEquals("old", tg.tools[1].diffOldText)
        assertEquals("new", tg.tools[1].diffNewText)
        assertTrue(timeline[2] is HapiRichTimelineItem.EventChip)
        assertTrue(timeline[3] is HapiRichTimelineItem.AssistantMessage)
    }

    @Test
    fun parsesGitStatusNumstatUnifiedDiffAndInlineEditDiff() {
        val rawStatus = """
            # branch.head main
            # branch.upstream origin/main
            # branch.ab +2 -1
            1 M. N... 100644 100644 100644 abcdef1 abcdef2 src/App.kt
            1 .M N... 100644 100644 100644 abcdef1 abcdef2 timer.py
            2 R. N... 100644 100644 100644 abcdef1 abcdef2 R100 new.kt	old.kt
            ? README.md
        """.trimIndent()
        val status = HapiGitParser.parseGitStatus(rawStatus)
        assertEquals("main", status.branch)
        assertEquals(2, status.ahead)
        assertEquals(1, status.behind)
        assertEquals(2, status.staged.size)
        assertEquals(2, status.unstaged.size)

        val unstagedStats = HapiGitParser.parseGitNumstat("9\t3\ttimer.py\n")
        val merged = HapiGitParser.mergeGitStatusWithNumstat(status, emptyMap(), unstagedStats)
        val timer = merged.unstaged.first { it.path == "timer.py" }
        assertEquals(9, timer.additions)
        assertEquals(3, timer.deletions)

        val unified = """
            diff --git a/timer.py b/timer.py
            --- a/timer.py
            +++ b/timer.py
            @@ -1,3 +1,4 @@
             def tick():
            -    return 1
            +    return 2
            +    # comment
             pass
        """.trimIndent()
        val diff = HapiGitParser.parseUnifiedDiff(unified)
        assertEquals("timer.py", diff.filePath)
        assertEquals(2, diff.additions)
        assertEquals(1, diff.deletions)
        assertEquals(1, diff.hunks.size)
        assertEquals(5, diff.hunks[0].lines.size)

        val inline = HapiGitParser.buildInlineEditDiff("a\nb", "a\nc\nd", "f.kt")
        assertEquals(3, inline.additions)
        assertEquals(2, inline.deletions)
    }

    @Test
    fun sseParserPreservesStickyEventIdAcrossHeartbeatAndDecodesEvents() {
        val parser = HapiSseParser()
        assertEquals(null, parser.feedLine("""data: {"type":"connection-changed","data":{"subscriptionId":"sub-1","resume":"ok"}}"""))
        val conn = parser.feedLine("") as HapiSseEvent.Connected
        assertEquals("sub-1", conn.subscriptionId)

        parser.feedLine("id: e1:10:ns")
        parser.feedLine("""data: {"type":"session-updated","sessionId":"s-1","data":{"thinking":true}}""")
        val upd = parser.feedLine("") as HapiSseEvent.SessionUpdated
        assertEquals("s-1", upd.sessionId)
        assertEquals("e1:10:ns", parser.lastEventId)

        // Heartbeat without id: MUST NOT clear cursor
        parser.feedLine("""data: {"type":"heartbeat"}""")
        val hb = parser.feedLine("")
        assertTrue(hb is HapiSseEvent.Heartbeat)
        assertEquals("e1:10:ns", parser.lastEventId)
    }

    @Test
    fun readOnlyWrongTargetAndReplacedApprovalNeverReachMutationEndpoints() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val writes = java.util.concurrent.atomic.AtomicInteger()
        server.createContext("/") { ex ->
            val body = when {
                ex.requestURI.path == "/api/auth" -> """{"token":"jwt-test"}"""
                ex.requestMethod != "GET" -> { writes.incrementAndGet(); """{"ok":true}""" }
                ex.requestURI.path == "/api/sessions/wrong" -> """{"session":{"id":"other","active":true}}"""
                ex.requestURI.path == "/api/sessions/new" ->
                    """{"session":{"id":"new","active":true,"agentState":{"requests":{"r":{"tool":"test","instanceId":"fresh"}}}}}"""
                else -> """{"session":{"id":"locked","active":true,"readOnly":true}}"""
            }.toByteArray(StandardCharsets.UTF_8)
            ex.sendResponseHeaders(200, body.size.toLong())
            ex.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            val store = HapiConfigStore(MemoryStore(), MemoryStore())
            store.save("127.0.0.1:${server.address.port}", false, "/w", "test")
            val client = HapiClient(store)
            assertTrue(runCatching { client.sendMessage("locked", "x") }.isFailure)
            assertTrue(runCatching { client.sendMessage("wrong", "x") }.isFailure)
            assertTrue(runCatching { client.setSessionModel("locked", "m") }.isFailure)
            assertTrue(runCatching { client.createScratchlistEntry("locked", "x") }.isFailure)
            assertTrue(runCatching { client.switchToRemote("locked") }.isFailure)
            assertTrue(runCatching { client.reopenSession("locked") }.isFailure)
            assertTrue(runCatching { client.abortSession("locked") }.isFailure)
            assertTrue(runCatching { client.respondPermission("new", "r", "approved", instanceId = "old") }.isFailure)
            assertEquals(0, writes.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun extendedRestEndpointsAndNewToolsWorkAgainstMockHub() = runTest {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun respond(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        val b64Content = java.util.Base64.getEncoder().encodeToString("hello world\n".toByteArray(StandardCharsets.UTF_8))

        server.createContext("/") { ex ->
            val path = ex.requestURI.path
            val method = ex.requestMethod
            when {
                path == "/health" -> respond(ex, 200, """{"status":"ok","version":"0.37.5","protocolVersion":1}""")
                path == "/api/auth" && method == "POST" -> respond(ex, 200, """{"token":"jwt-test"}""")
                path == "/api/machines" && method == "GET" -> respond(ex, 200, """{"machines":[{"id":"m1","active":true,"metadata":{"host":"lab"}}]}""")
                path == "/api/sessions" && method == "GET" -> respond(ex, 200, """{"sessions":[{"id":"s1","active":true,"metadata":{"name":"Main"}}]}""")
                path == "/api/sessions/s1/git-status" -> respond(ex, 200, """{"success":true,"stdout":"# branch.head main\n1 .M N... 100644 100644 100644 aaa bbb a.kt\n"}""")
                path == "/api/sessions/s1/git-diff-numstat" -> respond(ex, 200, """{"success":true,"stdout":"3\t1\ta.kt\n"}""")
                path == "/api/sessions/s1/git-diff-file" -> respond(ex, 200, """{"success":true,"stdout":"+++ b/a.kt\n@@ -1,1 +1,2 @@\n-old\n+new\n+more\n"}""")
                path == "/api/sessions/s1/file" -> respond(ex, 200, """{"success":true,"content":"$b64Content","size":12}""")
                path == "/api/sessions/s1/directory" -> respond(ex, 200, """{"success":true,"entries":[{"name":"src","type":"directory"}]}""")
                path == "/api/sessions/s1/files" -> respond(ex, 200, """{"success":true,"files":[{"fileName":"a.kt","filePath":"src/a.kt","fullPath":"/w/src/a.kt","size":12}]}""")
                path == "/api/sessions/s1" && method == "GET" ->
                    respond(ex, 200, """{"session":{"id":"s1","active":true}}""")
                path == "/api/sessions/s1" && method == "PATCH" -> respond(ex, 200, """{"ok":true}""")
                path == "/api/sessions/s1/pin" && method == "PUT" -> respond(ex, 200, """{"ok":true}""")
                path == "/api/sessions/s1/archive" && method == "POST" -> respond(ex, 200, """{"ok":true}""")
                path == "/api/sessions/s1/reopen" && method == "POST" -> respond(ex, 200, """{"ok":true,"sessionId":"s1-new","resumed":true}""")
                path == "/api/sessions/s1/scratchlist" && method == "GET" -> respond(ex, 200, """{"entries":[{"entryId":"e1","text":"draft note","createdAt":10,"updatedAt":10}]}""")
                path == "/api/sessions/s1/scratchlist" && method == "POST" -> respond(ex, 201, """{"entry":{"entryId":"e2","text":"saved","createdAt":20,"updatedAt":20}}""")
                else -> respond(ex, 404, """{"error":"not found: $method $path"}""")
            }
        }
        server.start()
        try {
            val prefs = MemoryStore()
            val secrets = MemoryStore()
            val store = HapiConfigStore(prefs, secrets)
            store.save("127.0.0.1:${server.address.port}", autoLogin = false, defaultDirectory = "/w", newAccessToken = "tok")
            val client = HapiClient(store)
            val overview = client.testConnection()
            assertEquals("0.37.5", overview.hubVersion)
            assertEquals(1, overview.protocolVersion)

            val file = client.readSessionFile("s1", "a.kt")
            assertEquals("hello world\n", file.content)
            assertFalse(file.isBinary)
            assertEquals("src", client.listSessionDirectory("s1")[0].name)
            assertEquals("src/a.kt", client.searchSessionFiles("s1", "a")[0].filePath)
            assertEquals("e1", client.listScratchlist("s1")[0].entryId)
            assertEquals("e2", client.createScratchlistEntry("s1", "saved")?.entryId)

            val tools = createHapiTools(client).associateBy { it.id }
            assertEquals(9, tools.size)
            val statusTool = tools.getValue("hapi_git_diff").call(buildJsonObject { put("sessionId", "s1") }, testEnv())
            assertFalse(statusTool.isError)
            assertTrue(statusTool.text.contains("Branch: main"))
            assertTrue(statusTool.text.contains("+3 -1"))

            val diffTool = tools.getValue("hapi_git_diff").call(
                buildJsonObject { put("sessionId", "s1"); put("path", "a.kt") },
                testEnv(),
            )
            assertFalse(diffTool.isError)
            assertTrue(diffTool.text.contains("+2 -1"))

            val reopenTool = tools.getValue("hapi_manage_session").call(
                buildJsonObject { put("sessionId", "s1"); put("action", "reopen") },
                testEnv(),
            )
            assertFalse(reopenTool.isError)
            assertTrue(reopenTool.text.contains("s1-new"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun sessionDisplayLimitPersistsClampsAndAppliesToExternalSessionGroup() = runTest {
        val prefs = MemoryStore()
        val secrets = MemoryStore()
        val store = HapiConfigStore(prefs, secrets)
        assertEquals(25, store.sessionDisplayLimit())
        assertEquals(1, store.setSessionDisplayLimit(0))
        assertEquals(1, store.sessionDisplayLimit())
        assertEquals(200, store.setSessionDisplayLimit(999))
        assertEquals(200, store.sessionDisplayLimit())

        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        fun respond(ex: com.sun.net.httpserver.HttpExchange, code: Int, body: String) {
            val bytes = body.toByteArray(StandardCharsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "application/json")
            ex.sendResponseHeaders(code, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.createContext("/") { ex ->
            when (ex.requestURI.path) {
                "/api/auth" -> respond(ex, 200, """{"token":"jwt-lim"}""")
                "/api/sessions" -> respond(
                    ex,
                    200,
                    """{"sessions":[
                      {"id":"s1","active":true,"createdAt":1,"lastUserMessageAt":100,"metadata":{"name":"Oldest"}},
                      {"id":"s2","active":true,"createdAt":2,"lastUserMessageAt":200,"metadata":{"name":"Second"}},
                      {"id":"s3","active":true,"createdAt":3,"lastUserMessageAt":300,"metadata":{"name":"Third"}},
                      {"id":"s4","active":true,"createdAt":4,"lastUserMessageAt":400,"metadata":{"name":"Fourth"}},
                      {"id":"s5","active":true,"pinned":true,"createdAt":5,"lastUserMessageAt":50,"metadata":{"name":"Pinned"}}
                    ]}""",
                )
                else -> respond(ex, 404, """{"error":"not found"}""")
            }
        }
        server.start()
        try {
            store.save("127.0.0.1:${server.address.port}", autoLogin = false, defaultDirectory = "/w", newAccessToken = "tok", sessionDisplayLimit = 2)
            assertEquals(2, store.load().sessionDisplayLimit)
            val client = HapiClient(store)
            val group = HapiExternalSessionGroup(client, appContext = null)
            val items = group.loadSessions()
            assertEquals(2, items.size)
            assertEquals(listOf("s5", "s4"), items.map { it.id })
        } finally {
            server.stop(0)
        }
    }
}
