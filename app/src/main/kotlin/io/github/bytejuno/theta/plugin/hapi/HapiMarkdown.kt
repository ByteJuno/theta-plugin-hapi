package io.github.bytejuno.theta.plugin.hapi

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

internal sealed interface HapiMdBlock {
    data class Heading(val level: Int, val text: String) : HapiMdBlock
    data class Paragraph(val text: String) : HapiMdBlock
    data class BulletItem(val marker: String, val text: String) : HapiMdBlock
    data class Quote(val text: String) : HapiMdBlock
    data class CodeBlock(val language: String, val code: String) : HapiMdBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : HapiMdBlock
    data object Divider : HapiMdBlock
}

internal object HapiMarkdownParser {
    private val headingRegex = Regex("^(#{1,6})\\s+(.+)$")
    private val orderedListRegex = Regex("^(\\d+[.)])\\s+(.+)$")
    private val bulletListRegex = Regex("^[-*+]\\s+(.+)$")
    private val dividerRegex = Regex("^([-*_])\\s*\\1\\s*\\1[\\s\\-*_]*$")
    private val tableSepRegex = Regex("^\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)*\\|?$")

    fun parse(markdown: String): List<HapiMdBlock> {
        val lines = markdown.replace("\r\n", "\n").split('\n')
        val blocks = mutableListOf<HapiMdBlock>()
        var i = 0
        while (i < lines.size) {
            val raw = lines[i]
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                i++
                continue
            }
            if (trimmed.startsWith("```")) {
                val lang = trimmed.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                i++
                while (i < lines.size && !lines[i].trim().startsWith("```")) {
                    codeLines += lines[i]
                    i++
                }
                if (i < lines.size) i++
                blocks += HapiMdBlock.CodeBlock(lang, codeLines.joinToString("\n"))
                continue
            }
            if (dividerRegex.matches(trimmed)) {
                blocks += HapiMdBlock.Divider
                i++
                continue
            }
            headingRegex.matchEntire(trimmed)?.let { m ->
                blocks += HapiMdBlock.Heading(m.groupValues[1].length, m.groupValues[2].trim())
                i++
                continue
            }
            if (isTableStart(lines, i)) {
                val headerCells = splitTableRow(lines[i])
                i += 2 // skip header + separator
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowTrim = lines[i].trim()
                    if (rowTrim.isEmpty() || !rowTrim.contains('|')) break
                    rows += splitTableRow(lines[i])
                    i++
                }
                blocks += HapiMdBlock.Table(headerCells, rows)
                continue
            }
            // Partial/truncated pipe table rows (e.g., if message started mid-table)
            if (trimmed.startsWith("|") && trimmed.endsWith("|") && trimmed.count { it == '|' } >= 2) {
                val rows = mutableListOf<List<String>>()
                while (i < lines.size) {
                    val rowTrim = lines[i].trim()
                    if (!rowTrim.startsWith("|") || !rowTrim.contains('|')) break
                    if (!tableSepRegex.matches(rowTrim)) {
                        rows += splitTableRow(lines[i])
                    }
                    i++
                }
                if (rows.isNotEmpty()) {
                    blocks += HapiMdBlock.Table(emptyList(), rows)
                    continue
                }
            }
            if (trimmed.startsWith(">")) {
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines += lines[i].trim().removePrefix(">").trimStart()
                    i++
                }
                blocks += HapiMdBlock.Quote(quoteLines.joinToString("\n"))
                continue
            }
            bulletListRegex.matchEntire(trimmed)?.let { m ->
                val itemLines = mutableListOf(m.groupValues[1].trim())
                i++
                while (i < lines.size && isContinuationLine(lines[i])) {
                    itemLines += lines[i].trim()
                    i++
                }
                blocks += HapiMdBlock.BulletItem("•", itemLines.joinToString(" "))
                continue
            }
            orderedListRegex.matchEntire(trimmed)?.let { m ->
                val itemLines = mutableListOf(m.groupValues[2].trim())
                i++
                while (i < lines.size && isContinuationLine(lines[i])) {
                    itemLines += lines[i].trim()
                    i++
                }
                blocks += HapiMdBlock.BulletItem(m.groupValues[1], itemLines.joinToString(" "))
                continue
            }
            val paraLines = mutableListOf(trimmed)
            i++
            while (i < lines.size) {
                val next = lines[i].trim()
                if (next.isEmpty() ||
                    next.startsWith("```") ||
                    next.startsWith(">") ||
                    headingRegex.matches(next) ||
                    bulletListRegex.matches(next) ||
                    orderedListRegex.matches(next) ||
                    dividerRegex.matches(next) ||
                    isTableStart(lines, i) ||
                    (next.startsWith("|") && next.endsWith("|") && next.count { it == '|' } >= 2)
                ) {
                    break
                }
                paraLines += next
                i++
            }
            blocks += HapiMdBlock.Paragraph(paraLines.joinToString("\n"))
        }
        return blocks
    }

    private fun isContinuationLine(raw: String): Boolean {
        if (!raw.startsWith("  ") && !raw.startsWith("\t")) return false
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return !bulletListRegex.matches(trimmed) && !orderedListRegex.matches(trimmed) && !trimmed.startsWith("```")
    }

    private fun isTableStart(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val header = lines[index].trim()
        val sep = lines[index + 1].trim()
        return header.contains('|') && tableSepRegex.matches(sep)
    }

    private fun splitTableRow(line: String): List<String> {
        var s = line.trim()
        if (s.startsWith("|")) s = s.substring(1)
        if (s.endsWith("|")) s = s.substring(0, s.length - 1)
        return s.split('|').map { it.trim() }
    }

    fun formatInline(
        text: String,
        codeBg: Color,
        codeFg: Color,
        linkColor: Color,
    ): AnnotatedString = buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            // Inline code: `...`
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    val code = text.substring(i + 1, end)
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = codeBg,
                            color = codeFg,
                        ),
                    )
                    append(" $code ")
                    pop()
                    i = end + 1
                    continue
                }
            }
            // Markdown link: [label](target)
            if (text[i] == '[') {
                val closeBracket = text.indexOf(']', i + 1)
                if (closeBracket > i + 1 && closeBracket + 1 < n && text[closeBracket + 1] == '(') {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        pushStyle(
                            SpanStyle(
                                color = linkColor,
                                textDecoration = TextDecoration.Underline,
                                fontWeight = FontWeight.Medium,
                            ),
                        )
                        append(label)
                        pop()
                        i = closeParen + 1
                        continue
                    }
                }
            }
            // Bold: **...**
            if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    val inner = text.substring(i + 2, end)
                    pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                    append(formatInline(inner, codeBg, codeFg, linkColor))
                    pop()
                    i = end + 2
                    continue
                }
            }
            // Italic: *...* (single asterisk, not space after)
            if (text[i] == '*' && i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*') {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1 && text[end - 1] != ' ') {
                    val inner = text.substring(i + 1, end)
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(inner)
                    pop()
                    i = end + 1
                    continue
                }
            }
            append(text[i])
            i++
        }
    }
}

internal fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}

@Composable
internal fun HapiMarkdownText(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = colors.surface.luminance() < 0.5f
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val borderCol = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.28f)
    val codeBg = if (isDark) colors.surfaceContainerHigh else colors.surfaceContainerHighest.copy(alpha = 0.72f)
    val codeFg = colors.onSurface
    val linkColor = colors.primary
    val context = LocalContext.current
    val blocks = remember(markdown) { HapiMarkdownParser.parse(markdown) }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is HapiMdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> MaterialTheme.typography.titleLarge
                            2 -> MaterialTheme.typography.titleMedium
                            else -> MaterialTheme.typography.titleSmall
                        }
                        Text(
                            text = HapiMarkdownParser.formatInline(block.text, codeBg, codeFg, linkColor),
                            style = style.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.onSurface,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }

                    is HapiMdBlock.Paragraph -> {
                        Text(
                            text = HapiMarkdownParser.formatInline(block.text, codeBg, codeFg, linkColor),
                            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.5.sp),
                            color = colors.onSurface,
                        )
                    }

                    is HapiMdBlock.BulletItem -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = block.marker,
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.5.sp),
                                color = colors.primary.copy(alpha = 0.85f),
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = HapiMarkdownParser.formatInline(block.text, codeBg, codeFg, linkColor),
                                style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.5.sp),
                                color = colors.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is HapiMdBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(vertical = 2.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(colors.primary.copy(alpha = 0.55f)),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = HapiMarkdownParser.formatInline(block.text, codeBg, codeFg, linkColor),
                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp),
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    is HapiMdBlock.CodeBlock -> {
                        var copied by remember(block.code) { mutableStateOf(false) }
                        LaunchedEffect(copied) {
                            if (copied) {
                                delay(1600)
                                copied = false
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cardBg,
                            border = BorderStroke(ThetaHairline, borderCol),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(colors.surfaceContainerHigh.copy(alpha = if (isDark) 0.5f else 0.45f))
                                        .padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = block.language.ifBlank { "code" },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                        fontWeight = FontWeight.Medium,
                                    )
                                    Row(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable {
                                                copyToClipboard(context, "HAPI code", block.code)
                                                copied = true
                                            }
                                            .padding(horizontal = 6.dp, vertical = 2.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        if (copied) {
                                            HapiCheckIcon(tint = colors.primary)
                                        } else {
                                            HapiCopyIcon(tint = colors.onSurfaceVariant)
                                        }
                                        Text(
                                            text = if (copied) hapiUiTr("已复制", "Copied") else hapiUiTr("复制", "Copy"),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (copied) colors.primary else colors.onSurfaceVariant,
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    Text(
                                        text = block.code,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            lineHeight = 19.sp,
                                        ),
                                        color = colors.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    is HapiMdBlock.Table -> {
                        val colCount = maxOf(
                            block.headers.size,
                            block.rows.maxOfOrNull { it.size } ?: 0,
                        )
                        if (colCount > 0) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cardBg,
                                border = BorderStroke(ThetaHairline, borderCol),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .horizontalScroll(rememberScrollState())
                                        .padding(vertical = 4.dp),
                                ) {
                                    if (block.headers.isNotEmpty()) {
                                        Row(
                                            modifier = Modifier
                                                .background(colors.surfaceContainerHigh.copy(alpha = if (isDark) 0.45f else 0.4f))
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                        ) {
                                            for (c in 0 until colCount) {
                                                Text(
                                                    text = HapiMarkdownParser.formatInline(
                                                        block.headers.getOrElse(c) { "" },
                                                        codeBg,
                                                        codeFg,
                                                        linkColor,
                                                    ),
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = FontWeight.SemiBold,
                                                    ),
                                                    color = colors.onSurface,
                                                    modifier = Modifier
                                                        .widthIn(min = 92.dp, max = 210.dp)
                                                        .padding(end = 12.dp),
                                                )
                                            }
                                        }
                                        HorizontalDivider(color = borderCol)
                                    }
                                    block.rows.forEachIndexed { idx, row ->
                                        if (idx > 0) {
                                            HorizontalDivider(color = borderCol.copy(alpha = 0.6f))
                                        }
                                        Row(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                                            for (c in 0 until colCount) {
                                                Text(
                                                    text = HapiMarkdownParser.formatInline(
                                                        row.getOrElse(c) { "" },
                                                        codeBg,
                                                        codeFg,
                                                        linkColor,
                                                    ),
                                                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 19.sp),
                                                    color = colors.onSurface,
                                                    modifier = Modifier
                                                        .widthIn(min = 92.dp, max = 210.dp)
                                                        .padding(end = 12.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HapiMdBlock.Divider -> {
                        HorizontalDivider(
                            color = borderCol,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun HapiUnifiedDiffView(
    parsedDiff: HapiParsedDiff,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val borderCol = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)
    val addBg = if (isDark) Color(0xFF143521) else Color(0xFFE6F6EC)
    val addFg = if (isDark) Color(0xFF8BE2AA) else Color(0xFF146537)
    val delBg = if (isDark) Color(0xFF3A1A1E) else Color(0xFFFCEAEB)
    val delFg = if (isDark) Color(0xFFF49AA2) else Color(0xFF9F1D2B)
    val hunkBg = if (isDark) colors.surfaceContainerHigh.copy(alpha = 0.72f) else colors.surfaceContainerHigh.copy(alpha = 0.55f)

    if (parsedDiff.isBinary) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cardBg,
            border = BorderStroke(ThetaHairline, borderCol),
            modifier = modifier.fillMaxWidth(),
        ) {
            Text(
                text = hapiUiTr("二进制文件，无法显示文本差异。", "Binary file; text diff unavailable."),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(14.dp),
            )
        }
        return
    }

    if (parsedDiff.hunks.isEmpty()) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cardBg,
            border = BorderStroke(ThetaHairline, borderCol),
            modifier = modifier.fillMaxWidth(),
        ) {
            Text(
                text = hapiUiTr("无文本差异", "No text changes"),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(14.dp),
            )
        }
        return
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = BorderStroke(ThetaHairline, borderCol),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (parsedDiff.filePath.isNotBlank() || parsedDiff.additions > 0 || parsedDiff.deletions > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(hunkBg)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = parsedDiff.filePath.ifBlank { "diff" },
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (parsedDiff.additions > 0) {
                        Text(
                            text = "+${parsedDiff.additions}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = addFg,
                        )
                    }
                    if (parsedDiff.deletions > 0) {
                        Text(
                            text = "-${parsedDiff.deletions}",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = delFg,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
            ) {
                parsedDiff.hunks.forEach { hunk ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(hunkBg.copy(alpha = if (isDark) 0.55f else 0.7f))
                            .padding(horizontal = 12.dp, vertical = 5.dp),
                    ) {
                        Text(
                            text = hunk.header,
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = colors.onSurfaceVariant,
                        )
                    }
                    hunk.lines.forEach { line ->
                        val bg = when (line.kind) {
                            HapiDiffLineKind.ADD -> addBg
                            HapiDiffLineKind.DELETE -> delBg
                            else -> Color.Transparent
                        }
                        val fg = when (line.kind) {
                            HapiDiffLineKind.ADD -> addFg
                            HapiDiffLineKind.DELETE -> delFg
                            HapiDiffLineKind.META -> colors.onSurfaceVariant.copy(alpha = 0.7f)
                            HapiDiffLineKind.CONTEXT -> colors.onSurface
                        }
                        val prefix = when (line.kind) {
                            HapiDiffLineKind.ADD -> "+"
                            HapiDiffLineKind.DELETE -> "-"
                            HapiDiffLineKind.CONTEXT -> " "
                            HapiDiffLineKind.META -> " "
                        }
                        val lineNo = (line.newLine ?: line.oldLine)?.toString()?.padStart(4, ' ') ?: "    "
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 8.dp, vertical = 1.5.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = lineNo,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    lineHeight = 17.sp,
                                ),
                                color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                                modifier = Modifier.padding(end = 8.dp),
                            )
                            Text(
                                text = "$prefix ${line.text}",
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                ),
                                color = fg,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }
    }
}
