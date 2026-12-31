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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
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
import io.github.bytejuno.thetacore.sdk.ui.ThetaConfirmDialog
import io.github.bytejuno.thetacore.sdk.ui.ThetaDivider
import io.github.bytejuno.thetacore.sdk.ui.ThetaPrimaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaSecondaryButton
import io.github.bytejuno.thetacore.sdk.ui.ThetaUi
import kotlinx.coroutines.launch

@Composable
internal fun HapiSessionConfigSheet(
    session: HapiSession,
    client: HapiClient,
    contextUsage: Pair<Long, Long>?,
    onDismiss: () -> Unit,
    onSessionChanged: (String) -> Unit,
    onSessionDeleted: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val tokens = ThetaUi.tokens
    val isDark = tokens.isDark
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)

    var busy by remember { mutableStateOf(false) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusErr by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var titleDraft by remember(session.id, session.name) { mutableStateOf(session.name) }
    var confirmDelete by remember { mutableStateOf(false) }
    var availableModels by remember(session.id, session.agent) { mutableStateOf<List<String>>(emptyList()) }
    var customModel by remember { mutableStateOf(session.model) }

    val flavor = session.agent.lowercase()
    val permissionModes = remember(flavor) {
        when (flavor) {
            "claude" -> listOf("default", "acceptEdits", "plan", "bypassPermissions")
            "codex" -> listOf("default", "read-only", "safe-yolo", "yolo")
            "agy" -> listOf("request-review", "auto", "turbo")
            "pi", "dsh" -> emptyList()
            else -> listOf("default", "yolo")
        }
    }
    val effortLevels = remember(flavor) {
        when (flavor) {
            "claude", "codex", "opencode", "agy", "copilot", "grok", "kimi", "pi" -> listOf("low", "medium", "high", "xhigh")
            else -> emptyList()
        }
    }

    LaunchedEffect(session.id, flavor) {
        if (session.active && flavor.isNotBlank()) {
            availableModels = runCatching { client.listSessionModels(session.id, flavor) }.getOrDefault(emptyList())
        }
    }

    fun runAction(successText: String, block: suspend () -> String?) {
        scope.launch {
            busy = true
            statusMsg = null
            statusErr = false
            try {
                val targetId = block() ?: session.id
                statusMsg = successText
                onSessionChanged(targetId)
            } catch (e: Exception) {
                statusMsg = e.message ?: HapiL10n.tr("操作失败", "Action failed")
                statusErr = true
            } finally {
                busy = false
            }
        }
    }

    ThetaBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = hapiUiTr("会话设置", "Session settings"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.size(32.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        HapiCloseIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Summary & rename card
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (renaming) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = colors.surfaceContainerHigh.copy(alpha = 0.7f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                BasicTextField(
                                    value = titleDraft,
                                    onValueChange = { titleDraft = it },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                                    cursorBrush = SolidColor(colors.primary),
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp),
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                ThetaPrimaryButton(
                                    enabled = !busy && titleDraft.isNotBlank(),
                                    cornerRadius = 18.dp,
                                    onClick = {
                                        val nextTitle = titleDraft.trim()
                                        renaming = false
                                        runAction(HapiL10n.tr("已重命名", "Renamed")) {
                                            client.renameSession(session.id, nextTitle, titleLocked = true)
                                            session.id
                                        }
                                    },
                                ) { Text(hapiUiTr("保存标题", "Save title"), style = MaterialTheme.typography.labelMedium) }
                                ThetaSecondaryButton(
                                    cornerRadius = 18.dp,
                                    onClick = {
                                        titleDraft = session.name
                                        renaming = false
                                    },
                                ) { Text(hapiUiTr("取消", "Cancel"), style = MaterialTheme.typography.labelMedium) }
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                HapiFlavorIcon(session.agent, modifier = Modifier.size(18.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = session.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val sub = listOfNotNull(
                                        session.agent.takeIf { it.isNotBlank() },
                                        session.host.takeIf { it.isNotBlank() },
                                        session.lifecycleState.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    if (sub.isNotBlank()) {
                                        Text(
                                            text = sub,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                }
                                Surface(
                                    onClick = { renaming = true },
                                    shape = CircleShape,
                                    color = colors.surfaceContainerHigh,
                                    modifier = Modifier.size(32.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        HapiEditIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }

                        if (session.path.isNotBlank()) {
                            Text(
                                text = session.path,
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        contextUsage?.let { (used, window) ->
                            val pct = ((used.toFloat() / window.coerceAtLeast(1L)) * 100f).coerceIn(0f, 100f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = hapiUiTr("上下文占用", "Context usage"),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "${pct.toInt()}% (${used / 1000}k / ${window / 1000}k)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (pct > 85f) colors.error else colors.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(CircleShape)
                                        .background(colors.surfaceContainerHigh),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth(pct / 100f)
                                            .height(5.dp)
                                            .clip(CircleShape)
                                            .background(if (pct > 85f) colors.error else colors.primary),
                                    )
                                }
                            }
                        }
                    }
                }

                // Switch to remote control CTA when terminal-controlled
                if (session.active && session.controlledByUser && !session.concurrentClients) {
                    Surface(
                        onClick = {
                            if (!busy) {
                                runAction(HapiL10n.tr("已切换到远程控制", "Switched to remote")) {
                                    client.switchToRemote(session.id)
                                    session.id
                                }
                            }
                        },
                        shape = RoundedCornerShape(16.dp),
                        color = colors.primaryContainer.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hapiUiTr("接管到远程控制", "Take over remote control"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onPrimaryContainer,
                                )
                                Text(
                                    text = hapiUiTr("当前会话在电脑终端控制中", "Currently controlled in local terminal"),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                                )
                            }
                            HapiChevronRightIcon(tint = colors.onPrimaryContainer, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Pin mode
                HapiConfigSectionLabel(hapiUiTr("置顶", "Pin"))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val currentPin = when {
                            session.globalPinned -> "global"
                            session.pinned -> "project"
                            else -> "none"
                        }
                        listOf(
                            "none" to hapiUiTr("不置顶", "None"),
                            "project" to hapiUiTr("项目置顶", "Project"),
                            "global" to hapiUiTr("全局置顶", "Global"),
                        ).forEach { (mode, label) ->
                            HapiChoiceChip(
                                label = label,
                                selected = currentPin == mode,
                                enabled = !busy,
                            ) {
                                runAction(HapiL10n.tr("置顶状态已更新", "Pin updated")) {
                                    client.setSessionPin(session.id, mode)
                                    session.id
                                }
                            }
                        }
                    }
                }

                // Permission mode
                if (permissionModes.isNotEmpty()) {
                    HapiConfigSectionLabel(hapiUiTr("权限模式", "Permission mode"))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            permissionModes.forEach { mode ->
                                HapiChoiceChip(
                                    label = mode,
                                    selected = session.permissionMode == mode,
                                    enabled = !busy && session.active,
                                ) {
                                    runAction(HapiL10n.tr("权限模式：$mode", "Permission mode: $mode")) {
                                        client.setPermissionMode(session.id, mode)
                                        session.id
                                    }
                                }
                            }
                        }
                    }
                }

                // Model selector
                if (session.active) {
                    HapiConfigSectionLabel(hapiUiTr("模型", "Model"))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (availableModels.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    availableModels.take(12).forEach { m ->
                                        HapiChoiceChip(
                                            label = m,
                                            selected = session.model == m,
                                            enabled = !busy,
                                        ) {
                                            customModel = m
                                            runAction(HapiL10n.tr("已切换模型：$m", "Model: $m")) {
                                                client.setSessionModel(session.id, m)
                                                session.id
                                            }
                                        }
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = colors.surfaceContainerHigh.copy(alpha = 0.7f),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                                            if (customModel.isEmpty()) {
                                                Text(
                                                    text = hapiUiTr("输入模型名（留空默认）", "Model ID (blank for default)"),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                                                )
                                            }
                                            BasicTextField(
                                                value = customModel,
                                                onValueChange = { customModel = it },
                                                singleLine = true,
                                                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                                                cursorBrush = SolidColor(colors.primary),
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        }
                                    }
                                    ThetaSecondaryButton(
                                        enabled = !busy,
                                        cornerRadius = 16.dp,
                                        onClick = {
                                            runAction(HapiL10n.tr("已更新模型", "Model updated")) {
                                                client.setSessionModel(session.id, customModel.ifBlank { null })
                                                session.id
                                            }
                                        },
                                    ) { Text(hapiUiTr("应用", "Apply"), style = MaterialTheme.typography.labelMedium) }
                                }
                            }
                        }
                    }
                }

                // Reasoning effort
                if (effortLevels.isNotEmpty() && session.active) {
                    HapiConfigSectionLabel(hapiUiTr("推理强度", "Reasoning effort"))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            effortLevels.forEach { lvl ->
                                HapiChoiceChip(
                                    label = lvl,
                                    selected = session.reasoningEffort.equals(lvl, ignoreCase = true),
                                    enabled = !busy,
                                ) {
                                    runAction(HapiL10n.tr("推理强度：$lvl", "Effort: $lvl")) {
                                        client.setSessionEffort(session.id, flavor, lvl)
                                        session.id
                                    }
                                }
                            }
                        }
                    }
                }

                statusMsg?.let { msg ->
                    Surface(
                        color = if (statusErr) colors.errorContainer else colors.primaryContainer.copy(alpha = 0.65f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (statusErr) colors.onErrorContainer else colors.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }

                // Lifecycle controls
                HapiConfigSectionLabel(hapiUiTr("生命周期", "Lifecycle"))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column {
                        if (session.active) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        runAction(HapiL10n.tr("会话已归档", "Session archived")) {
                                            client.archiveSession(session.id)
                                            session.id
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HapiArchiveIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
                                Text(
                                    text = hapiUiTr("归档会话", "Archive session"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (busy) ThetaCircularProgress(size = 14.dp, strokeWidth = 1.8.dp)
                            }
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        runAction(HapiL10n.tr("会话已重新打开", "Session reopened")) {
                                            client.reopenSession(session.id)
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HapiRefreshIcon(tint = colors.primary, modifier = Modifier.size(16.dp))
                                Text(
                                    text = hapiUiTr("重新打开 / 恢复会话", "Reopen / resume session"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.primary,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f),
                                )
                                if (busy) ThetaCircularProgress(size = 14.dp, strokeWidth = 1.8.dp)
                            }
                            ThetaDivider(insetStart = 14.dp, insetEnd = 14.dp)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !busy) { confirmDelete = true }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                HapiTrashIcon(tint = colors.error, modifier = Modifier.size(16.dp))
                                Text(
                                    text = hapiUiTr("删除会话", "Delete session"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.error,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        ThetaConfirmDialog(
            title = hapiUiTr("删除该会话？", "Delete this session?"),
            message = hapiUiTr(
                "删除后将无法在 HAPI 中恢复「${session.name}」。",
                "\"${session.name}\" will be permanently removed from HAPI.",
            ),
            confirmLabel = hapiUiTr("删除", "Delete"),
            dismissLabel = hapiUiTr("取消", "Cancel"),
            destructive = true,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                scope.launch {
                    busy = true
                    try {
                        client.deleteSession(session.id)
                        onSessionDeleted()
                    } catch (e: Exception) {
                        statusMsg = e.message ?: HapiL10n.tr("删除失败", "Delete failed")
                        statusErr = true
                    } finally {
                        busy = false
                    }
                }
            },
        )
    }
}

@Composable
private fun HapiConfigSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 2.dp),
    )
}

@Composable
private fun HapiChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = CircleShape,
        color = when {
            selected -> colors.primaryContainer
            else -> colors.surfaceContainerHigh
        },
        border = if (selected) BorderStroke(1.dp, colors.primary.copy(alpha = 0.55f)) else null,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = when {
                !enabled -> colors.onSurfaceVariant.copy(alpha = 0.45f)
                selected -> colors.onPrimaryContainer
                else -> colors.onSurfaceVariant
            },
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}
