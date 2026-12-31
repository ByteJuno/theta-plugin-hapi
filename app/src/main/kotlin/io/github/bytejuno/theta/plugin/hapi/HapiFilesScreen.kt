package io.github.bytejuno.theta.plugin.hapi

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.bytejuno.thetacore.sdk.ui.ThetaCircularProgress
import io.github.bytejuno.thetacore.sdk.ui.ThetaDivider
import io.github.bytejuno.thetacore.sdk.ui.ThetaSegmentedTabs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class HapiFileTarget(
    val path: String,
    val initialDiffMode: Boolean,
    val initialStaged: Boolean = false,
)

private fun formatFileSize(bytes: Long?): String {
    if (bytes == null || bytes < 0L) return ""
    return when {
        bytes < 1024 -> "${bytes} B"
        bytes < 1024 * 1024 -> String.format(java.util.Locale.ROOT, "%.1f KB", bytes / 1024.0)
        else -> String.format(java.util.Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

@Composable
internal fun HapiFilesScreen(
    sessionId: String,
    client: HapiClient,
    isDark: Boolean,
    canvasColor: Color,
    onClose: () -> Unit,
) {
    var selectedTarget by remember(sessionId) { mutableStateOf<HapiFileTarget?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(canvasColor),
    ) {
        val target = selectedTarget
        if (target != null) {
            HapiFileViewerPane(
                sessionId = sessionId,
                client = client,
                target = target,
                isDark = isDark,
                onBack = { selectedTarget = null },
            )
        } else {
            HapiFilesHubPane(
                sessionId = sessionId,
                client = client,
                isDark = isDark,
                onClose = onClose,
                onOpenFile = { selectedTarget = it },
            )
        }
    }
}

@Composable
private fun HapiFilesHubPane(
    sessionId: String,
    client: HapiClient,
    isDark: Boolean,
    onClose: () -> Unit,
    onOpenFile: (HapiFileTarget) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)

    var tabIndex by remember { mutableIntStateOf(0) } // 0=Changes, 1=Browse, 2=Search
    var gitStatus by remember(sessionId) { mutableStateOf<HapiGitStatus?>(null) }
    var gitLoading by remember(sessionId) { mutableStateOf(false) }
    var gitError by remember(sessionId) { mutableStateOf<String?>(null) }

    var browsePath by remember(sessionId) { mutableStateOf("") }
    var dirEntries by remember(sessionId) { mutableStateOf<List<HapiDirectoryEntry>>(emptyList()) }
    var browseLoading by remember(sessionId) { mutableStateOf(false) }
    var browseError by remember(sessionId) { mutableStateOf<String?>(null) }

    var searchQuery by remember(sessionId) { mutableStateOf("") }
    var searchResults by remember(sessionId) { mutableStateOf<List<HapiSessionFileEntry>>(emptyList()) }
    var searchLoading by remember(sessionId) { mutableStateOf(false) }
    var searchError by remember(sessionId) { mutableStateOf<String?>(null) }

    fun loadGit() {
        scope.launch {
            gitLoading = true
            gitError = null
            try {
                gitStatus = client.getGitStatus(sessionId)
            } catch (e: Exception) {
                gitError = e.message ?: HapiL10n.tr("无法读取 Git 状态", "Failed to load Git status")
            } finally {
                gitLoading = false
            }
        }
    }

    fun loadDir(path: String) {
        scope.launch {
            browseLoading = true
            browseError = null
            try {
                dirEntries = client.listSessionDirectory(sessionId, path)
                    .sortedWith(compareBy<HapiDirectoryEntry> { it.type != "directory" }.thenBy { it.name.lowercase() })
                browsePath = path
            } catch (e: Exception) {
                browseError = e.message ?: HapiL10n.tr("无法浏览目录", "Failed to browse directory")
            } finally {
                browseLoading = false
            }
        }
    }

    fun runSearch(q: String) {
        scope.launch {
            searchLoading = true
            searchError = null
            try {
                searchResults = client.searchSessionFiles(sessionId, q, limit = 120)
            } catch (e: Exception) {
                searchError = e.message ?: HapiL10n.tr("搜索文件失败", "File search failed")
            } finally {
                searchLoading = false
            }
        }
    }

    LaunchedEffect(sessionId, tabIndex) {
        when (tabIndex) {
            0 -> if (gitStatus == null && !gitLoading) loadGit()
            1 -> if (dirEntries.isEmpty() && !browseLoading) loadDir(browsePath)
            2 -> if (searchResults.isEmpty() && !searchLoading) runSearch(searchQuery)
        }
    }

    LaunchedEffect(searchQuery, tabIndex) {
        if (tabIndex != 2) return@LaunchedEffect
        delay(280L)
        runSearch(searchQuery)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header matching iphone-changes.webp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Surface(
                onClick = onClose,
                shape = CircleShape,
                color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                border = BorderStroke(ThetaHairline, hairline),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    HapiBackIcon(tint = colors.onSurface)
                }
            }
            Text(
                text = hapiUiTr("文件", "Files"),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
            )
            Surface(
                onClick = {
                    when (tabIndex) {
                        0 -> loadGit()
                        1 -> loadDir(browsePath)
                        else -> runSearch(searchQuery)
                    }
                },
                shape = CircleShape,
                color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                border = BorderStroke(ThetaHairline, hairline),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    HapiRefreshIcon(tint = colors.onSurface)
                }
            }
        }

        ThetaSegmentedTabs(
            labels = listOf(
                hapiUiTr("变更", "Changes"),
                hapiUiTr("浏览", "Browse"),
                hapiUiTr("搜索", "Search"),
            ),
            selectedIndex = tabIndex,
            onSelect = { tabIndex = it },
        )

        when (tabIndex) {
            0 -> {
                if (gitLoading && gitStatus == null) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ThetaCircularProgress(size = 26.dp, strokeWidth = 2.2.dp)
                    }
                } else if (gitError != null && gitStatus == null) {
                    HapiFilesErrorCard(gitError!!)
                } else {
                    val status = gitStatus ?: HapiGitStatus()
                    val branchTitle = status.branch.ifBlank { "HEAD" }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        item(key = "branch-info") {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(horizontal = 4.dp),
                            ) {
                                HapiGitBranchIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                Column {
                                    Text(
                                        text = branchTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.onSurface,
                                    )
                                    Text(
                                        text = if (HapiL10n.isChineseUi()) {
                                            "${status.staged.size} 已暂存 · ${status.unstaged.size} 未暂存"
                                        } else {
                                            "${status.staged.size} staged · ${status.unstaged.size} unstaged"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        if (status.staged.isNotEmpty()) {
                            item(key = "hdr-staged") {
                                Text(
                                    text = if (HapiL10n.isChineseUi()) "已暂存 (${status.staged.size})" else "Staged (${status.staged.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                )
                            }
                            item(key = "list-staged") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cardBg,
                                    border = BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        status.staged.forEachIndexed { idx, file ->
                                            if (idx > 0) ThetaDivider(insetStart = 14.dp, insetEnd = 14.dp)
                                            HapiGitFileRow(file = file, isDark = isDark) {
                                                onOpenFile(
                                                    HapiFileTarget(
                                                        path = file.path,
                                                        initialDiffMode = file.statusCode != "?",
                                                        initialStaged = true,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (status.unstaged.isNotEmpty()) {
                            item(key = "hdr-unstaged") {
                                Text(
                                    text = if (HapiL10n.isChineseUi()) "未暂存 (${status.unstaged.size})" else "Unstaged (${status.unstaged.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 4.dp, top = 4.dp),
                                )
                            }
                            item(key = "list-unstaged") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cardBg,
                                    border = BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        status.unstaged.forEachIndexed { idx, file ->
                                            if (idx > 0) ThetaDivider(insetStart = 14.dp, insetEnd = 14.dp)
                                            HapiGitFileRow(file = file, isDark = isDark) {
                                                onOpenFile(
                                                    HapiFileTarget(
                                                        path = file.path,
                                                        initialDiffMode = file.statusCode != "?",
                                                        initialStaged = false,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (status.staged.isEmpty() && status.unstaged.isEmpty()) {
                            item(key = "clean") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cardBg,
                                    border = BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = hapiUiTr("工作区干净，暂无未提交改动。", "Working tree clean. No pending changes."),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                // Breadcrumbs
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        onClick = { loadDir("") },
                        shape = CircleShape,
                        color = if (browsePath.isEmpty()) colors.primaryContainer else colors.surfaceContainerHigh,
                    ) {
                        Text(
                            text = hapiUiTr("根目录", "Root"),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (browsePath.isEmpty()) colors.onPrimaryContainer else colors.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                    val parts = browsePath.split('/').filter { it.isNotBlank() }
                    var acc = ""
                    parts.forEachIndexed { idx, part ->
                        acc = if (acc.isEmpty()) part else "$acc/$part"
                        val targetPath = acc
                        Text("/", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        Surface(
                            onClick = { loadDir(targetPath) },
                            shape = CircleShape,
                            color = if (idx == parts.lastIndex) colors.primaryContainer else colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = part,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (idx == parts.lastIndex) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }

                when {
                    browseLoading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ThetaCircularProgress(size = 26.dp, strokeWidth = 2.2.dp)
                    }
                    browseError != null -> HapiFilesErrorCard(browseError!!)
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                        ) {
                            item(key = "dir-card") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cardBg,
                                    border = BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Column {
                                        if (dirEntries.isEmpty()) {
                                            Text(
                                                text = hapiUiTr("空目录", "Empty directory"),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = colors.onSurfaceVariant,
                                                modifier = Modifier.padding(16.dp),
                                            )
                                        }
                                        dirEntries.forEachIndexed { idx, entry ->
                                            if (idx > 0) ThetaDivider(insetStart = 14.dp, insetEnd = 14.dp)
                                            val fullRel = if (browsePath.isBlank()) entry.name else "$browsePath/${entry.name}"
                                            val isDir = entry.type == "directory"
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clickable {
                                                        if (isDir) loadDir(fullRel)
                                                        else onOpenFile(HapiFileTarget(path = fullRel, initialDiffMode = false))
                                                    }
                                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                if (isDir) HapiFolderIcon(tint = colors.primary, modifier = Modifier.size(18.dp))
                                                else HapiFileIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                                Text(
                                                    text = entry.name,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    fontWeight = if (isDir) FontWeight.Medium else FontWeight.Normal,
                                                    color = colors.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f),
                                                )
                                                if (isDir) {
                                                    HapiChevronRightIcon(tint = colors.onSurfaceVariant.copy(alpha = 0.6f), modifier = Modifier.size(15.dp))
                                                } else {
                                                    Text(
                                                        text = formatFileSize(entry.size),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = colors.onSurfaceVariant,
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

            else -> {
                Surface(
                    shape = CircleShape,
                    color = cardBg,
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HapiSearchIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
                        Box(modifier = Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) {
                                Text(
                                    text = hapiUiTr("搜索文件名或路径…", "Search file name or path…"),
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
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .clickable { searchQuery = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                HapiCloseIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(13.dp))
                            }
                        }
                    }
                }

                when {
                    searchLoading && searchResults.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ThetaCircularProgress(size = 26.dp, strokeWidth = 2.2.dp)
                    }
                    searchError != null -> HapiFilesErrorCard(searchError!!)
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(searchResults, key = { _, f -> f.filePath }) { _, f ->
                                Surface(
                                    onClick = { onOpenFile(HapiFileTarget(path = f.filePath, initialDiffMode = false)) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = cardBg,
                                    border = BorderStroke(ThetaHairline, hairline),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        HapiFileIcon(tint = colors.onSurfaceVariant, modifier = Modifier.size(16.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = f.fileName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            val parent = f.filePath.substringBeforeLast('/', "")
                                            if (parent.isNotBlank()) {
                                                Text(
                                                    text = parent,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Text(
                                            text = formatFileSize(f.size),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = colors.onSurfaceVariant,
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

@Composable
private fun HapiGitFileRow(
    file: HapiGitFileChange,
    isDark: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val addColor = if (isDark) Color(0xFF7DE2A4) else Color(0xFF1B7A43)
    val delColor = if (isDark) Color(0xFFF49AA2) else Color(0xFFB3261E)
    val badgeColor = when (file.statusCode.uppercase()) {
        "A" -> addColor
        "M" -> if (isDark) Color(0xFF79AFFF) else Color(0xFF1B6EF3)
        "D", "U" -> delColor
        "R", "C" -> if (isDark) Color(0xFFFFC169) else Color(0xFFB26A00)
        else -> colors.onSurfaceVariant
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = file.fileName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = file.directory.ifBlank { hapiUiTr("项目根目录", "Project root") },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (file.additions > 0 || file.deletions > 0) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (file.additions > 0) {
                    Text(
                        text = "+${file.additions}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = addColor,
                    )
                }
                if (file.deletions > 0) {
                    Text(
                        text = "-${file.deletions}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = delColor,
                    )
                }
            }
        }
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = badgeColor.copy(alpha = 0.12f),
            border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.55f)),
            modifier = Modifier.size(22.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = file.statusCode.take(1),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                    ),
                    color = badgeColor,
                )
            }
        }
    }
}

@Composable
private fun HapiFileViewerPane(
    sessionId: String,
    client: HapiClient,
    target: HapiFileTarget,
    isDark: Boolean,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val hairline = colors.outlineVariant.copy(alpha = if (isDark) 0.35f else 0.25f)
    val cardBg = thetaCardColor(isDark, colors.surfaceContainerLow, colors.surfaceContainerLowest)

    var showDiff by remember(target.path) { mutableStateOf(target.initialDiffMode) }
    var staged by remember(target.path) { mutableStateOf(target.initialStaged) }
    var loading by remember(target.path) { mutableStateOf(true) }
    var error by remember(target.path) { mutableStateOf<String?>(null) }
    var parsedDiff by remember(target.path, staged) { mutableStateOf<HapiParsedDiff?>(null) }
    var fileContent by remember(target.path) { mutableStateOf<HapiFileContent?>(null) }
    var menuOpen by remember { mutableStateOf(false) }

    fun reload() {
        scope.launch {
            loading = true
            error = null
            try {
                if (showDiff) {
                    parsedDiff = client.getGitDiffFile(sessionId, target.path, staged = staged)
                } else {
                    fileContent = client.readSessionFile(sessionId, target.path)
                }
            } catch (e: Exception) {
                error = e.message ?: HapiL10n.tr("加载失败", "Failed to load")
            } finally {
                loading = false
            }
        }
    }

    LaunchedEffect(target.path, showDiff, staged) {
        reload()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Header matching iphone-diff.webp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                border = BorderStroke(ThetaHairline, hairline),
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    HapiBackIcon(tint = colors.onSurface)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = target.path.substringAfterLast('/'),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeLabel = formatFileSize(fileContent?.size)
                Text(
                    text = if (sizeLabel.isNotBlank()) "${target.path} · $sizeLabel" else target.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                Surface(
                    onClick = { menuOpen = true },
                    shape = CircleShape,
                    color = thetaGlassColor(isDark, colors.surfaceContainerHigh),
                    border = BorderStroke(ThetaHairline, hairline),
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        HapiMoreHorizIcon(tint = colors.onSurface)
                    }
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text(hapiUiTr("复制路径", "Copy path")) },
                        onClick = {
                            menuOpen = false
                            copyToClipboard(context, "HAPI path", target.path)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(hapiUiTr("复制内容", "Copy content")) },
                        onClick = {
                            menuOpen = false
                            val text = if (showDiff) {
                                parsedDiff?.hunks?.joinToString("\n") { h ->
                                    h.header + "\n" + h.lines.joinToString("\n") { it.text }
                                }.orEmpty()
                            } else fileContent?.content.orEmpty()
                            copyToClipboard(context, "HAPI file", text)
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(hapiUiTr("刷新", "Refresh")) },
                        onClick = {
                            menuOpen = false
                            reload()
                        },
                    )
                }
            }
        }

        // Pills: Diff | File  ·  Unstaged | Staged
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HapiPillToggle(hapiUiTr("差异", "Diff"), selected = showDiff) { showDiff = true }
            HapiPillToggle(hapiUiTr("文件", "File"), selected = !showDiff) { showDiff = false }
            if (showDiff) {
                Text("·", color = colors.onSurfaceVariant, modifier = Modifier.padding(horizontal = 2.dp))
                HapiPillToggle(hapiUiTr("未暂存", "Unstaged"), selected = !staged) { staged = false }
                HapiPillToggle(hapiUiTr("已暂存", "Staged"), selected = staged) { staged = true }
            }
        }

        when {
            loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ThetaCircularProgress(size = 26.dp, strokeWidth = 2.2.dp)
            }
            error != null -> HapiFilesErrorCard(error!!)
            showDiff -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                ) {
                    HapiUnifiedDiffView(
                        parsedDiff = parsedDiff ?: HapiParsedDiff(filePath = target.path),
                        isDark = isDark,
                    )
                    Spacer(Modifier.height(24.dp))
                }
            }
            else -> {
                val fc = fileContent
                if (fc == null || fc.isBinary) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (fc?.isBinary == true) {
                                hapiUiTr("二进制文件，不支持文本预览。", "Binary file; text preview unavailable.")
                            } else {
                                hapiUiTr("无法读取文件内容。", "Unable to read file content.")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                } else {
                    val fileLines = remember(fc.content) { fc.content.replace("\r\n", "\n").split('\n') }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cardBg,
                        border = BorderStroke(ThetaHairline, hairline),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        SelectionContainer {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .horizontalScroll(rememberScrollState()),
                                contentPadding = PaddingValues(vertical = 8.dp),
                            ) {
                                itemsIndexed(fileLines) { idx, line ->
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 1.dp),
                                        verticalAlignment = Alignment.Top,
                                    ) {
                                        Text(
                                            text = (idx + 1).toString().padStart(4, ' '),
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                lineHeight = 17.sp,
                                            ),
                                            color = colors.onSurfaceVariant.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(end = 10.dp),
                                        )
                                        Text(
                                            text = line,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 12.sp,
                                                lineHeight = 17.sp,
                                            ),
                                            color = colors.onSurface,
                                            softWrap = false,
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

@Composable
private fun HapiPillToggle(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) colors.primary else colors.surfaceContainerHigh,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = if (selected) colors.onPrimary else colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun HapiFilesErrorCard(message: String) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.errorContainer,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onErrorContainer,
            modifier = Modifier.padding(14.dp),
        )
    }
}
