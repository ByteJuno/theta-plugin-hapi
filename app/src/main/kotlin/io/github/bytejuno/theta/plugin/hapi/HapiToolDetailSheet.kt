package io.github.bytejuno.theta.plugin.hapi

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bytejuno.thetacore.sdk.ui.ThetaBottomSheet
import io.github.bytejuno.thetacore.sdk.ui.ThetaCircularProgress
import kotlinx.coroutines.delay

@Composable
internal fun HapiToolDetailSheet(
    tools: List<HapiToolCallItem>,
    initialIndex: Int,
    isDark: Boolean,
    onDismiss: () -> Unit,
) {
    if (tools.isEmpty()) {
        onDismiss()
        return
    }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    var currentIndex by remember(initialIndex, tools.size) {
        mutableStateOf(initialIndex.coerceIn(0, tools.lastIndex))
    }
    val tool = tools[currentIndex.coerceIn(0, tools.lastIndex)]
    var copiedAll by remember(tool.id) { mutableStateOf(false) }
    var copiedInput by remember(tool.id) { mutableStateOf(false) }
    LaunchedEffect(copiedAll) { if (copiedAll) { delay(1500); copiedAll = false } }
    LaunchedEffect(copiedInput) { if (copiedInput) { delay(1500); copiedInput = false } }

    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)
    val okColor = if (isDark) Color(0xFF7DE2A4) else Color(0xFF1B7A43)

    val inlineDiff = remember(tool.id, tool.diffOldText, tool.diffNewText, tool.diffFilePath) {
        if (tool.diffOldText != null || tool.diffNewText != null) {
            HapiGitParser.buildInlineEditDiff(
                oldText = tool.diffOldText.orEmpty(),
                newText = tool.diffNewText.orEmpty(),
                filePath = tool.diffFilePath.orEmpty(),
            )
        } else null
    }

    ThetaBottomSheet(
        onDismissRequest = onDismiss,
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header bar matching iphone-tools.webp
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    onClick = onDismiss,
                    shape = CircleShape,
                    color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.size(36.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        HapiBackIcon(tint = colors.onSurface, modifier = Modifier.size(17.dp))
                    }
                }
                Text(
                    text = hapiUiTr("工具详情", "Tool details"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                )
                Surface(
                    shape = CircleShape,
                    color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                    border = BorderStroke(ThetaHairline, hairline),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val fullText = buildString {
                                        appendLine("# ${tool.canonicalName}")
                                        if (tool.inputText.isNotBlank()) {
                                            appendLine("## Input")
                                            appendLine(tool.inputText)
                                        }
                                        if (tool.outputText.isNotBlank()) {
                                            appendLine("## Result")
                                            appendLine(tool.outputText)
                                        }
                                    }.trim()
                                    copyToClipboard(context, "HAPI tool details", fullText)
                                    copiedAll = true
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (copiedAll) {
                                HapiCheckIcon(tint = colors.primary, modifier = Modifier.size(16.dp))
                            } else {
                                HapiCopyIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            HapiCloseIcon(tint = colors.onSurface, modifier = Modifier.size(16.dp))
                        }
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
                // Tool name & status header
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HapiToolKindIcon(
                            canonicalName = tool.canonicalName,
                            tint = colors.onSurface,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = tool.canonicalName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        when (tool.status) {
                            HapiToolCallStatus.COMPLETED -> {
                                HapiCheckIcon(tint = okColor, modifier = Modifier.size(13.dp))
                                Text(
                                    text = hapiUiTr("已完成", "Completed"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = okColor,
                                )
                            }
                            HapiToolCallStatus.ERROR -> {
                                HapiCloseIcon(tint = colors.error, modifier = Modifier.size(12.dp))
                                Text(
                                    text = hapiUiTr("失败", "Failed"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.error,
                                )
                            }
                            HapiToolCallStatus.RUNNING -> {
                                ThetaCircularProgress(size = 12.dp, strokeWidth = 1.6.dp)
                                Text(
                                    text = hapiUiTr("执行中", "Running"),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primary,
                                )
                            }
                        }
                    }
                }

                // Input / Inline Edit Diff
                Text(
                    text = hapiUiTr("输入", "Input"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                if (inlineDiff != null && inlineDiff.hunks.isNotEmpty()) {
                    HapiUnifiedDiffView(parsedDiff = inlineDiff, isDark = isDark)
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.surfaceContainerHigh.copy(alpha = if (isDark) 0.5f else 0.45f))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = tool.canonicalName.lowercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            copyToClipboard(context, "HAPI tool input", tool.inputText.ifBlank { tool.summary })
                                            copiedInput = true
                                        }
                                        .padding(4.dp),
                                ) {
                                    if (copiedInput) HapiCheckIcon(tint = colors.primary, modifier = Modifier.size(14.dp))
                                    else HapiCopyIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                }
                            }
                            SelectionContainer {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                ) {
                                    Text(
                                        text = tool.inputText.ifBlank { tool.summary },
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            lineHeight = 19.sp,
                                        ),
                                        color = colors.onSurface,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }

                // Result card
                Text(
                    text = hapiUiTr("结果", "Result"),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                )
                val statusMeta = buildList {
                    tool.exitCode?.let { add("exit_code: $it") }
                    add("status: ${tool.status.name.lowercase()}")
                }.joinToString(" · ")
                Text(
                    text = statusMeta,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            Text(
                                text = tool.outputText.ifBlank {
                                    if (tool.status == HapiToolCallStatus.RUNNING) {
                                        hapiUiTr("等待工具输出…", "Waiting for output…")
                                    } else {
                                        hapiUiTr("（无输出）", "(no output)")
                                    }
                                },
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    lineHeight = 19.sp,
                                ),
                                color = if (tool.status == HapiToolCallStatus.ERROR) colors.error else colors.onSurface,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            // Bottom pager (< 1 / N >) matching iphone-tools.webp
            if (tools.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Surface(
                        onClick = { if (currentIndex > 0) currentIndex-- },
                        enabled = currentIndex > 0,
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh.copy(alpha = if (currentIndex > 0) 0.9f else 0.4f),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HapiChevronLeftIcon(
                                tint = if (currentIndex > 0) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                    Text(
                        text = "${currentIndex + 1} / ${tools.size}",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurfaceVariant,
                    )
                    Surface(
                        onClick = { if (currentIndex < tools.lastIndex) currentIndex++ },
                        enabled = currentIndex < tools.lastIndex,
                        shape = CircleShape,
                        color = colors.surfaceContainerHigh.copy(alpha = if (currentIndex < tools.lastIndex) 0.9f else 0.4f),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            HapiChevronRightIcon(
                                tint = if (currentIndex < tools.lastIndex) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.4f),
                            )
                        }
                    }
                }
            }
        }
    }
}
