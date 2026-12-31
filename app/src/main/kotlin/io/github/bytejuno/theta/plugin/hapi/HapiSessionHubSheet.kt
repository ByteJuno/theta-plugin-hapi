package io.github.bytejuno.theta.plugin.hapi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.bytejuno.thetacore.sdk.ui.ThetaBottomSheet
import io.github.bytejuno.thetacore.sdk.ui.ThetaCircularProgress
import io.github.bytejuno.thetacore.sdk.ui.ThetaPrimaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaSwitchRow
import io.github.bytejuno.thetacore.sdk.ui.ThetaUi
import kotlinx.coroutines.launch

private fun formatRelativeTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val diffSec = ((System.currentTimeMillis() - epochMs) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60L -> "now"
        diffSec < 3600L -> "${diffSec / 60L}m"
        diffSec < 86_400L -> "${diffSec / 3600L}h"
        diffSec < 2_592_000L -> "${diffSec / 86_400L}d"
        else -> "${diffSec / 2_592_000L}mo"
    }
}

@Composable
internal fun HapiSessionHubSheet(
    currentSessionId: String,
    client: HapiClient,
    onDismiss: () -> Unit,
    onSelectSession: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val tokens = ThetaUi.tokens
    val isDark = tokens.isDark
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)
    val isZh = HapiL10n.isChineseUi()

    var sessions by remember { mutableStateOf<List<HapiSession>>(emptyList()) }
    var machines by remember { mutableStateOf<List<HapiMachine>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }

    var searchQuery by remember { mutableStateOf("") }
    var showFilter by remember { mutableStateOf("all") } // all | active | archived
    var activeFirst by remember { mutableStateOf(true) }
    var machineFilter by remember { mutableStateOf<String?>(null) }
    var displayLimit by remember {
        mutableStateOf(
            runCatching { client.sessionDisplayLimit() }
                .getOrDefault(HapiConfigStore.DEFAULT_SESSION_DISPLAY_LIMIT),
        )
    }

    var creating by remember { mutableStateOf(false) }

    fun reloadList(limitOverride: Int = displayLimit) {
        scope.launch {
            loading = true
            error = null
            try {
                sessions = client.listSessions(activeOnly = false, limit = limitOverride)
                machines = runCatching { client.listMachines() }.getOrDefault(emptyList())
            } catch (e: Exception) {
                error = e.message ?: HapiL10n.tr("无法读取 HAPI 会话列表", "Failed to load HAPI sessions")
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(Unit) { reloadList() }

    val filteredSessions = remember(sessions, searchQuery, showFilter, activeFirst, machineFilter) {
        val q = searchQuery.trim().lowercase()
        val base = sessions.filter { s ->
            val matchStatus = when (showFilter) {
                "active" -> s.active && !s.archived
                "archived" -> s.archived || !s.active
                else -> true
            }
            val matchMachine = machineFilter == null || s.host.equals(machineFilter, ignoreCase = true)
            val matchQuery = q.isEmpty() ||
                s.name.lowercase().contains(q) ||
                s.path.lowercase().contains(q) ||
                s.agent.lowercase().contains(q) ||
                s.host.lowercase().contains(q)
            matchStatus && matchMachine && matchQuery
        }
        val sorted = HapiJsonParser.sortSessionsOfficial(base)
        if (activeFirst) {
            sorted.sortedWith(
                compareByDescending<HapiSession> { it.globalPinned }
                    .thenByDescending { it.pinned }
                    .thenByDescending { it.active || it.thinking },
            )
        } else sorted
    }

    ThetaBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = when {
                        creating -> hapiUiTr("新建会话", "New Session")
                        !loading -> if (isZh) "HAPI 会话 (${filteredSessions.size})" else "HAPI Sessions (${filteredSessions.size})"
                        else -> hapiUiTr("HAPI 会话", "HAPI Sessions")
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Surface(
                    onClick = { creating = !creating },
                    shape = CircleShape,
                    color = if (creating) colors.surfaceContainerHigh else colors.primaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (!creating) HapiPlusIcon(tint = colors.onPrimaryContainer, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (creating) hapiUiTr("返回列表", "Back") else hapiUiTr("新建", "New"),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (creating) colors.onSurfaceVariant else colors.onPrimaryContainer,
                        )
                    }
                }
            }

            error?.let { msg ->
                Surface(
                    color = colors.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            if (creating) {
                val recentDirs = remember(sessions) {
                    sessions.map { it.path }.filter { it.isNotBlank() }.distinct().take(6)
                }
                HapiCreateSessionForm(
                    client = client,
                    machines = machines,
                    recentDirs = recentDirs,
                    isDark = isDark,
                    onError = { error = it },
                    onCreated = { newId -> onSelectSession(newId) },
                )
            } else {
                // Search bar (matching foldable-chat.webp)
                Surface(
                    shape = CircleShape,
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HapiSearchIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(15.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = hapiUiTr("搜索会话…", "Search sessions…"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                                )
                            }
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (searchQuery.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .clickable { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                HapiCloseIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(12.dp))
                            }
                        }
                    }
                }

                // Filter chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "all" to hapiUiTr("全部", "All"),
                        "active" to hapiUiTr("活跃", "Active"),
                        "archived" to hapiUiTr("归档/离线", "Archived"),
                    ).forEach { (key, label) ->
                        val selected = showFilter == key
                        Surface(
                            onClick = { showFilter = key },
                            shape = CircleShape,
                            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Surface(
                        onClick = { activeFirst = !activeFirst },
                        shape = CircleShape,
                        color = if (activeFirst) colors.primaryContainer.copy(alpha = 0.65f) else colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = hapiUiTr("活跃优先", "Active first"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (activeFirst) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                    Surface(
                        onClick = {
                            val presets = listOf(10, 25, 50, 100, 200)
                            val next = presets.firstOrNull { it > displayLimit } ?: presets.first()
                            val applied = runCatching { client.setSessionDisplayLimit(next) }
                                .getOrDefault(HapiConfigStore.clampSessionDisplayLimit(next))
                            displayLimit = applied
                            reloadList(limitOverride = applied)
                        },
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = if (isZh) "条数 $displayLimit" else "Limit $displayLimit",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.primary,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        )
                    }
                    val hosts = remember(sessions) { sessions.map { it.host }.filter { it.isNotBlank() }.distinct() }
                    if (hosts.size > 1) {
                        hosts.forEach { host ->
                            val selected = machineFilter == host
                            Surface(
                                onClick = { machineFilter = if (selected) null else host },
                                shape = CircleShape,
                                color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = host,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }

                when {
                    loading -> Box(
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        ThetaCircularProgress(size = 26.dp, strokeWidth = 2.2.dp)
                    }
                    filteredSessions.isEmpty() -> Box(
                        modifier = Modifier.fillMaxWidth().height(120.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = hapiUiTr("没有匹配的会话", "No matching sessions"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            items(filteredSessions, key = { it.id }) { s ->
                                val selected = s.id == currentSessionId
                                var menuOpen by remember(s.id) { mutableStateOf(false) }
                                val relTime = formatRelativeTime(s.lastUserMessageAt ?: s.updatedAt)
                                val sub = listOfNotNull(
                                    s.path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').takeIf { it.isNotBlank() },
                                    s.host.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")

                                Surface(
                                    onClick = { onSelectSession(s.id) },
                                    shape = RoundedCornerShape(15.dp),
                                    color = if (selected) colors.surfaceContainerHigh else cardBg,
                                    border = if (selected) BorderStroke(1.dp, colors.primary.copy(alpha = 0.45f)) else BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        HapiFlavorIcon(s.agent, modifier = Modifier.size(18.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                if (s.pinned || s.globalPinned) {
                                                    HapiPinIcon(tint = colors.primary, modifier = Modifier.size(12.dp))
                                                }
                                                Text(
                                                    text = s.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (selected || s.unread) FontWeight.SemiBold else FontWeight.Medium,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false),
                                                )
                                            }
                                            if (sub.isNotBlank()) {
                                                Text(
                                                    text = sub,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Column(
                                            horizontalAlignment = Alignment.End,
                                            verticalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            ) {
                                                if (relTime.isNotEmpty()) {
                                                    Text(
                                                        text = relTime,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                                                    )
                                                }
                                                val dot = when {
                                                    s.pendingPermissions.isNotEmpty() || s.pendingRequestsCount > 0 -> colors.error
                                                    s.thinking -> colors.primary
                                                    s.active -> Color(0xFF2E9E5B)
                                                    else -> null
                                                }
                                                if (dot != null) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(7.dp)
                                                            .clip(CircleShape)
                                                            .background(dot),
                                                    )
                                                }
                                            }
                                            if (s.pendingRequestsCount > 0) {
                                                Text(
                                                    text = if (isZh) "待批 ${s.pendingRequestsCount}" else "Approval ${s.pendingRequestsCount}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.error,
                                                )
                                            }
                                        }
                                        Box {
                                            Box(
                                                modifier = Modifier
                                                    .size(28.dp)
                                                    .clip(CircleShape)
                                                    .clickable { menuOpen = true },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                HapiMoreHorizIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(15.dp))
                                            }
                                            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                                val nextPin = if (s.pinned || s.globalPinned) "none" else "project"
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            if (nextPin == "none") hapiUiTr("取消置顶", "Unpin")
                                                            else hapiUiTr("置顶", "Pin"),
                                                        )
                                                    },
                                                    onClick = {
                                                        menuOpen = false
                                                        scope.launch {
                                                            runCatching { client.setSessionPin(s.id, nextPin) }
                                                                .onFailure { error = it.message }
                                                            reloadList()
                                                        }
                                                    },
                                                )
                                                if (s.active) {
                                                    DropdownMenuItem(
                                                        text = { Text(hapiUiTr("归档", "Archive")) },
                                                        onClick = {
                                                            menuOpen = false
                                                            scope.launch {
                                                                runCatching { client.archiveSession(s.id) }
                                                                    .onFailure { error = it.message }
                                                                reloadList()
                                                            }
                                                        },
                                                    )
                                                } else {
                                                    DropdownMenuItem(
                                                        text = { Text(hapiUiTr("重新打开", "Reopen")) },
                                                        onClick = {
                                                            menuOpen = false
                                                            scope.launch {
                                                                runCatching { client.reopenSession(s.id) }
                                                                    .onSuccess { onSelectSession(it) }
                                                                    .onFailure { error = it.message }
                                                            }
                                                        },
                                                    )
                                                    DropdownMenuItem(
                                                        text = { Text(hapiUiTr("删除", "Delete"), color = colors.error) },
                                                        onClick = {
                                                            menuOpen = false
                                                            scope.launch {
                                                                runCatching { client.deleteSession(s.id) }
                                                                    .onFailure { error = it.message }
                                                                reloadList()
                                                            }
                                                        },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HapiCreateSessionForm(
    client: HapiClient,
    machines: List<HapiMachine>,
    recentDirs: List<String>,
    isDark: Boolean,
    onError: (String?) -> Unit,
    onCreated: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)

    val onlineMachines = remember(machines) { machines.filter { it.active } }
    var selectedMachineId by remember(onlineMachines) { mutableStateOf(onlineMachines.firstOrNull()?.id.orEmpty()) }
    val selectedMachine = onlineMachines.firstOrNull { it.id == selectedMachineId }

    var directory by remember {
        mutableStateOf(
            runCatching { client.defaultDirectory() }.getOrDefault("")
                .ifBlank { selectedMachine?.workspaceRoots?.firstOrNull().orEmpty() }
                .ifBlank { selectedMachine?.homeDir.orEmpty() },
        )
    }
    var browsingDir by remember { mutableStateOf(false) }
    var browseEntries by remember { mutableStateOf<List<HapiDirectoryEntry>>(emptyList()) }
    var browseBusy by remember { mutableStateOf(false) }

    var sessionType by remember { mutableStateOf("simple") } // simple | worktree
    var worktreeName by remember { mutableStateOf("") }
    var agentAvail by remember(selectedMachineId) { mutableStateOf<List<HapiAgentAvailability>>(emptyList()) }
    var selectedAgent by remember { mutableStateOf("claude") }
    var yoloMode by remember { mutableStateOf(false) }
    var initialPrompt by remember { mutableStateOf("") }
    var spawning by remember { mutableStateOf(false) }

    LaunchedEffect(selectedMachineId) {
        if (selectedMachineId.isNotBlank()) {
            val loaded = runCatching { client.getAgentAvailability(selectedMachineId) }.getOrDefault(emptyList())
            agentAvail = loaded
            val availNames = loaded.filter { it.available }.map { it.agent }
            if (availNames.isNotEmpty() && selectedAgent !in availNames) {
                selectedAgent = availNames.first()
            }
        }
    }

    val agentChoices = remember(agentAvail) {
        if (agentAvail.isNotEmpty()) agentAvail.filter { it.available }.map { it.agent }.ifEmpty { listOf("claude", "codex", "agy") }
        else listOf("claude", "codex", "agy", "gemini")
    }

    fun loadRunnerDir(path: String) {
        val mid = selectedMachineId.ifBlank { return }
        scope.launch {
            browseBusy = true
            try {
                browseEntries = client.listMachineDirectory(mid, path)
                    .filter { it.type == "directory" }
                    .sortedBy { it.name.lowercase() }
                directory = path
            } catch (e: Exception) {
                onError(e.message ?: HapiL10n.tr("无法浏览目录", "Failed to list directory"))
            } finally {
                browseBusy = false
            }
        }
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cardBg,
        border = BorderStroke(ThetaHairline, hairline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 500.dp)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onlineMachines.isNotEmpty()) {
                Text(
                    text = hapiUiTr("机器", "Machine"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    onlineMachines.forEach { m ->
                        val sel = m.id == selectedMachineId
                        Surface(
                            onClick = { selectedMachineId = m.id },
                            shape = CircleShape,
                            color = if (sel) colors.primaryContainer else colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = m.host,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (sel) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = hapiUiTr("工作目录", "Directory"),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                    )
                    if (selectedMachineId.isNotBlank()) {
                        Surface(
                            onClick = {
                                browsingDir = !browsingDir
                                if (browsingDir) {
                                    val startPath = directory.ifBlank { selectedMachine?.workspaceRoots?.firstOrNull().orEmpty() }
                                        .ifBlank { selectedMachine?.homeDir.orEmpty() }
                                        .ifBlank { "/" }
                                    loadRunnerDir(startPath)
                                }
                            },
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                HapiFolderIcon(tint = colors.primary, modifier = Modifier.size(13.dp))
                                Text(
                                    text = if (browsingDir) hapiUiTr("收起", "Hide") else hapiUiTr("浏览", "Browse"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.primary,
                                )
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceContainerHigh.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        if (directory.isEmpty()) {
                            Text(
                                text = "/home/ubuntu/ai-work",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        BasicTextField(
                            value = directory,
                            onValueChange = { directory = it },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (browsingDir) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceContainerHigh.copy(alpha = 0.45f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val parent = directory.trimEnd('/').substringBeforeLast('/', "")
                            if (parent != directory && directory != "/") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { loadRunnerDir(parent.ifBlank { "/" }) }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    HapiBackIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                    Text("..", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                }
                            }
                            if (browseBusy) {
                                Box(modifier = Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                                    ThetaCircularProgress(size = 18.dp, strokeWidth = 2.dp)
                                }
                            } else {
                                browseEntries.take(20).forEach { entry ->
                                    val next = if (directory.endsWith("/")) "$directory${entry.name}" else "$directory/${entry.name}"
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { loadRunnerDir(next) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        HapiFolderIcon(tint = colors.primary, modifier = Modifier.size(14.dp))
                                        Text(
                                            text = entry.name,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (entry.isGitRepo) {
                                            Text("git", style = MaterialTheme.typography.labelSmall, color = colors.primary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (recentDirs.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        recentDirs.forEach { path ->
                            val short = path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { path }
                            Surface(
                                onClick = { directory = path },
                                shape = CircleShape,
                                color = if (directory == path) colors.primaryContainer else colors.surfaceContainerHigh,
                            ) {
                                Text(
                                    text = short,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (directory == path) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }

            // Session type: Simple vs Worktree (demo.mp4)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = hapiUiTr("工作区模式", "Session type"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "simple" to hapiUiTr("当前目录 (Simple)", "Simple"),
                        "worktree" to hapiUiTr("新 Worktree", "Worktree"),
                    ).forEach { (key, label) ->
                        val sel = sessionType == key
                        Surface(
                            onClick = { sessionType = key },
                            shape = CircleShape,
                            color = if (sel) colors.primaryContainer else colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (sel) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
                if (sessionType == "worktree") {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = colors.surfaceContainerHigh.copy(alpha = 0.65f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                            if (worktreeName.isEmpty()) {
                                Text(
                                    text = hapiUiTr("Worktree 名称（可选）", "Worktree name (optional)"),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                                )
                            }
                            BasicTextField(
                                value = worktreeName,
                                onValueChange = { worktreeName = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                                cursorBrush = SolidColor(colors.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // Agent chips
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = hapiUiTr("Agent 类型", "Agent"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    agentChoices.forEach { agent ->
                        val sel = selectedAgent == agent
                        Surface(
                            onClick = { selectedAgent = agent },
                            shape = CircleShape,
                            color = if (sel) colors.primaryContainer else colors.surfaceContainerHigh,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                HapiFlavorIcon(agent, modifier = Modifier.size(14.dp))
                                Text(
                                    text = agent,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (sel) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            ThetaSwitchRow(
                title = hapiUiTr("跳过审批确认 (YOLO)", "Bypass approvals (YOLO)"),
                subtitle = hapiUiTr("自动放行该会话中的工具调用", "Automatically approve tool calls in this session"),
                checked = yoloMode,
                onCheckedChange = { yoloMode = it },
            )

            // Initial prompt
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = hapiUiTr("首条任务（可选）", "Initial prompt (optional)"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.surfaceContainerHigh.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                        if (initialPrompt.isEmpty()) {
                            Text(
                                text = hapiUiTr("创建后立即发送…", "Sent immediately after creation…"),
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                            )
                        }
                        BasicTextField(
                            value = initialPrompt,
                            onValueChange = { initialPrompt = it },
                            maxLines = 3,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                            cursorBrush = SolidColor(colors.primary),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            ThetaPrimaryButton(
                enabled = !spawning,
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    scope.launch {
                        spawning = true
                        onError(null)
                        try {
                            val newId = client.spawnSession(
                                machineId = selectedMachineId.ifBlank { null },
                                directory = directory.ifBlank { null },
                                agent = selectedAgent,
                                yolo = if (yoloMode) true else null,
                                sessionType = if (sessionType == "worktree") "worktree" else "simple",
                                worktreeName = worktreeName.ifBlank { null },
                            )
                            if (initialPrompt.isNotBlank()) {
                                runCatching { client.sendMessage(newId, initialPrompt.trim()) }
                            }
                            onCreated(newId)
                        } catch (e: Exception) {
                            onError(e.message ?: HapiL10n.tr("创建会话失败", "Failed to create session"))
                        } finally {
                            spawning = false
                        }
                    }
                },
            ) {
                if (spawning) {
                    ThetaCircularProgress(size = 16.dp, strokeWidth = 2.dp, color = colors.onPrimary)
                    Spacer(Modifier.width(8.dp))
                }
                Text(hapiUiTr("创建并进入会话", "Create & open session"))
            }
        }
    }
}
