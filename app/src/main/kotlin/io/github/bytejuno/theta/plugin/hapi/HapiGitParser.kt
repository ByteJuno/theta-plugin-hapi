package io.github.bytejuno.theta.plugin.hapi

internal data class HapiNumstatEntry(
    val additions: Int,
    val deletions: Int,
    val binary: Boolean = false,
)

internal data class HapiGitFileChange(
    val path: String,
    val statusCode: String,
    val staged: Boolean,
    val additions: Int = 0,
    val deletions: Int = 0,
    val binary: Boolean = false,
    val renamedFrom: String? = null,
) {
    val fileName: String get() = path.substringAfterLast('/')
    val directory: String get() {
        val dir = path.substringBeforeLast('/', missingDelimiterValue = "")
        return dir
    }
}

internal data class HapiGitStatus(
    val branch: String = "",
    val upstream: String? = null,
    val ahead: Int = 0,
    val behind: Int = 0,
    val staged: List<HapiGitFileChange> = emptyList(),
    val unstaged: List<HapiGitFileChange> = emptyList(),
)

internal enum class HapiDiffLineKind {
    CONTEXT,
    ADD,
    DELETE,
    META,
}

internal data class HapiDiffLine(
    val kind: HapiDiffLineKind,
    val text: String,
    val oldLine: Int? = null,
    val newLine: Int? = null,
)

internal data class HapiDiffHunk(
    val header: String,
    val lines: List<HapiDiffLine>,
)

internal data class HapiParsedDiff(
    val filePath: String = "",
    val additions: Int = 0,
    val deletions: Int = 0,
    val hunks: List<HapiDiffHunk> = emptyList(),
    val isBinary: Boolean = false,
)

internal object HapiGitParser {
    private val branchAbRegex = Regex("^# branch\\.ab \\+(\\d+) -(\\d+)$")
    private val ordinaryV2Regex = Regex("^1 (.)(.) \\S+ \\d+ \\d+ \\d+ [0-9a-f]+ [0-9a-f]+ (.+)$")
    private val renameV2Regex = Regex("^2 (.)(.) \\S+ \\d+ \\d+ \\d+ [0-9a-f]+ [0-9a-f]+ [RC]\\d+ (.+)\\t(.+)$")
    private val unmergedV2Regex = Regex("^u (.)(.) \\S+ \\d+ \\d+ \\d+ \\d+ [0-9a-f]+ [0-9a-f]+ [0-9a-f]+ (.+)$")
    private val hunkHeaderRegex = Regex("^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@(.*)$")
    private val numstatRegex = Regex("^(\\d+|-)\\t(\\d+|-)\\t(.+)$")
    private val v1StatusRegex = Regex("^([ MADRCU?!])([ MADRCU?!]) (.+)$")
    private val v1BranchRegex = Regex("^## ([^.\\s]+)(?:\\.\\.\\.([^\\s]+))?(?: \\[(.+)])?$")

    fun parseGitStatus(stdout: String): HapiGitStatus {
        val lines = stdout.replace("\r\n", "\n").lineSequence()
            .map { it.trimEnd() }
            .filter { it.isNotEmpty() }
            .toList()
        var branch = ""
        var upstream: String? = null
        var ahead = 0
        var behind = 0
        val staged = mutableListOf<HapiGitFileChange>()
        val unstaged = mutableListOf<HapiGitFileChange>()

        for (line in lines) {
            when {
                line.startsWith("# branch.head ") -> branch = line.removePrefix("# branch.head ").trim()
                line.startsWith("# branch.upstream ") -> upstream = line.removePrefix("# branch.upstream ").trim()
                line.startsWith("# branch.ab ") -> {
                    branchAbRegex.matchEntire(line)?.let { m ->
                        ahead = m.groupValues[1].toIntOrNull() ?: 0
                        behind = m.groupValues[2].toIntOrNull() ?: 0
                    }
                }
                line.startsWith("## ") -> {
                    v1BranchRegex.matchEntire(line)?.let { m ->
                        branch = m.groupValues[1]
                        upstream = m.groupValues[2].ifBlank { null }
                        val track = m.groupValues[3]
                        Regex("ahead (\\d+)").find(track)?.let { ahead = it.groupValues[1].toIntOrNull() ?: 0 }
                        Regex("behind (\\d+)").find(track)?.let { behind = it.groupValues[1].toIntOrNull() ?: 0 }
                    }
                }
                line.startsWith("1 ") -> {
                    ordinaryV2Regex.matchEntire(line)?.let { m ->
                        val x = m.groupValues[1]
                        val y = m.groupValues[2]
                        val path = m.groupValues[3]
                        if (x != "." && x != " ") staged += HapiGitFileChange(path = path, statusCode = x, staged = true)
                        if (y != "." && y != " ") unstaged += HapiGitFileChange(path = path, statusCode = y, staged = false)
                    }
                }
                line.startsWith("2 ") -> {
                    renameV2Regex.matchEntire(line)?.let { m ->
                        val x = m.groupValues[1]
                        val y = m.groupValues[2]
                        val path = m.groupValues[3]
                        val from = m.groupValues[4]
                        if (x != "." && x != " ") staged += HapiGitFileChange(path = path, statusCode = x, staged = true, renamedFrom = from)
                        if (y != "." && y != " ") unstaged += HapiGitFileChange(path = path, statusCode = y, staged = false, renamedFrom = from)
                    }
                }
                line.startsWith("u ") -> {
                    unmergedV2Regex.matchEntire(line)?.let { m ->
                        unstaged += HapiGitFileChange(path = m.groupValues[3], statusCode = "U", staged = false)
                    }
                }
                line.startsWith("? ") -> {
                    val path = line.removePrefix("? ")
                    unstaged += HapiGitFileChange(path = path, statusCode = "?", staged = false)
                }
                line.startsWith("! ") -> Unit
                line.startsWith("?? ") -> {
                    unstaged += HapiGitFileChange(path = line.removePrefix("?? "), statusCode = "?", staged = false)
                }
                else -> {
                    v1StatusRegex.matchEntire(line)?.let { m ->
                        val x = m.groupValues[1]
                        val y = m.groupValues[2]
                        val rawPath = m.groupValues[3]
                        val (path, from) = if (rawPath.contains(" -> ")) {
                            rawPath.substringAfter(" -> ") to rawPath.substringBefore(" -> ")
                        } else rawPath to null
                        if (x != " " && x != "?") staged += HapiGitFileChange(path = path, statusCode = x, staged = true, renamedFrom = from)
                        if (y != " ") unstaged += HapiGitFileChange(path = path, statusCode = y, staged = false, renamedFrom = from)
                    }
                }
            }
        }
        return HapiGitStatus(
            branch = branch,
            upstream = upstream,
            ahead = ahead,
            behind = behind,
            staged = staged,
            unstaged = unstaged,
        )
    }

    fun parseGitNumstat(stdout: String): Map<String, HapiNumstatEntry> {
        val map = LinkedHashMap<String, HapiNumstatEntry>()
        stdout.replace("\r\n", "\n").lineSequence().forEach { line ->
            val m = numstatRegex.matchEntire(line.trimEnd()) ?: return@forEach
            val addStr = m.groupValues[1]
            val delStr = m.groupValues[2]
            val rawPath = normalizeNumstatPath(m.groupValues[3])
            val binary = addStr == "-" || delStr == "-"
            map[rawPath] = HapiNumstatEntry(
                additions = if (binary) 0 else (addStr.toIntOrNull() ?: 0),
                deletions = if (binary) 0 else (delStr.toIntOrNull() ?: 0),
                binary = binary,
            )
        }
        return map
    }

    private fun normalizeNumstatPath(raw: String): String {
        val braceRegex = Regex("\\{([^}]*) => ([^}]*)}")
        if (braceRegex.containsMatchIn(raw)) {
            return braceRegex.replace(raw) { it.groupValues[2] }.replace("//", "/")
        }
        return if (raw.contains(" => ")) raw.substringAfter(" => ") else raw
    }

    fun mergeGitStatusWithNumstat(
        status: HapiGitStatus,
        stagedStats: Map<String, HapiNumstatEntry>,
        unstagedStats: Map<String, HapiNumstatEntry>,
    ): HapiGitStatus = status.copy(
        staged = status.staged.map { f ->
            val s = stagedStats[f.path] ?: return@map f
            f.copy(additions = s.additions, deletions = s.deletions, binary = s.binary)
        },
        unstaged = status.unstaged.map { f ->
            val s = unstagedStats[f.path] ?: return@map f
            f.copy(additions = s.additions, deletions = s.deletions, binary = s.binary)
        },
    )

    fun parseUnifiedDiff(rawDiff: String, fallbackPath: String = ""): HapiParsedDiff {
        val normalized = rawDiff.replace("\r\n", "\n")
        if (normalized.isBlank()) return HapiParsedDiff(filePath = fallbackPath)
        val lines = normalized.split('\n')
        var filePath = fallbackPath
        var totalAdd = 0
        var totalDel = 0
        var isBinary = false
        val hunks = mutableListOf<HapiDiffHunk>()
        var currentHeader: String? = null
        var currentLines = mutableListOf<HapiDiffLine>()
        var oldNum = 0
        var newNum = 0

        fun flushHunk() {
            currentHeader?.let { h ->
                hunks += HapiDiffHunk(header = h, lines = currentLines.toList())
            }
            currentHeader = null
            currentLines = mutableListOf()
        }

        for (line in lines) {
            when {
                line.startsWith("+++ b/") -> {
                    val p = line.removePrefix("+++ b/").trim()
                    if (p != "/dev/null" && p.isNotEmpty()) filePath = p
                }
                line.startsWith("Binary files ") && line.contains(" differ") -> {
                    isBinary = true
                }
                line.startsWith("@@ ") -> {
                    flushHunk()
                    currentHeader = line
                    val m = hunkHeaderRegex.matchEntire(line)
                    oldNum = m?.groupValues?.get(1)?.toIntOrNull() ?: 1
                    newNum = m?.groupValues?.get(3)?.toIntOrNull() ?: 1
                }
                currentHeader != null -> {
                    when {
                        line.startsWith("+") -> {
                            totalAdd++
                            currentLines += HapiDiffLine(HapiDiffLineKind.ADD, line.substring(1), oldLine = null, newLine = newNum++)
                        }
                        line.startsWith("-") -> {
                            totalDel++
                            currentLines += HapiDiffLine(HapiDiffLineKind.DELETE, line.substring(1), oldLine = oldNum++, newLine = null)
                        }
                        line.startsWith("\\") -> {
                            currentLines += HapiDiffLine(HapiDiffLineKind.META, line)
                        }
                        line.startsWith(" ") -> {
                            currentLines += HapiDiffLine(HapiDiffLineKind.CONTEXT, line.substring(1), oldLine = oldNum++, newLine = newNum++)
                        }
                        line.isEmpty() -> {
                            // trailing newline outside hunk content is ignored
                        }
                    }
                }
            }
        }
        flushHunk()
        return HapiParsedDiff(
            filePath = filePath,
            additions = totalAdd,
            deletions = totalDel,
            hunks = hunks,
            isBinary = isBinary,
        )
    }

    fun buildInlineEditDiff(oldText: String, newText: String, filePath: String = ""): HapiParsedDiff {
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.replace("\r\n", "\n").split('\n')
        val newLines = if (newText.isEmpty()) emptyList() else newText.replace("\r\n", "\n").split('\n')
        val diffLines = mutableListOf<HapiDiffLine>()
        oldLines.forEachIndexed { idx, s ->
            diffLines += HapiDiffLine(HapiDiffLineKind.DELETE, s, oldLine = idx + 1, newLine = null)
        }
        newLines.forEachIndexed { idx, s ->
            diffLines += HapiDiffLine(HapiDiffLineKind.ADD, s, oldLine = null, newLine = idx + 1)
        }
        val header = "@@ -1,${oldLines.size} +1,${newLines.size} @@"
        return HapiParsedDiff(
            filePath = filePath,
            additions = newLines.size,
            deletions = oldLines.size,
            hunks = if (diffLines.isEmpty()) emptyList() else listOf(HapiDiffHunk(header, diffLines)),
        )
    }
}
