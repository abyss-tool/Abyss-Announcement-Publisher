package com.abyss.sovereign.data

import org.json.JSONObject

/**
 * 深渊工具「更新日志」发布通道 —— 对应 apex-Administrator 的写日志触发发版。
 *
 * 事实源（与 abyss-tool/Abyss-Tools 的 auto-release.yml 同规则）：
 * - 线上版本 = 发布仓 version.json；主干版本 = `AppInfo.VERSION_NAME`；
 * - 下一版 = 主干版本 > 线上版本 ? 主干版本 : 线上版本 patch+1；
 * - 发版时若存在 `docs/release-notes/v<版本>.md` 则逐行采用为更新要点，缺失才从提交历史抽取。
 *
 * 因此手机上写要点 → 提交到开发仓 main：
 * - 不带 [skip release] → 立即触发 Auto Release（发送即发版）；
 * - 带 [skip release] → 只落文件，等该版本发布时被采用（缓发布到未来版本）。
 *
 * 文件格式门禁与 tools/validate_release_notes.py 同源，发送前在本地预检（≥3 条要点、
 * 无占位符、无合并噪音、breaking 置首）。
 */
class ReleaseNotesRepository(private val api: GitHubClient) {

    /** 版本定位：线上 / 主干 / 下一版。 */
    data class Position(val channelVersion: String, val channelCode: Int, val appInfoVersion: String, val appInfoCode: Int) {
        val nextVersion: String get() = SemVer.nextVersion(appInfoVersion, channelVersion)
    }

    /** 开发仓里的一份更新说明。 */
    data class NotesFile(val version: String, val path: String, val bullets: List<String>, val released: Boolean)

    suspend fun position(toolsRepo: String, releaseRepo: String): Position {
        val channel = runCatching { api.readFile(releaseRepo, "main", "version.json")?.let { JSONObject(it) } }.getOrNull()
        val appInfo = runCatching { api.readFile(toolsRepo, "main", APPINFO_PATH) }.getOrNull().orEmpty()
        val appVer = VERSION_NAME_RE.find(appInfo)?.groupValues?.get(1) ?: "0.0.0"
        val appCode = VERSION_CODE_RE.find(appInfo)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return Position(
            channelVersion = channel?.str("versionName") ?: "0.0.0",
            channelCode = channel?.intOr("versionCode") ?: 0,
            appInfoVersion = appVer,
            appInfoCode = appCode
        )
    }

    /** 开发仓里的更新说明（新→旧）；[released] 按线上版本判定。 */
    suspend fun list(toolsRepo: String, position: Position, limit: Int = 12): List<NotesFile> {
        val files = api.listDir(toolsRepo, "main", NOTES_DIR)
            .filter { !it.isDir && NOTES_NAME_RE.matches(it.name) }
            .sortedByDescending { it.name }
            .take(limit)
        return files.map { f ->
            val version = f.name.removePrefix("v").removeSuffix(".md")
            val bullets = runCatching { parseBullets(api.readFile(toolsRepo, "main", f.path).orEmpty()) }.getOrDefault(emptyList())
            NotesFile(version, f.path, bullets, released = SemVer.gte(position.channelVersion, version))
        }
    }

    suspend fun read(toolsRepo: String, path: String): String? = api.readFile(toolsRepo, "main", path)

    /** 与 validate_release_notes.py 同源的预检；返回问题列表（空 = 可通过）。 */
    fun validate(bullets: List<String>): List<String> {
        val cleaned = bullets.map { it.trim() }.filter { it.isNotEmpty() }
        val problems = ArrayList<String>()
        val text = render("0.0.0", cleaned)
        if (cleaned.isEmpty()) problems += "还没有要点"
        if (cleaned.size < MIN_BULLETS) problems += "要点至少 ${MIN_BULLETS} 条（当前 ${cleaned.size}）"
        if (cleaned.size > MAX_BULLETS) problems += "要点最多 ${MAX_BULLETS} 条（当前 ${cleaned.size}）"
        if (text.length < 20) problems += "总字数不足 20 字"
        if (text.length > 4000) problems += "总字数超过 4000 字"
        PLACEHOLDERS.firstOrNull { it.containsMatchIn(text) }?.let { problems += "含占位符「${it.pattern}」" }
        NOISE.firstOrNull { it.containsMatchIn(text) }?.let { problems += "含自动合并信息（${it.pattern}），请改写为用户可感知的变更" }
        if (cleaned.any { b -> BREAKING.any { b.contains(it, ignoreCase = true) } }) {
            val first = cleaned.firstOrNull().orEmpty()
            if (BREAKING.none { first.contains(it, ignoreCase = true) }) problems += "含破坏性变更关键词时，第一条要点必须以「BREAKING」开头"
        }
        return problems
    }

    /** 渲染为开发仓的说明文件（与 gen_release_note.py 的产物同形）。 */
    fun render(version: String, bullets: List<String>): String {
        val body = bullets.map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n") { "- $it" }
        return "# v$version 发布要点\n\n$body\n"
    }

    /**
     * 提交更新说明到开发仓 main。
     * @param deferred true = 缓发布（提交带 [skip release]，不触发发版）
     */
    suspend fun publish(toolsRepo: String, version: String, bullets: List<String>, deferred: Boolean): CommitResult {
        require(Regex("^\\d+\\.\\d+\\.\\d+$").matches(version)) { "版本号格式应为 X.Y.Z" }
        val path = "$NOTES_DIR/v$version.md"
        val message = "docs(release-notes): v$version 更新要点（via Abyss Sovereign）" + if (deferred) " [skip release]" else ""
        return api.commitFiles(toolsRepo, "main", message, listOf(FileUpload(path, render(version, bullets).toByteArray(Charsets.UTF_8))))
    }

    companion object {
        const val NOTES_DIR = "docs/release-notes"
        const val APPINFO_PATH = "core/common/src/main/kotlin/com/abyss/tools/core/common/AppInfo.kt"
        const val MIN_BULLETS = 3
        const val MAX_BULLETS = 12

        private val NOTES_NAME_RE = Regex("^v\\d+\\.\\d+\\.\\d+\\.md$")
        private val VERSION_NAME_RE = Regex("VERSION_NAME:\\s*String\\s*=\\s*\"([^\"]+)\"")
        private val VERSION_CODE_RE = Regex("VERSION_CODE:\\s*Int\\s*=\\s*(\\d+)")
        private val PLACEHOLDERS = listOf(
            Regex("(?<![A-Za-z])todo(?![A-Za-z])", RegexOption.IGNORE_CASE),
            Regex("(?<![A-Za-z])tbd(?![A-Za-z])", RegexOption.IGNORE_CASE),
            Regex("(?<![A-Za-z])xxx(?![A-Za-z])", RegexOption.IGNORE_CASE),
            Regex("待补充"), Regex("待填写"), Regex("尚未填写")
        )
        private val NOISE = listOf(
            Regex("Merge (pull request|PR) #\\d+", RegexOption.IGNORE_CASE),
            Regex("Merge (remote-tracking )?branch", RegexOption.IGNORE_CASE),
            Regex("auto-merge", RegexOption.IGNORE_CASE)
        )
        private val BREAKING = listOf("BREAKING", "breaking change", "破坏性变更", "升级注意")

        private val BULLET_RE = Regex("^\\s*(?:[-*]|\\d+[.)])\\s+(.+?)\\s*$")

        /** 从说明文件里抽要点（剥掉列表符）。 */
        fun parseBullets(markdown: String): List<String> =
            markdown.lineSequence().mapNotNull { BULLET_RE.find(it)?.groupValues?.get(1) }.toList()
    }
}
