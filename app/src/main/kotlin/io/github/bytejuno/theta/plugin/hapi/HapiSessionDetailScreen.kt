package io.github.bytejuno.theta.plugin.hapi

import io.github.bytejuno.thetacore.sdk.RemoteActionIcon
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.rememberUpdatedState
import io.github.bytejuno.thetacore.sdk.RemoteChatAction
import io.github.bytejuno.thetacore.sdk.RemoteConversation
import io.github.bytejuno.thetacore.sdk.RemoteConversationActions
import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.bytejuno.thetacore.sdk.ui.ThetaCircularProgress
import io.github.bytejuno.thetacore.sdk.ui.ThetaDialog
import io.github.bytejuno.thetacore.sdk.ui.ThetaLinearProgress
import io.github.bytejuno.thetacore.sdk.ui.ThetaPrimaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaSecondaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaUi
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Kept for backward compatibility with existing unit tests.
internal sealed interface HapiTimelineItem {
    val key: String

    data class Message(val message: HapiMessage) : HapiTimelineItem {
        override val key: String = "msg:${message.seq}:${message.id}:${message.createdAt}"
    }

    data class Steps(val steps: List<HapiMessage>) : HapiTimelineItem {
        override val key: String = "steps:${steps.first().seq}:${steps.size}:${steps.last().seq}"
    }
}

internal fun groupHapiTimeline(messages: List<HapiMessage>): List<HapiTimelineItem> {
    val result = mutableListOf<HapiTimelineItem>()
    val pendingSteps = mutableListOf<HapiMessage>()
    fun flushSteps() {
        if (pendingSteps.isNotEmpty()) {
            result += HapiTimelineItem.Steps(pendingSteps.toList())
            pendingSteps.clear()
        }
    }
    for (msg in messages) {
        val isUser = msg.role.equals("user", ignoreCase = true)
        val isStep = !isUser && (msg.kind == "thinking" || msg.kind == "tool" || msg.kind == "tool_result" || msg.kind == "event")
        if (isStep) {
            pendingSteps += msg
        } else {
            flushSteps()
            result += HapiTimelineItem.Message(msg)
        }
    }
    flushSteps()
    return result
}

internal fun mergeHapiMessages(existing: List<HapiMessage>, incoming: List<HapiMessage>): List<HapiMessage> {
    if (existing.isEmpty()) return incoming.sortedWith(compareBy<HapiMessage> { it.seq }.thenBy { it.createdAt })
    if (incoming.isEmpty()) return existing
    val byKey = LinkedHashMap<String, HapiMessage>(existing.size + incoming.size)
    for (m in existing) {
        val k = m.id.ifBlank { "${m.seq}:${m.createdAt}:${m.kind}" }
        byKey[k] = m
    }
    for (m in incoming) {
        val k = m.id.ifBlank { "${m.seq}:${m.createdAt}:${m.kind}" }
        byKey[k] = m
    }
    return byKey.values.sortedWith(compareBy<HapiMessage> { it.seq }.thenBy { it.createdAt })
}

private fun formatHapiTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(epochMs))
}

private fun formatScheduleLabel(epochMs: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))

@Composable
internal fun HapiSessionDetailScreen(sessionId: String, client: HapiClient, onBack: () -> Unit) {
    val native = LocalHapiHost.current
    var selected by remember(client, sessionId) { mutableStateOf(sessionId) }
    androidx.compose.runtime.key(client, selected) {
        HapiSessionContent(selected, client, onBack) { id ->
            if (native != null) native.select(id) else selected = id
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HapiSessionContent(
    currentSessionId: String,
    client: HapiClient,
    onBack: () -> Unit,
    select: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val tokens = ThetaUi.tokens
    val isDark = tokens.isDark
    val canvasColor = tokens.canvas
    val appContext = LocalContext.current.applicationContext
    val native = LocalHapiHost.current
    var webRequested by remember { mutableStateOf(runCatching { client.preferWebView() }.getOrDefault(false)) }
    var webOpenTerminal by remember(currentSessionId) { mutableStateOf(false) }

    var session by remember(currentSessionId) { mutableStateOf<HapiSession?>(null) }
    // A WebView can submit actions itself. Never attach it until the matching lock is known.
    val useWebView = webRequested && session.allowsWeb(currentSessionId)
    var messages by remember(currentSessionId) { mutableStateOf<List<HapiMessage>>(emptyList()) }
    var hasMore by remember(currentSessionId) { mutableStateOf(false) }
    var nextBeforeSeq by remember(currentSessionId) { mutableStateOf<Long?>(null) }
    var nextBeforeAt by remember(currentSessionId) { mutableStateOf<Long?>(null) }
    var loadingOlder by remember(currentSessionId) { mutableStateOf(false) }

    var loading by remember(currentSessionId) { mutableStateOf(true) }
    var busy by remember(currentSessionId) { mutableStateOf(false) }
    var error by remember(currentSessionId) { mutableStateOf<String?>(null) }
    var toastBanner by remember(currentSessionId) { mutableStateOf<String?>(null) }
    val saved = remember(currentSessionId) { client.draftFor(currentSessionId) }
    var draft by saved.text
    var deliveryMode by saved.delivery
    var scheduledAt by saved.schedule
    var sseConnected by remember(currentSessionId) { mutableStateOf(false) }
    var webRefreshSeq by remember(currentSessionId) { mutableIntStateOf(0) }

    // Overlays & sheets
    var showSessionSheet by remember { mutableStateOf(false) }
    var showConfigSheet by remember { mutableStateOf(false) }
    var showFilesOverlay by remember { mutableStateOf(false) }
    var selectedToolId by remember(currentSessionId) { mutableStateOf<String?>(null) }
    var showScratchlist by remember { mutableStateOf(false) }
    var showSchedulePicker by remember { mutableStateOf(false) }

    // Commands & scratchlist
    var slashCommands by remember(currentSessionId) { mutableStateOf<List<HapiSlashCommand>>(emptyList()) }
    var skills by remember(currentSessionId) { mutableStateOf<List<HapiSlashCommand>>(emptyList()) }
    var scratchlist by remember(currentSessionId) { mutableStateOf<List<HapiScratchlistEntry>>(emptyList()) }
    var scratchBusy by remember { mutableStateOf(false) }

    val sseClient = remember(client) { HapiSseClient(client) }
    val webUrlResult = remember(currentSessionId, webOpenTerminal) {
        runCatching {
            if (webOpenTerminal) client.sessionTerminalWebUrl(currentSessionId)
            else client.sessionWebUrl(currentSessionId)
        }
    }
    val webUrl = webUrlResult.getOrNull()

    fun toggleMode(terminal: Boolean = false) {
        if (terminal && useWebView && !webOpenTerminal) {
            webOpenTerminal = true
            return
        }
        val next = if (terminal) true else !useWebView
        webOpenTerminal = terminal && next
        webRequested = next
        if (!terminal && native == null) runCatching { client.setPreferWebView(next) }
    }

    var revision by remember(currentSessionId) { mutableIntStateOf(0) }
    var patchRevision by remember(currentSessionId) { mutableIntStateOf(0) }
    fun reloadNative(silent: Boolean = false) {
        val id = currentSessionId
        val request = ++revision
        val initialPatch = patchRevision
        val initialMessages = messages
        scope.launch {
            if (!silent) {
                loading = true
                error = null
            }
            try {
                val page = client.listMessagesPage(currentSessionId, limit = 60, maxCharsPerMessage = 12_000)
                if (request != revision || currentSessionId != id || !isActive) return@launch
                messages = if (messages !== initialMessages) {
                    mergeHapiMessages(page.messages, messages)
                } else if (silent && messages.isNotEmpty() && !page.reset) {
                    mergeHapiMessages(messages, page.messages)
                } else {
                    page.messages
                }
                if (!silent || nextBeforeSeq == null || page.reset) {
                    hasMore = page.hasMore
                    nextBeforeSeq = page.nextBeforeSeq
                    nextBeforeAt = page.nextBeforeAt
                }
                val fetchedSession = runCatching { client.getSession(currentSessionId) }.getOrNull()
                    ?: runCatching { client.listSessions(activeOnly = false, limit = 60).firstOrNull { it.id == currentSessionId } }.getOrNull()
                if (request != revision || currentSessionId != id || !isActive) return@launch
                if (patchRevision == initialPatch) {
                    val fresh = fetchedSession?.takeIf { it.id == id }
                    if (fresh != null || !silent) session = fresh
                }
                if (session == null) error(HapiL10n.tr("会话不可用", "Session unavailable", appContext))
                error = null
            } catch (e: Exception) {
                if (request == revision && (!silent || session == null)) error = e.message ?: HapiL10n.tr("无法加载 HAPI 会话", "Failed to load HAPI session", appContext)
            } finally {
                if (request == revision) loading = false
            }
        }
    }

    fun loadOlder() {
        val id = currentSessionId
        val owner = revision
        val bSeq = nextBeforeSeq ?: return
        val bAt = nextBeforeAt ?: return
        if (loadingOlder) return
        scope.launch {
            loadingOlder = true
            try {
                val page = client.listMessagesPage(
                    sessionId = currentSessionId,
                    limit = 50,
                    beforeSeq = bSeq,
                    beforeAt = bAt,
                    maxCharsPerMessage = 12_000,
                )
                if (!isActive || currentSessionId != id || revision != owner) return@launch
                messages = mergeHapiMessages(page.messages, messages)
                hasMore = page.hasMore && page.nextBeforeSeq != bSeq
                nextBeforeSeq = page.nextBeforeSeq
                nextBeforeAt = page.nextBeforeAt
            } catch (e: Exception) {
                error = e.message ?: HapiL10n.tr("加载更早消息失败", "Failed to load earlier messages", appContext)
            } finally {
                loadingOlder = false
            }
        }
    }

    fun loadScratchlist() {
        if (native != null && session?.canChat != true) return
        scope.launch {
            scratchBusy = true
            scratchlist = runCatching { client.listScratchlist(currentSessionId) }.getOrDefault(scratchlist)
            scratchBusy = false
        }
    }

    LaunchedEffect(currentSessionId, useWebView) {
        if (!useWebView) {
            reloadNative(silent = false)
            launch {
                slashCommands = runCatching { client.listSlashCommands(currentSessionId) }.getOrDefault(emptyList())
                skills = runCatching { client.listSkills(currentSessionId) }.getOrDefault(emptyList())
            }
        }
    }

    LaunchedEffect(toastBanner) {
        if (toastBanner != null) {
            delay(3200L)
            toastBanner = null
        }
    }

    // Keep watching locks and removal events while a WebView or terminal is visible.
    LaunchedEffect(currentSessionId) {
        sseClient.streamSession(currentSessionId).collect { event ->
            when (event) {
                is HapiSseEvent.Connected -> {
                    sseConnected = true
                    if (event.resume == "gap") reloadNative(silent = true)
                }
                is HapiSseEvent.Heartbeat -> sseConnected = true
                is HapiSseEvent.Disconnected -> sseConnected = false
                is HapiSseEvent.SessionUpdated -> {
                    if (event.sessionId == currentSessionId) {
                        patchRevision++
                        val cur = session
                        session = if (cur != null) {
                            HapiJsonParser.applySessionPatch(cur, event.patch)
                        } else {
                            runCatching { client.getSession(currentSessionId) }.getOrNull()?.takeIf { it.id == currentSessionId }
                        }
                    }
                }
                is HapiSseEvent.MessageReceived -> {
                    if (event.sessionId == currentSessionId) {
                        messages = mergeHapiMessages(messages, event.messages)
                    }
                }
                is HapiSseEvent.MessagesConsumed -> {
                    if (event.sessionId == currentSessionId && event.localIds.isNotEmpty()) {
                        val now = System.currentTimeMillis()
                        val consumed = event.localIds.toSet()
                        messages = messages.map { m ->
                            if (m.localId != null && m.localId in consumed && m.invokedAt == null) {
                                m.copy(invokedAt = now)
                            } else m
                        }
                    }
                }
                is HapiSseEvent.MessageCancelled -> {
                    if (event.sessionId == currentSessionId) {
                        messages = messages.filterNot { it.localId == event.localId }
                    }
                }
                is HapiSseEvent.MessagesInvalidated -> {
                    if (event.sessionId == currentSessionId) reloadNative(silent = true)
                }
                is HapiSseEvent.SessionRemoved -> if (event.sessionId == currentSessionId) {
                    revision++
                    patchRevision++
                    session = null
                    messages = emptyList()
                    loading = false
                    onBack()
                }
                is HapiSseEvent.Toast -> {
                    if (event.sessionId != null && event.sessionId != currentSessionId) return@collect
                    val txt = listOf(event.title, event.body).filter { it.isNotBlank() }.joinToString(" · ")
                    if (txt.isNotBlank()) toastBanner = txt
                }
                else -> Unit
            }
        }
    }

    // Automatic polling fallback ONLY when SSE is disconnected while session is live
    val isLive = session?.active == true || session?.thinking == true
    LaunchedEffect(currentSessionId, useWebView, isLive, sseConnected) {
        if (sseConnected || (!isLive && !useWebView)) return@LaunchedEffect
        while (isActive) {
            delay(3_500L)
            if (!useWebView) reloadNative(silent = true)
            else {
                val before = patchRevision
                val latest = runCatching { client.getSession(currentSessionId) }.getOrNull()
                if (isActive && before == patchRevision) {
                    if (!latest.allowsWeb(currentSessionId)) webRequested = false
                    session = latest?.takeIf { it.id == currentSessionId }
                }
            }
        }
    }

    val richTimeline = remember(messages) { buildRichHapiTimeline(messages) }
    val allTools = remember(richTimeline) { collectTimelineTools(richTimeline) }
    val contextUsage = remember(messages, session) { HapiJsonParser.extractContextUsage(messages, session) }
    val queuedMessages = remember(messages) { HapiJsonParser.extractQueuedMessages(messages) }
    // A lock received while a sheet is open also invalidates its mutation callbacks.
    LaunchedEffect(session?.canChat) {
        if (session?.canChat == false) {
            webRequested = false
            webOpenTerminal = false
        }
        if (native != null && session?.canChat != true) {
            showConfigSheet = false
            showSchedulePicker = false
            showScratchlist = false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor)
            .then(if (native == null) Modifier.imePadding()
                else if (showFilesOverlay || useWebView) Modifier.systemBarsPadding().imePadding() else Modifier),
    ) {
        if (showFilesOverlay) {
            HapiFilesScreen(
                sessionId = currentSessionId,
                client = client,
                isDark = isDark,
                canvasColor = canvasColor,
                onClose = { showFilesOverlay = false },
            )
        } else if (useWebView && webUrl != null) {
            Column(modifier = Modifier.fillMaxSize()) {
                HapiWebMinimalBar(
                    isDark = isDark,
                    isTerminal = webOpenTerminal,
                    onBack = if (native == null) onBack else ({ webRequested = false }),
                    onSwitchNative = { toggleMode(terminal = false) },
                    onToggleTerminal = { webOpenTerminal = !webOpenTerminal },
                    onRefresh = { webRefreshSeq++ },
                )
                HapiEmbeddedWebView(
                    url = webUrl,
                    accessToken = client.configuredAccessToken(),
                    refreshSeq = webRefreshSeq,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        } else {
            HapiNativeShell(
                sessionId = currentSessionId,
                client = client,
                session = session,
                timeline = richTimeline,
                allTools = allTools,
                contextUsage = contextUsage,
                queuedMessages = queuedMessages,
                hasMore = hasMore,
                loadingOlder = loadingOlder,
                loading = loading,
                busy = busy,
                sseConnected = sseConnected,
                error = error ?: if (useWebView && webUrl == null) {
                    webUrlResult.exceptionOrNull()?.message ?: hapiUiTr("未配置 HAPI 服务器地址", "HAPI server URL is not configured")
                } else null,
                toastBanner = toastBanner,
                draft = draft,
                deliveryMode = deliveryMode,
                scheduledAt = scheduledAt,
                slashCommands = slashCommands,
                skills = skills,
                showScratchlist = showScratchlist,
                scratchlist = scratchlist,
                scratchBusy = scratchBusy,
                isDark = isDark,
                canvasColor = canvasColor,
                onBack = onBack,
                onOpenSessionSheet = { showSessionSheet = true },
                onOpenConfigSheet = { showConfigSheet = true },
                onOpenFiles = { showFilesOverlay = true },
                onSwitchWeb = { terminal -> toggleMode(terminal = terminal) },
                onOpenToolDetail = { idx -> selectedToolId = allTools.getOrNull(idx)?.id },
                onRefresh = { reloadNative(silent = false) },
                onLoadOlder = { loadOlder() },
                onDraftChange = { draft = it },
                onCycleDeliveryMode = {
                    deliveryMode = when (deliveryMode) {
                        "default" -> "steer"
                        "steer" -> "queue"
                        else -> "default"
                    }
                },
                onToggleScratchlist = {
                    showScratchlist = !showScratchlist
                    if (showScratchlist) loadScratchlist()
                },
                onSaveScratchDraft = {
                    val text = draft.trim()
                    if (text.isNotEmpty() && (native == null || session?.canChat == true)) {
                        scope.launch {
                            scratchBusy = true
                            runCatching { client.createScratchlistEntry(currentSessionId, text) }
                                .onSuccess {
                                    if (draft.trim() == text) draft = ""
                                    loadScratchlist()
                                }
                                .onFailure { error = it.message }
                            scratchBusy = false
                        }
                    }
                },
                onTakeScratch = { entry ->
                    draft = if (draft.isBlank()) entry.text else "${draft.trimEnd()}\n${entry.text}"
                    showScratchlist = false
                },
                onDeleteScratch = { entry ->
                    if (native == null || session?.canChat == true) scope.launch {
                        runCatching { client.deleteScratchlistEntry(currentSessionId, entry.entryId) }
                        loadScratchlist()
                    }
                },
                onOpenSchedule = { showSchedulePicker = true },
                onClearSchedule = { scheduledAt = null },
                onBusyChange = { busy = it },
                onErrorChange = { error = it },
                onReload = { reloadNative(silent = false) },
                onSessionSwitched = { nextId ->
                    if (nextId != currentSessionId) select(nextId)
                    else reloadNative(silent = false)
                },
                onToast = { toastBanner = it },
            )
        }
    }

    if (showSessionSheet) {
        HapiSessionHubSheet(
            currentSessionId = currentSessionId,
            client = client,
            onDismiss = { showSessionSheet = false },
            onSelectSession = { pickedId ->
                showSessionSheet = false
                if (pickedId != currentSessionId) select(pickedId)
            },
        )
    }

    if (showConfigSheet && session != null && (native == null || session?.canChat == true)) {
        HapiSessionConfigSheet(
            session = session!!,
            client = client,
            contextUsage = contextUsage,
            onDismiss = { showConfigSheet = false },
            onSessionChanged = { nextId ->
                if (nextId != currentSessionId) {
                    showConfigSheet = false
                    select(nextId)
                } else {
                    reloadNative(silent = true)
                }
            },
            onSessionDeleted = {
                showConfigSheet = false
                onBack()
            },
        )
    }

    selectedToolId?.let { id -> allTools.indexOfFirst { it.id == id } }?.takeIf { it >= 0 }?.let { idx ->
        HapiToolDetailSheet(
            tools = allTools,
            initialIndex = idx,
            isDark = isDark,
            onDismiss = { selectedToolId = null },
        )
    }

    if (showSchedulePicker && (native == null || session?.canChat == true)) {
        HapiScheduleSendDialog(
            currentScheduledAt = scheduledAt,
            onDismiss = { showSchedulePicker = false },
            onSelect = { ts ->
                scheduledAt = ts
                showSchedulePicker = false
            },
        )
    }
}

@Composable
private fun HapiGlassCircleButton(
    isDark: Boolean,
    enabled: Boolean = true,
    sizeDp: Int = 40,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
        border = BorderStroke(ThetaHairline, colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.28f)),
        shadowElevation = if (isDark) 0.dp else 1.dp,
        modifier = Modifier.size(sizeDp.dp),
    ) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
private fun HapiWebMinimalBar(
    isDark: Boolean,
    isTerminal: Boolean,
    onBack: () -> Unit,
    onSwitchNative: () -> Unit,
    onToggleTerminal: () -> Unit,
    onRefresh: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val glassBg = thetaGlassColor(isDark, colors.surfaceContainerHigh)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.28f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Surface(
            onClick = onBack,
            shape = CircleShape,
            color = glassBg,
            border = BorderStroke(ThetaHairline, hairline),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                HapiBackIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
                Text(hapiUiTr("返回", "Back"), style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Surface(
                onClick = onToggleTerminal,
                shape = CircleShape,
                color = if (isTerminal) colors.primaryContainer else glassBg,
                border = BorderStroke(ThetaHairline, hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HapiTerminalIcon(
                        tint = if (isTerminal) colors.onPrimaryContainer else colors.onSurface,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (isTerminal) hapiUiTr("网页会话", "Web") else hapiUiTr("终端", "PTY"),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isTerminal) colors.onPrimaryContainer else colors.onSurface,
                    )
                }
            }
            Surface(
                onClick = onSwitchNative,
                shape = CircleShape,
                color = glassBg,
                border = BorderStroke(ThetaHairline, hairline),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    HapiNativeChatIcon(tint = colors.primary, modifier = Modifier.size(15.dp))
                    Text(hapiUiTr("原生", "Native"), style = MaterialTheme.typography.labelMedium, color = colors.onSurface)
                }
            }
            HapiGlassCircleButton(isDark = isDark, sizeDp = 34, onClick = onRefresh) {
                HapiRefreshIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun HapiNativeShell(
    sessionId: String,
    client: HapiClient,
    session: HapiSession?,
    timeline: List<HapiRichTimelineItem>,
    allTools: List<HapiToolCallItem>,
    contextUsage: Pair<Long, Long>?,
    queuedMessages: List<HapiQueuedMessage>,
    hasMore: Boolean,
    loadingOlder: Boolean,
    loading: Boolean,
    busy: Boolean,
    sseConnected: Boolean,
    error: String?,
    toastBanner: String?,
    draft: String,
    deliveryMode: String,
    scheduledAt: Long?,
    slashCommands: List<HapiSlashCommand>,
    skills: List<HapiSlashCommand>,
    showScratchlist: Boolean,
    scratchlist: List<HapiScratchlistEntry>,
    scratchBusy: Boolean,
    isDark: Boolean,
    canvasColor: Color,
    onBack: () -> Unit,
    onOpenSessionSheet: () -> Unit,
    onOpenConfigSheet: () -> Unit,
    onOpenFiles: () -> Unit,
    onSwitchWeb: (Boolean) -> Unit,
    onOpenToolDetail: (Int) -> Unit,
    onRefresh: () -> Unit,
    onLoadOlder: () -> Unit,
    onDraftChange: (String) -> Unit,
    onCycleDeliveryMode: () -> Unit,
    onToggleScratchlist: () -> Unit,
    onSaveScratchDraft: () -> Unit,
    onTakeScratch: (HapiScratchlistEntry) -> Unit,
    onDeleteScratch: (HapiScratchlistEntry) -> Unit,
    onOpenSchedule: () -> Unit,
    onClearSchedule: () -> Unit,
    onBusyChange: (Boolean) -> Unit,
    onErrorChange: (String?) -> Unit,
    onReload: () -> Unit,
    onSessionSwitched: (String) -> Unit,
    onToast: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val appContext = LocalContext.current.applicationContext
    val native = LocalHapiHost.current
    val currentSession by rememberUpdatedState(session)
    @Composable
    fun HapiComposerExtras() {
        val hairline = colors.outlineVariant.copy(alpha = 0.35f)
        // Queued & scheduled messages bar
        if (queuedMessages.isNotEmpty()) {
            HapiQueuedMessagesBar(
                items = queuedMessages,
                isDark = isDark,
                onSteer = { qm ->
                    scope.launch {
                        runCatching {
                            check(native == null || currentSession?.let { it.id == sessionId && it.canChat } == true)
                            client.steerQueuedMessage(sessionId, qm.id)
                        }
                            .onSuccess { onToast(HapiL10n.tr("已插话", "Steered", appContext)); onReload() }
                            .onFailure { onErrorChange(it.message) }
                    }
                },
                onCancel = { qm ->
                    scope.launch {
                        runCatching {
                            check(native == null || currentSession?.let { it.id == sessionId && it.canChat } == true)
                            client.cancelQueuedMessage(sessionId, qm.id)
                        }
                            .onSuccess { onReload() }
                            .onFailure { onErrorChange(it.message) }
                    }
                },
            )
        }

        // Scratchlist drawer
        if (showScratchlist) {
            HapiScratchlistDrawer(
                entries = scratchlist,
                busy = scratchBusy,
                canSaveDraft = draft.isNotBlank(),
                isDark = isDark,
                onSaveDraft = onSaveScratchDraft,
                onTake = onTakeScratch,
                onDelete = onDeleteScratch,
                onClose = onToggleScratchlist,
            )
        }

        // Slash command / $ skill autocomplete popup
        val autocomplete = remember(draft, slashCommands, skills) {
            when {
                draft.startsWith("/") && !draft.contains(' ') -> {
                    val prefix = draft.removePrefix("/").lowercase()
                    val list = slashCommands.ifEmpty {
                        listOf(
                            HapiSlashCommand("help", HapiL10n.tr("查看帮助", "Help", appContext)),
                            HapiSlashCommand("compact", HapiL10n.tr("压缩上下文", "Compact context", appContext)),
                            HapiSlashCommand("clear", HapiL10n.tr("清空当前对话", "Clear conversation", appContext)),
                        )
                    }
                    "/" to list.filter { it.name.lowercase().startsWith(prefix) }.take(6)
                }
                draft.startsWith("$") && !draft.contains(' ') -> {
                    val prefix = draft.removePrefix("$").lowercase()
                    "$" to skills.filter { it.name.lowercase().startsWith(prefix) }.take(6)
                }
                else -> null
            }
        }
        if (autocomplete != null && autocomplete.second.isNotEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest),
                border = BorderStroke(ThetaHairline, hairline),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(vertical = 4.dp)) {
                    autocomplete.second.forEach { cmd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onDraftChange("${autocomplete.first}${cmd.name} ") }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "${autocomplete.first}${cmd.name}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                color = colors.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (cmd.description.isNotBlank()) {
                                Text(
                                    text = cmd.description,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

    }

    if (native != null) {
        val writable = session?.id == sessionId && session.canChat
        val rows = remember(timeline) { timeline.toNativeMessages(onOpenToolDetail) }
        fun label(zh: String, en: String) = HapiL10n.tr(zh, en, appContext)
        val approvals = remember(session?.pendingPermissions) {
            session?.pendingPermissions.orEmpty().map { permission ->
                permission.nativeApproval(::label) { decision, answers ->
                    val now = currentSession
                    check(now?.id == sessionId && now.canChat && permission in now.pendingPermissions)
                    client.respondPermission(sessionId, permission.requestId, decision, answers,
                        instanceId = permission.instanceId)
                    onReload()
                }
            }
        }
        val mode = when (deliveryMode) {
            "queue" -> label("排队", "Queue")
            "steer" -> label("插话", "Steer")
            else -> label("默认发送", "Default delivery")
        }
        fun control(reopen: Boolean) {
            val now = currentSession ?: return
            if (now.id != sessionId || now.readOnly || busy || loading) return
            if (if (reopen) !now.archived else !now.terminalOwned) return
            onBusyChange(true)
            scope.launch {
                try {
                    if (reopen) onSessionSwitched(client.reopenSession(sessionId))
                    else {
                        client.switchToRemote(sessionId)
                        onReload()
                    }
                } catch (e: Exception) {
                    onErrorChange(e.message)
                } finally {
                    onBusyChange(false)
                }
            }
        }
        native.Conversation(
            RemoteConversation(
                sessionId, session?.name.orEmpty().ifBlank { "HAPI" }, session?.agent.orEmpty(),
                rows, approvals, loading, session?.thinking == true, busy || scratchBusy, session?.readOnly != false,
                notice = listOfNotNull(toastBanner, session?.waitingReason,
                    scheduledAt?.let { formatScheduleLabel(it) } ?: mode.takeIf { deliveryMode != "default" })
                    .joinToString(" · "),
                error = error.orEmpty(), model = session?.model.orEmpty(), draft = draft,
                details = listOfNotNull(session?.host, session?.path, session?.reasoningEffort,
                    session?.permissionMode, contextUsage?.let { "${it.first} / ${it.second}" },
                    if (sseConnected) "SSE" else label("未连接实时流", "Stream offline")),
            ),
            RemoteConversationActions(
                edit = onDraftChange,
                send = { text ->
                    val target = deliverHapi(sessionId, { currentSession }, { client.resumeSession(it) }, client::getSession) {
                        client.sendMessage(it, text.trim(), deliveryMode = deliveryMode.takeIf { it != "default" },
                            resumeIfInactive = false, scheduledAt = scheduledAt)
                    }
                    if (draft == text) onDraftChange("")
                    if (scheduledAt != null) {
                        onClearSchedule()
                        onToast(label("已安排定时发送", "Scheduled"))
                    }
                    onSessionSwitched(target)
                },
                stop = {
                    val now = currentSession
                    check(now?.id == sessionId && now.canChat && now.thinking)
                    client.abortSession(sessionId)
                    onReload()
                },
                refresh = onRefresh, older = onLoadOlder.takeIf { hasMore && !loadingOlder },
                configure = onOpenConfigSheet,
                requestControl = when {
                    session == null || session.readOnly -> null
                    session.archived -> RemoteChatAction(label("重新打开会话", "Reopen session")) { control(true) }
                    session.terminalOwned -> RemoteChatAction(label("接管到远程控制", "Take remote control")) { control(false) }
                    else -> null
                },
                shortcuts = buildList {
                    add(RemoteChatAction(label("全部会话", "All sessions"), writes = false,
                        icon = RemoteActionIcon.SESSIONS, invoke = onOpenSessionSheet))
                    add(RemoteChatAction(label("文件与改动", "Files and changes"), writes = false,
                        icon = RemoteActionIcon.FILES, invoke = onOpenFiles))
                    add(RemoteChatAction(mode, true, RemoteActionIcon.DELIVERY, onCycleDeliveryMode))
                    add(RemoteChatAction(label("草稿列表", "Scratchlist"), true, RemoteActionIcon.DRAFTS, onToggleScratchlist))
                    add(RemoteChatAction(label("定时发送", "Schedule"), true, RemoteActionIcon.SCHEDULE, onOpenSchedule))
                    if (scheduledAt != null) add(RemoteChatAction(label("取消定时", "Clear schedule"), true, RemoteActionIcon.CLEAR, onClearSchedule))
                    add(RemoteChatAction(label("终端", "Terminal"), true, RemoteActionIcon.TERMINAL) { onSwitchWeb(true) })
                    add(RemoteChatAction("HAPI Web", true, RemoteActionIcon.WEB) { onSwitchWeb(false) })
                },
            ),
        ) {
            if (writable && !loading && !busy && (queuedMessages.isNotEmpty() || showScratchlist ||
                    draft.startsWith("/") || draft.startsWith("$"))) {
                Column(Modifier.fillMaxWidth().heightIn(max = 208.dp).verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp)) { HapiComposerExtras() }
            }
        }
        return
    }
    val listState = rememberLazyListState()

    val answeredGroups = remember(timeline) { answeredHapiGroups(timeline) }
    val toolGlobalIndexMap = remember(allTools) {
        allTools.mapIndexed { idx, t -> t.id to idx }.toMap()
    }

    var topHeightPx by remember { mutableIntStateOf(0) }
    var bottomHeightPx by remember { mutableIntStateOf(0) }
    var initializedScroll by remember(sessionId) { mutableStateOf(false) }
    var topMoreOpen by remember { mutableStateOf(false) }

    LaunchedEffect(sessionId, timeline.size, session?.thinking) {
        if (timeline.isEmpty()) return@LaunchedEffect
        val extra = (if (hasMore) 1 else 0) + (if (session?.thinking == true) 1 else 0)
        val lastIdx = timeline.size - 1 + extra
        if (!initializedScroll) {
            listState.scrollToItem(lastIdx.coerceAtLeast(0))
            initializedScroll = true
        } else {
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            if (lastVisible >= lastIdx - 3) {
                listState.animateScrollToItem(lastIdx.coerceAtLeast(0))
            }
        }
    }

    val topPadding = with(density) { topHeightPx.toDp() }.coerceAtLeast(64.dp)
    val bottomPadding = with(density) { bottomHeightPx.toDp() }.coerceAtLeast(116.dp)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.26f)

    Box(modifier = Modifier.fillMaxSize()) {
        if (loading && timeline.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ThetaCircularProgress(size = 28.dp, strokeWidth = 2.5.dp)
            }
        } else if (timeline.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = topPadding, bottom = bottomPadding, start = 28.dp, end = 28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (error != null) {
                        Surface(
                            color = colors.errorContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = error,
                                color = colors.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                    HapiFlavorIcon(session?.agent.orEmpty(), modifier = Modifier.size(32.dp))
                    Text(
                        text = session?.name ?: hapiUiTr("HAPI 会话", "HAPI session"),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface,
                    )
                    Text(
                        text = if (error != null) {
                            hapiUiTr("加载失败，可刷新重试或切网页视图。", "Failed to load. Refresh or switch to Web mode.")
                        } else {
                            hapiUiTr("暂无历史消息，发送第一条指令开始协作。", "No messages yet. Send a message below to start.")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = topPadding + 6.dp,
                    bottom = bottomPadding + 12.dp,
                    start = 15.dp,
                    end = 15.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (hasMore) {
                    item(key = "load-older") {
                        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Surface(
                                onClick = onLoadOlder,
                                enabled = !loadingOlder,
                                shape = CircleShape,
                                color = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest),
                                border = BorderStroke(ThetaHairline, hairline),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (loadingOlder) ThetaCircularProgress(size = 13.dp, strokeWidth = 1.8.dp)
                                    Text(
                                        text = if (loadingOlder) hapiUiTr("加载中…", "Loading…") else hapiUiTr("加载更早消息", "Load earlier messages"),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.primary,
                                    )
                                }
                            }
                        }
                    }
                }

                error?.let { msg ->
                    item(key = "error-banner") {
                        Surface(
                            color = colors.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = msg,
                                color = colors.onErrorContainer,
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            )
                        }
                    }
                }

                itemsIndexed(timeline, key = { _, item -> item.key }) { _, item ->
                    when (item) {
                        is HapiRichTimelineItem.UserMessage -> HapiUserBubble(msg = item.message)
                        is HapiRichTimelineItem.AssistantMessage -> HapiAssistantMessage(msg = item.message)
                        is HapiRichTimelineItem.ToolGroup -> HapiToolRows(
                            group = item,
                            answered = item.key in answeredGroups,
                            isDark = isDark,
                            onTapTool = { tool ->
                                val globalIdx = toolGlobalIndexMap[tool.id] ?: 0
                                onOpenToolDetail(globalIdx)
                            },
                        )
                        is HapiRichTimelineItem.EventChip -> HapiEventChipRow(msg = item.message, isDark = isDark)
                    }
                }

                if (session?.thinking == true) {
                    item(key = "thinking-pulse") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        ) {
                            ThetaCircularProgress(size = 13.dp, strokeWidth = 1.8.dp)
                            Text(
                                text = hapiUiTr("思考中…", "Considering…"),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        // Top Floating Glass Chrome matching iphone-chat.webp
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .onSizeChanged { topHeightPx = it.height }
                .background(
                    Brush.verticalGradient(
                        0f to canvasColor,
                        0.82f to canvasColor.copy(alpha = 0.94f),
                        1f to canvasColor.copy(alpha = 0f),
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    HapiGlassCircleButton(isDark = isDark, onClick = onBack) {
                        HapiBackIcon(tint = colors.onSurface)
                    }

                    // Centered session title pill with Flavor icon & live dot
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable(onClick = onOpenSessionSheet)
                            .padding(horizontal = 6.dp, vertical = 3.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = session?.name ?: hapiUiTr("HAPI 会话", "HAPI session"),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            HapiFlavorIcon(session?.agent.orEmpty(), modifier = Modifier.size(12.dp))
                            val sub = session?.let { s ->
                                listOfNotNull(
                                    s.agent.replaceFirstChar { it.uppercase() }.takeIf { it.isNotBlank() },
                                    s.host.ifBlank { s.path.substringAfterLast('/') }.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                            }.orEmpty().ifBlank { hapiUiTr("切换或新建会话", "Switch or create session") }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sseConnected) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF2E9E5B)),
                                )
                            }
                        }
                    }

                    // Unified right glass capsule: ⚙ + ⋯ (matching iphone-chat.webp)
                    Surface(
                        shape = CircleShape,
                        color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                        border = BorderStroke(ThetaHairline, hairline),
                        shadowElevation = if (isDark) 0.dp else 1.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 3.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = session != null, onClick = onOpenConfigSheet),
                                contentAlignment = Alignment.Center,
                            ) {
                                HapiGearIcon(tint = colors.onSurface, modifier = Modifier.size(18.dp))
                            }
                            Box {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .clickable { topMoreOpen = true },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    HapiMoreHorizIcon(tint = colors.onSurface, modifier = Modifier.size(18.dp))
                                }
                                DropdownMenu(expanded = topMoreOpen, onDismissRequest = { topMoreOpen = false }) {
                                    DropdownMenuItem(
                                        text = { Text(hapiUiTr("文件与 Git 差异", "Files & Git diff")) },
                                        leadingIcon = { HapiFolderIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                        onClick = { topMoreOpen = false; onOpenFiles() },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(hapiUiTr("网页视图", "Web view")) },
                                        leadingIcon = { HapiGlobeIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                        onClick = { topMoreOpen = false; onSwitchWeb(false) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(hapiUiTr("远程终端 (Web PTY)", "Remote terminal (PTY)")) },
                                        leadingIcon = { HapiTerminalIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                        onClick = { topMoreOpen = false; onSwitchWeb(true) },
                                    )
                                    session?.let { s ->
                                        val isPinned = s.pinned || s.globalPinned
                                        DropdownMenuItem(
                                            text = { Text(if (isPinned) hapiUiTr("取消置顶", "Unpin") else hapiUiTr("置顶会话", "Pin session")) },
                                            leadingIcon = { HapiPinIcon(tint = colors.onSurface, modifier = Modifier.size(15.dp)) },
                                            onClick = {
                                                topMoreOpen = false
                                                scope.launch {
                                                    runCatching { client.setSessionPin(sessionId, if (isPinned) "none" else "project") }
                                                        .onSuccess { onToast(if (isPinned) HapiL10n.tr("已取消置顶", "Unpinned", appContext) else HapiL10n.tr("已置顶", "Pinned", appContext)); onReload() }
                                                        .onFailure { onErrorChange(it.message) }
                                                }
                                            },
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text(hapiUiTr("刷新", "Refresh")) },
                                        leadingIcon = { HapiRefreshIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                        onClick = { topMoreOpen = false; onRefresh() },
                                    )
                                }
                            }
                        }
                    }
                }

                toastBanner?.let { banner ->
                    Surface(
                        color = colors.primaryContainer.copy(alpha = 0.92f),
                        shape = CircleShape,
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        // Bottom Floating Stack
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomHeightPx = it.height }
                .background(
                    Brush.verticalGradient(
                        0f to canvasColor.copy(alpha = 0f),
                        0.26f to canvasColor.copy(alpha = 0.90f),
                        1f to canvasColor.copy(alpha = 0.98f),
                    ),
                )
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Pending Approvals & Questions
            session?.pendingPermissions.orEmpty().forEach { perm ->
                if (perm.isQuestion && perm.questions.isNotEmpty()) {
                    HapiQuestionBanner(
                        perm = perm,
                        busy = busy,
                        onSubmit = { answersJson ->
                            scope.launch {
                                onBusyChange(true)
                                try {
                                    client.respondPermission(
                                        sessionId = sessionId,
                                        requestId = perm.requestId,
                                        decision = "approved",
                                        answers = answersJson,
                                        instanceId = perm.instanceId,
                                    )
                                    onReload()
                                } catch (e: Exception) {
                                    onErrorChange(e.message ?: HapiL10n.tr("提交回答失败", "Submit failed", appContext))
                                } finally {
                                    onBusyChange(false)
                                }
                            }
                        },
                        onDismiss = {
                            scope.launch {
                                onBusyChange(true)
                                try {
                                    client.respondPermission(sessionId, perm.requestId, "denied", instanceId = perm.instanceId)
                                    onReload()
                                } catch (e: Exception) {
                                    onErrorChange(e.message)
                                } finally {
                                    onBusyChange(false)
                                }
                            }
                        },
                    )
                } else {
                    HapiPermissionBanner(
                        perm = perm,
                        busy = busy,
                        onDecide = { decision ->
                            scope.launch {
                                onBusyChange(true)
                                try {
                                    client.respondPermission(sessionId, perm.requestId, decision, instanceId = perm.instanceId)
                                    onReload()
                                } catch (e: Exception) {
                                    onErrorChange(e.message ?: HapiL10n.tr("审批失败", "Approval failed", appContext))
                                } finally {
                                    onBusyChange(false)
                                }
                            }
                        },
                    )
                }
            }

            HapiComposerExtras()

            // Official-style Floating Composer Cabin (iphone-chat.webp)
            HapiFloatingComposerCabin(
                session = session,
                draft = draft,
                deliveryMode = deliveryMode,
                scheduledAt = scheduledAt,
                contextUsage = contextUsage,
                busy = busy,
                isDark = isDark,
                onDraftChange = onDraftChange,
                onOpenFiles = onOpenFiles,
                onInsertSlash = { if (!draft.startsWith("/")) onDraftChange("/$draft") },
                onCycleDeliveryMode = onCycleDeliveryMode,
                onOpenWeb = { onSwitchWeb(false) },
                onToggleScratchlist = onToggleScratchlist,
                onOpenSchedule = onOpenSchedule,
                onClearSchedule = onClearSchedule,
                onAbort = {
                    scope.launch {
                        onBusyChange(true)
                        try {
                            client.abortSession(sessionId)
                            onReload()
                        } catch (e: Exception) {
                            onErrorChange(e.message ?: HapiL10n.tr("中止失败", "Abort failed", appContext))
                        } finally {
                            onBusyChange(false)
                        }
                    }
                },
                onSend = {
                    val text = draft.trim()
                    if (text.isBlank()) return@HapiFloatingComposerCabin
                    scope.launch {
                        onBusyChange(true)
                        onErrorChange(null)
                        try {
                            val inactive = session?.active == false
                            var targetId = sessionId
                            if (inactive) {
                                targetId = client.resumeSession(sessionId)
                            }
                            client.sendMessage(
                                sessionId = targetId,
                                text = text,
                                deliveryMode = deliveryMode.takeIf { it != "default" },
                                resumeIfInactive = false,
                                scheduledAt = scheduledAt,
                            )
                            onDraftChange("")
                            if (scheduledAt != null) {
                                onClearSchedule()
                                onToast(HapiL10n.tr("已安排定时发送", "Scheduled", appContext))
                            }
                            onSessionSwitched(targetId)
                        } catch (e: Exception) {
                            onErrorChange(e.message ?: HapiL10n.tr("发送失败", "Send failed", appContext))
                        } finally {
                            onBusyChange(false)
                        }
                    }
                },
            )
        }
    }
}

@Composable
private fun HapiUserBubble(msg: HapiMessage) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Surface(
            color = colors.primaryContainer.copy(alpha = 0.85f),
            contentColor = colors.onPrimaryContainer,
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
            modifier = Modifier
                .widthIn(max = 320.dp)
                .padding(start = 48.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 15.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (msg.attachments.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        msg.attachments.forEach { att ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = colors.surface.copy(alpha = 0.55f),
                            ) {
                                Text(
                                    text = att.filename,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurface,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                        }
                    }
                }
                if (msg.text.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 23.sp),
                        )
                    }
                }
            }
        }
        val ts = buildList {
            msg.scheduledAt?.let { add(hapiUiTr("定时 ${formatScheduleLabel(it)}", "Scheduled ${formatScheduleLabel(it)}")) }
            formatHapiTime(msg.createdAt).takeIf { it.isNotEmpty() }?.let(::add)
        }.joinToString(" · ")
        if (ts.isNotEmpty()) {
            Text(
                text = ts,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.62f),
                modifier = Modifier.padding(end = 4.dp),
            )
        }
    }
}

@Composable
private fun HapiAssistantMessage(msg: HapiMessage) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var copied by remember(msg.id, msg.seq) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1600)
            copied = false
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        HapiMarkdownText(markdown = msg.text, modifier = Modifier.fillMaxWidth())
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        copyToClipboard(context, "HAPI reply", msg.text)
                        copied = true
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (copied) HapiCheckIcon(tint = colors.primary)
                else HapiCopyIcon(tint = colors.onSurfaceVariant.copy(alpha = 0.72f))
                Text(
                    text = if (copied) hapiUiTr("已复制", "Copied") else hapiUiTr("复制", "Copy"),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (copied) colors.primary else colors.onSurfaceVariant.copy(alpha = 0.72f),
                )
            }
            val meta = listOfNotNull(
                msg.model?.substringAfterLast('/')?.takeIf { it.isNotBlank() },
                formatHapiTime(msg.createdAt).takeIf { it.isNotEmpty() },
            ).joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.58f),
                )
            }
        }
    }
}

@Composable
private fun HapiToolRows(
    group: HapiRichTimelineItem.ToolGroup,
    answered: Boolean,
    isDark: Boolean,
    onTapTool: (HapiToolCallItem) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val okColor = if (isDark) Color(0xFF7DE2A4) else Color(0xFF1B7A43)
    var thoughtsExpanded by remember(group.key, answered) { mutableStateOf(false) }
    var expanded by remember(group.key, answered) { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth()) {
        if (answered && group.tools.isNotEmpty()) {
            val count = group.tools.size
            val failures = group.tools.count { it.status == HapiToolCallStatus.ERROR }
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 36.dp)
                    .clickable { expanded = !expanded }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (failures > 0) hapiUiTr("$count 次调用，$failures 次失败", "$count tools, $failures failed")
                    else hapiUiTr("已调用工具 $count 次", "Tools used ($count)"),
                    color = if (failures > 0) colors.error else colors.onSurfaceVariant,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (expanded) HapiChevronDownIcon(tint = colors.onSurfaceVariant)
                else HapiChevronRightIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
            }
            if (!expanded) return@Column
        }
        if (group.thoughts.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { thoughtsExpanded = !thoughtsExpanded }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(colors.primary.copy(alpha = 0.7f)),
                )
                Text(
                    text = if (group.thoughts.size == 1) {
                        hapiUiTr("思考过程", "Reasoning")
                    } else {
                        hapiUiTr("思考过程 (${group.thoughts.size})", "Reasoning (${group.thoughts.size})")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                HapiChevronDownIcon(tint = colors.onSurfaceVariant.copy(alpha = 0.65f))
            }
            if (thoughtsExpanded) {
                Column(
                    modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    group.thoughts.forEach { t ->
                        Text(
                            text = t.text,
                            style = MaterialTheme.typography.bodySmall.copy(lineHeight = 18.sp),
                            color = colors.onSurfaceVariant,
                            maxLines = 12,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        group.tools.forEach { tool ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 36.dp)
                    .clickable { onTapTool(tool) }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HapiToolKindIcon(
                    canonicalName = tool.canonicalName,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(15.dp),
                )
                Text(
                    text = tool.canonicalName,
                    modifier = Modifier.widthIn(max = 132.dp),
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    maxLines = 1,
                )
                Text(
                    text = tool.summary,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                when (tool.status) {
                    HapiToolCallStatus.COMPLETED -> HapiCheckIcon(tint = okColor, modifier = Modifier.size(13.dp))
                    HapiToolCallStatus.ERROR -> HapiCloseIcon(tint = colors.error, modifier = Modifier.size(12.dp))
                    HapiToolCallStatus.RUNNING -> ThetaCircularProgress(size = 12.dp, strokeWidth = 1.6.dp)
                }
            }
        }
    }
}

@Composable
private fun HapiEventChipRow(msg: HapiMessage, isDark: Boolean) {
    val colors = MaterialTheme.colorScheme
    val isErr = msg.eventType == "error" || msg.eventType == "api-error" || msg.eventType == "limit-reached"
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Surface(
            shape = CircleShape,
            color = if (isErr) colors.errorContainer.copy(alpha = 0.72f)
            else thetaCardColor(isDark, colors.surfaceContainerHigh, colors.surfaceContainerLow),
            border = if (isErr) null else BorderStroke(ThetaHairline, colors.outlineVariant.copy(alpha = 0.28f)),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (isErr) HapiWarningIcon(tint = colors.onErrorContainer, modifier = Modifier.size(12.dp))
                Text(
                    text = msg.text,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isErr) colors.onErrorContainer else colors.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HapiPermissionBanner(
    perm: HapiPermissionRequest,
    busy: Boolean,
    onDecide: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.errorContainer.copy(alpha = 0.90f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = if (HapiL10n.isChineseUi()) "权限审批：${perm.tool}" else "Permission Request: ${perm.tool}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onErrorContainer,
            )
            if (perm.argumentsPreview.isNotBlank()) {
                Text(
                    text = perm.argumentsPreview,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onErrorContainer,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThetaPrimaryButton(enabled = !busy, cornerRadius = 20.dp, onClick = { onDecide("approved") }) {
                    Text(hapiUiTr("允许", "Allow"), style = MaterialTheme.typography.labelMedium)
                }
                ThetaSecondaryButton(enabled = !busy, cornerRadius = 20.dp, onClick = { onDecide("approved_for_session") }) {
                    Text(hapiUiTr("本会话允许", "Allow session"), style = MaterialTheme.typography.labelMedium)
                }
                ThetaSecondaryButton(enabled = !busy, cornerRadius = 20.dp, onClick = { onDecide("denied") }) {
                    Text(hapiUiTr("拒绝", "Deny"), style = MaterialTheme.typography.labelMedium)
                }
                ThetaSecondaryButton(enabled = !busy, cornerRadius = 20.dp, onClick = { onDecide("abort") }) {
                    Text(hapiUiTr("中止", "Abort"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun HapiQuestionBanner(
    perm: HapiPermissionRequest,
    busy: Boolean,
    onSubmit: (kotlinx.serialization.json.JsonObject) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val selected = remember(perm.requestId) { mutableStateMapOf<String, Set<String>>() }
    val customText = remember(perm.requestId) { mutableStateMapOf<String, String>() }
    val useNested = perm.tool.equals("request_user_input", ignoreCase = true)

    Surface(
        color = colors.primaryContainer.copy(alpha = 0.90f),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .heightIn(max = 280.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = hapiUiTr("Agent 需要你的回答", "Input requested"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onPrimaryContainer,
            )
            perm.questions.forEach { q ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = q.question,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = colors.onPrimaryContainer,
                    )
                    if (q.options.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            q.options.forEach { opt ->
                                val currentSet = selected[q.id].orEmpty()
                                val isChosen = opt.label in currentSet
                                Surface(
                                    onClick = {
                                        selected[q.id] = if (q.multiSelect) {
                                            if (isChosen) currentSet - opt.label else currentSet + opt.label
                                        } else {
                                            setOf(opt.label)
                                        }
                                    },
                                    shape = CircleShape,
                                    color = if (isChosen) colors.primary else colors.surface.copy(alpha = 0.85f),
                                ) {
                                    Text(
                                        text = opt.label,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isChosen) colors.onPrimary else colors.onSurface,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = colors.surface.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
                            val cur = customText[q.id].orEmpty()
                            if (cur.isEmpty()) {
                                Text(
                                    text = hapiUiTr("或输入自定义回答…", "Or type a custom answer…"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.65f),
                                )
                            }
                            BasicTextField(
                                value = cur,
                                onValueChange = { customText[q.id] = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThetaPrimaryButton(
                    enabled = !busy,
                    cornerRadius = 20.dp,
                    onClick = {
                        val payload = buildJsonObject {
                            perm.questions.forEach { q ->
                                val picks = selected[q.id].orEmpty().toMutableList()
                                val free = customText[q.id]?.trim().orEmpty()
                                if (free.isNotEmpty()) picks += free
                                val key = if (useNested) q.id else q.question
                                if (useNested) {
                                    put(key, buildJsonObject {
                                        put("answers", JsonArray(picks.map { JsonPrimitive(it) }))
                                    })
                                } else {
                                    put(key, JsonArray(picks.map { JsonPrimitive(it) }))
                                }
                            }
                        }
                        onSubmit(payload)
                    },
                ) { Text(hapiUiTr("提交", "Submit"), style = MaterialTheme.typography.labelMedium) }
                ThetaSecondaryButton(enabled = !busy, cornerRadius = 20.dp, onClick = onDismiss) {
                    Text(hapiUiTr("取消", "Dismiss"), style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun HapiQueuedMessagesBar(
    items: List<HapiQueuedMessage>,
    isDark: Boolean,
    onSteer: (HapiQueuedMessage) -> Unit,
    onCancel: (HapiQueuedMessage) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest),
        border = BorderStroke(ThetaHairline, colors.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.take(3).forEach { qm ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (qm.scheduledAt != null) HapiClockIcon(tint = colors.primary, modifier = Modifier.size(13.dp))
                    Text(
                        text = qm.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (qm.scheduledAt == null) {
                        Text(
                            text = hapiUiTr("插话", "Steer"),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onSteer(qm) }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .clickable { onCancel(qm) },
                        contentAlignment = Alignment.Center,
                    ) {
                        HapiCloseIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun HapiScratchlistDrawer(
    entries: List<HapiScratchlistEntry>,
    busy: Boolean,
    canSaveDraft: Boolean,
    isDark: Boolean,
    onSaveDraft: () -> Unit,
    onTake: (HapiScratchlistEntry) -> Unit,
    onDelete: (HapiScratchlistEntry) -> Unit,
    onClose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest),
        border = BorderStroke(ThetaHairline, colors.outlineVariant.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = hapiUiTr("草稿箱 (Scratchlist)", "Scratchlist"),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (canSaveDraft) {
                        Surface(onClick = onSaveDraft, shape = CircleShape, color = colors.primaryContainer) {
                            Text(
                                text = hapiUiTr("存为草稿", "Save draft"),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Box(
                        modifier = Modifier.size(24.dp).clip(CircleShape).clickable(onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        HapiCloseIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
                    }
                }
            }
            if (busy && entries.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
                    ThetaCircularProgress(size = 16.dp, strokeWidth = 2.dp)
                }
            } else if (entries.isEmpty()) {
                Text(
                    text = hapiUiTr("暂无草稿，可在输入框写内容后点击「存为草稿」。", "No drafts yet. Type below and tap Save draft."),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            } else {
                entries.take(4).forEach { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.surfaceContainerHigh.copy(alpha = 0.55f))
                            .clickable { onTake(entry) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = entry.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier.size(24.dp).clip(CircleShape).clickable { onDelete(entry) },
                            contentAlignment = Alignment.Center,
                        ) {
                            HapiTrashIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HapiFloatingComposerCabin(
    session: HapiSession?,
    draft: String,
    deliveryMode: String,
    scheduledAt: Long?,
    contextUsage: Pair<Long, Long>?,
    busy: Boolean,
    isDark: Boolean,
    onDraftChange: (String) -> Unit,
    onOpenFiles: () -> Unit,
    onInsertSlash: () -> Unit,
    onCycleDeliveryMode: () -> Unit,
    onOpenWeb: () -> Unit,
    onToggleScratchlist: () -> Unit,
    onOpenSchedule: () -> Unit,
    onClearSchedule: () -> Unit,
    onAbort: () -> Unit,
    onSend: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isThinking = session?.thinking == true
    val canSend = !busy && draft.isNotBlank()
    val showStopOnMain = isThinking && draft.isBlank()
    var plusMenuOpen by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest),
        border = BorderStroke(ThetaHairline, colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.28f)),
        shadowElevation = if (isDark) 0.dp else 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(start = 15.dp, end = 10.dp, top = 12.dp, bottom = 9.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            scheduledAt?.let { ts ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(shape = CircleShape, color = colors.primaryContainer.copy(alpha = 0.72f)) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            HapiClockIcon(tint = colors.onPrimaryContainer, modifier = Modifier.size(12.dp))
                            Text(
                                text = formatScheduleLabel(ts),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimaryContainer,
                            )
                            Box(
                                modifier = Modifier.size(16.dp).clip(CircleShape).clickable(onClick = onClearSchedule),
                                contentAlignment = Alignment.Center,
                            ) {
                                HapiCloseIcon(tint = colors.onPrimaryContainer, modifier = Modifier.size(10.dp))
                            }
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 24.dp, max = 120.dp),
            ) {
                if (draft.isEmpty()) {
                    Text(
                        text = hapiUiTr("给代理发消息…", "Message the agent…"),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant.copy(alpha = 0.62f),
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
                    cursorBrush = SolidColor(colors.primary),
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // Bottom action row matching iphone-chat.webp: + , tray , clock , context% , ↑/■
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        Surface(
                            onClick = { plusMenuOpen = true },
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                            modifier = Modifier.size(34.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                HapiPlusIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
                            }
                        }
                        DropdownMenu(expanded = plusMenuOpen, onDismissRequest = { plusMenuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text(hapiUiTr("文件与 Git 差异", "Files & Git diff")) },
                                leadingIcon = { HapiFolderIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                onClick = { plusMenuOpen = false; onOpenFiles() },
                            )
                            DropdownMenuItem(
                                text = { Text(hapiUiTr("插入 / 命令", "Slash command")) },
                                onClick = { plusMenuOpen = false; onInsertSlash() },
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        when (deliveryMode) {
                                            "steer" -> hapiUiTr("投递：插话 (Steer)", "Delivery: Steer")
                                            "queue" -> hapiUiTr("投递：排队 (Queue)", "Delivery: Queue")
                                            else -> hapiUiTr("投递：默认", "Delivery: Default")
                                        },
                                    )
                                },
                                onClick = { plusMenuOpen = false; onCycleDeliveryMode() },
                            )
                            DropdownMenuItem(
                                text = { Text(hapiUiTr("打开网页 / 远程终端", "Open Web / Terminal")) },
                                leadingIcon = { HapiGlobeIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp)) },
                                onClick = { plusMenuOpen = false; onOpenWeb() },
                            )
                        }
                    }

                    Surface(
                        onClick = onToggleScratchlist,
                        shape = CircleShape,
                        color = Color.Transparent,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HapiTrayIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(17.dp))
                        }
                    }

                    Surface(
                        onClick = onOpenSchedule,
                        shape = CircleShape,
                        color = if (scheduledAt != null) colors.primaryContainer.copy(alpha = 0.72f) else Color.Transparent,
                        modifier = Modifier.size(34.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HapiClockIcon(
                                tint = if (scheduledAt != null) colors.primary else colors.onSurfaceVariant,
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }

                    contextUsage?.let { (used, window) ->
                        val pct = ((used.toFloat() / window.coerceAtLeast(1L)) * 100f).toInt().coerceIn(0, 100)
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh.copy(alpha = 0.75f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(if (pct >= 85) colors.error else colors.primary),
                                )
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = if (pct >= 85) colors.error else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // Circular Send ↑ or Stop ■ button
                Surface(
                    onClick = {
                        when {
                            showStopOnMain -> if (!busy) onAbort()
                            canSend -> onSend()
                        }
                    },
                    enabled = showStopOnMain || canSend,
                    shape = CircleShape,
                    color = when {
                        showStopOnMain -> colors.errorContainer
                        canSend -> colors.primary
                        else -> colors.surfaceContainerHighest
                    },
                    modifier = Modifier.size(38.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when {
                            busy -> ThetaCircularProgress(size = 16.dp, strokeWidth = 2.dp, color = if (canSend) colors.onPrimary else colors.primary)
                            showStopOnMain -> HapiStopIcon(tint = colors.onErrorContainer, modifier = Modifier.size(13.dp))
                            else -> HapiArrowUpIcon(
                                tint = if (canSend) colors.onPrimary else colors.onSurfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HapiScheduleSendDialog(
    currentScheduledAt: Long?,
    onDismiss: () -> Unit,
    onSelect: (Long?) -> Unit,
) {
    val now = System.currentTimeMillis()
    val tomorrow9 = remember {
        Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 9)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    ThetaDialog(
        title = hapiUiTr("定时发送", "Schedule send"),
        onDismissRequest = onDismiss,
        dismissLabel = hapiUiTr("取消", "Cancel"),
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                hapiUiTr("15 分钟后", "In 15 minutes") to (now + 15 * 60_000L),
                hapiUiTr("1 小时后", "In 1 hour") to (now + 60 * 60_000L),
                hapiUiTr("3 小时后", "In 3 hours") to (now + 3 * 60 * 60_000L),
                hapiUiTr("明天 09:00", "Tomorrow 09:00") to tomorrow9,
            ).forEach { (label, ts) ->
                Surface(
                    onClick = { onSelect(ts) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(formatScheduleLabel(ts), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (currentScheduledAt != null) {
                Surface(
                    onClick = { onSelect(null) },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = hapiUiTr("清除定时", "Clear schedule"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun HapiEmbeddedWebView(
    url: String,
    accessToken: String?,
    refreshSeq: Int,
    modifier: Modifier = Modifier,
) {
    var progress by remember(url) { mutableIntStateOf(0) }
    var webError by remember(url) { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }
    var lastRefreshSeq by remember { mutableIntStateOf(refreshSeq) }
    val appContext = LocalContext.current.applicationContext
    val isZh = HapiL10n.isChineseUi()

    val allowedUri = remember(url) { runCatching { Uri.parse(url) }.getOrNull() }
    val allowedHost = allowedUri?.host?.lowercase()
    val allowedPort = allowedUri?.port ?: -1

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { view ->
                runCatching {
                    view.stopLoading()
                    view.loadUrl("about:blank")
                    view.destroy()
                }
            }
            webViewRef = null
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        useWideViewPort = true
                        loadWithOverviewMode = true
                        loadsImagesAutomatically = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        cacheMode = WebSettings.LOAD_DEFAULT
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            progress = newProgress
                        }
                    }
                    var tokenInjected = false
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): Boolean {
                            val target = request?.url ?: return false
                            val sameOrigin = allowedHost != null &&
                                target.host?.lowercase() == allowedHost &&
                                target.port == allowedPort
                            if (sameOrigin) return false
                            val scheme = target.scheme?.lowercase()
                            if (scheme == "https" || scheme == "http") {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, target).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            }
                            return true
                        }

                        override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                            webError = null
                            if (!accessToken.isNullOrBlank() && !tokenInjected && view != null) {
                                val finishedUri = finishedUrl?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                val sameOrigin = allowedHost != null &&
                                    finishedUri?.host?.lowercase() == allowedHost &&
                                    finishedUri.port == allowedPort
                                if (sameOrigin) {
                                    tokenInjected = true
                                    val quotedToken = JSONObject.quote(accessToken)
                                    val script = """
                                        (function(){
                                          try {
                                            var k = 'hapi_access_token::' + location.origin;
                                            if (!localStorage.getItem(k)) {
                                              localStorage.setItem('hapi_hub_url', location.origin);
                                              localStorage.setItem(k, $quotedToken);
                                              location.reload();
                                            }
                                          } catch (e) {}
                                        })();
                                    """.trimIndent()
                                    view.evaluateJavascript(script, null)
                                }
                            }
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?,
                        ) {
                            if (request?.isForMainFrame == true) {
                                webError = error?.description?.toString() ?: HapiL10n.tr(
                                    "网页加载失败，可切换右上角「原生」查看",
                                    "Web page failed to load. Switch to Native view.",
                                    appContext,
                                )
                            }
                        }
                    }
                    lastLoadedUrl = url
                    loadUrl(url)
                    webViewRef = this
                }
            },
            update = { view ->
                webViewRef = view
                if (lastLoadedUrl != url) {
                    webError = null
                    lastLoadedUrl = url
                    view.loadUrl(url)
                } else if (lastRefreshSeq != refreshSeq) {
                    webError = null
                    lastRefreshSeq = refreshSeq
                    view.reload()
                }
            },
        )

        if (progress in 1..99) {
            ThetaLinearProgress(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
            )
        }

        webError?.let { msg ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(12.dp),
            ) {
                Text(
                    text = if (isZh) "网页加载异常：$msg（可切回原生或刷新）" else "Web page error: $msg (switch to Native or refresh)",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }
    }
}
