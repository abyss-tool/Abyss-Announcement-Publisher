package com.abyss.sovereign.data

import org.json.JSONArray
import org.json.JSONObject

// ── JSON 便捷扩展（org.json：所有字段宽容解析，缺省即默认值）────────────────

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)

fun JSONArray.strings(): List<String> = (0 until length()).map { optString(it) }.filter { it.isNotBlank() }

/** 可空字符串：缺失 / "null" / 空 → null。 */
fun JSONObject.str(key: String): String? = optString(key).takeIf { it.isNotBlank() && it != "null" }

fun JSONObject.longOr(key: String, default: Long = 0L): Long = optLong(key, default)

fun JSONObject.intOr(key: String, default: Int = 0): Int = optInt(key, default)

fun JSONObject.boolOr(key: String, default: Boolean = false): Boolean = optBoolean(key, default)

// ── 组织 ────────────────────────────────────────────────────────────────────

/** 组织里的一个仓库（总览列表 / 过滤器）。 */
data class OrgRepo(
    val fullName: String,
    val description: String,
    val isPrivate: Boolean,
    val archived: Boolean,
    val defaultBranch: String,
    val language: String?,
    val pushedAt: String,
    val openIssues: Int,
    val htmlUrl: String,
    val fork: Boolean
) {
    val name: String get() = fullName.substringAfter('/')

    companion object {
        fun from(o: JSONObject) = OrgRepo(
            fullName = o.str("full_name").orEmpty(),
            description = o.str("description").orEmpty(),
            isPrivate = o.boolOr("private"),
            archived = o.boolOr("archived"),
            defaultBranch = o.str("default_branch") ?: "main",
            language = o.str("language"),
            pushedAt = o.str("pushed_at").orEmpty(),
            openIssues = o.intOr("open_issues_count"),
            htmlUrl = o.str("html_url").orEmpty(),
            fork = o.boolOr("fork")
        )
    }
}

// ── 工作流 ──────────────────────────────────────────────────────────────────

data class Workflow(
    val repo: String,
    val id: Long,
    val name: String,
    val path: String,
    val state: String
) {
    val fileName: String get() = path.substringAfterLast('/')
}

/** workflow_dispatch 的一个输入（动态表单据此渲染）。 */
data class DispatchInput(
    val name: String,
    val description: String,
    val type: String,
    val default: String,
    val required: Boolean,
    val options: List<String>
) {
    val isChoice: Boolean get() = options.isNotEmpty()
    val isBoolean: Boolean get() = type.equals("boolean", ignoreCase = true)
}

/**
 * 工作流 YAML 的 `on.workflow_dispatch.inputs` 轻量解析（缩进导向，覆盖本组织
 * 全部工作流写法：字符串 / choice（内联或列表）/ boolean）。REST 不暴露 inputs，
 * 只能读文件 —— 解析失败时返回空列表，表单退化为「仅选 ref」。
 */
object WorkflowInputs {

    fun isDispatchable(yaml: String): Boolean =
        Regex("^\\s*workflow_dispatch\\s*:", RegexOption.MULTILINE).containsMatchIn(yaml)

    private class Mutable(val name: String) {
        var description = ""
        var type = "string"
        var default = ""
        var required = false
        val options = ArrayList<String>()
    }

    fun parse(yaml: String): List<DispatchInput> {
        val lines = yaml.lines()
        var i = 0
        while (i < lines.size) {
            val head = Regex("^(\\s*)workflow_dispatch\\s*:\\s*$").find(lines[i])
            if (head == null) { i++; continue }
            val base = head.groupValues[1].length
            val inputs = LinkedHashMap<String, Mutable>()
            var inInputs = false
            var current: Mutable? = null
            var j = i + 1
            while (j < lines.size) {
                val ln = lines[j]
                val ind = ln.length - ln.trimStart().length
                if (ln.isNotBlank() && ind <= base) break
                val kv = Regex("^\\s*([A-Za-z0-9_-]+)\\s*:\\s*(.*)$").find(ln)
                if (kv == null) {
                    // 列表项续行（options 的多行写法）："- auto"
                    val item = Regex("^\\s*-\\s*(.+?)\\s*$").find(ln)
                    if (item != null && inInputs && current != null && ind >= base + 6) {
                        current.options.add(unquote(item.groupValues[1]))
                    }
                    j++
                    continue
                }
                val key = kv.groupValues[1]
                val value = kv.groupValues[2].trim()
                when {
                    ind == base + 2 && key == "inputs" -> { inInputs = true; current = null }
                    inInputs && ind == base + 4 -> {
                        current = Mutable(key).also { m ->
                            if (value.isNotEmpty()) m.default = unquote(value)
                            inputs[key] = m
                        }
                    }
                    inInputs && current != null && ind >= base + 6 -> {
                        val cur = current
                        when (key) {
                            "description", "desc" -> cur.description = unquote(value)
                            "type" -> cur.type = value
                            "default" -> cur.default = unquote(value)
                            "required" -> cur.required = value.equals("true", ignoreCase = true)
                            "options" -> cur.options.addAll(inlineList(value))
                        }
                    }
                }
                j++
            }
            return inputs.values.map { DispatchInput(it.name, it.description, it.type, it.default, it.required, it.options.toList()) }
        }
        return emptyList()
    }

    private fun inlineList(value: String): List<String> {
        val inner = value.trim()
        if (!inner.startsWith("[")) return emptyList()
        return inner.removePrefix("[").removeSuffix("]").split(',').map { unquote(it.trim()) }.filter { it.isNotBlank() }
    }

    private fun unquote(s: String): String {
        val t = s.trim()
        return when {
            t.length >= 2 && t.startsWith("'") && t.endsWith("'") -> t.substring(1, t.length - 1).replace("''", "'")
            t.length >= 2 && t.startsWith("\"") && t.endsWith("\"") -> t.substring(1, t.length - 1)
            else -> t
        }
    }
}

// ── 运行 / 作业 ─────────────────────────────────────────────────────────────

data class WorkflowRun(
    val id: Long,
    val repo: String,
    val workflowName: String,
    val displayTitle: String,
    val event: String,
    val status: String,
    val conclusion: String?,
    val branch: String,
    val headSha: String,
    val actor: String,
    val createdAt: String,
    val updatedAt: String,
    val htmlUrl: String,
    val runAttempt: Int
) {
    val active: Boolean get() = status != "completed"
    val failed: Boolean get() = status == "completed" && conclusion != null && conclusion !in setOf("success", "skipped", "neutral")

    companion object {
        fun from(repo: String, o: JSONObject) = WorkflowRun(
            id = o.longOr("id"),
            repo = repo,
            workflowName = o.str("name").orEmpty(),
            displayTitle = o.str("display_title").orEmpty().ifBlank { o.str("name").orEmpty() },
            event = o.str("event").orEmpty(),
            status = o.str("status").orEmpty(),
            conclusion = o.str("conclusion"),
            branch = o.str("head_branch").orEmpty(),
            headSha = o.str("head_sha").orEmpty(),
            actor = o.optJSONObject("actor")?.str("login").orEmpty(),
            createdAt = o.str("created_at").orEmpty(),
            updatedAt = o.str("updated_at").orEmpty(),
            htmlUrl = o.str("html_url").orEmpty(),
            runAttempt = o.intOr("run_attempt", 1)
        )
    }
}

data class StepInfo(val number: Int, val name: String, val status: String, val conclusion: String?)

data class Job(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String?,
    val startedAt: String,
    val completedAt: String,
    val htmlUrl: String,
    val steps: List<StepInfo>
) {
    val failed: Boolean get() = conclusion != null && conclusion !in setOf("success", "skipped", "neutral")

    companion object {
        fun from(o: JSONObject) = Job(
            id = o.longOr("id"),
            name = o.str("name").orEmpty(),
            status = o.str("status").orEmpty(),
            conclusion = o.str("conclusion"),
            startedAt = o.str("started_at").orEmpty(),
            completedAt = o.str("completed_at").orEmpty(),
            htmlUrl = o.str("html_url").orEmpty(),
            steps = o.optJSONArray("steps")?.objects()?.map { s ->
                StepInfo(s.intOr("number"), s.str("name").orEmpty(), s.str("status").orEmpty(), s.str("conclusion"))
            }.orEmpty()
        )
    }
}

/** 某次提交的检查汇总（check-runs + combined status）。 */
data class CheckState(val total: Int, val passed: Int, val failed: Int, val pending: Int, val neutral: Int) {
    val state: String
        get() = when {
            failed > 0 -> "FAILURE"
            pending > 0 -> "PENDING"
            passed > 0 -> "SUCCESS"
            else -> "NEUTRAL"
        }
}

// ── PR / Issue ──────────────────────────────────────────────────────────────

/** 搜索 API 的条目（PR 与 Issue 同构；[isPr] 区分）。 */
data class IssueItem(
    val repo: String,
    val number: Int,
    val title: String,
    val user: String,
    val state: String,
    val labels: List<String>,
    val createdAt: String,
    val updatedAt: String,
    val htmlUrl: String,
    val body: String,
    val comments: Int,
    val isPr: Boolean,
    val authorAssoc: String
) {
    val isDependabot: Boolean get() = user == "dependabot[bot]" || (user.endsWith("[bot]") && labels.any { it.equals("dependencies", ignoreCase = true) })

    companion object {
        fun from(o: JSONObject) = IssueItem(
            repo = o.str("repository_url").orEmpty().substringAfterLast("/repos/"),
            number = o.intOr("number"),
            title = o.str("title").orEmpty(),
            user = o.optJSONObject("user")?.str("login").orEmpty(),
            state = o.str("state").orEmpty(),
            labels = o.optJSONArray("labels")?.objects()?.mapNotNull { it.str("name") }.orEmpty(),
            createdAt = o.str("created_at").orEmpty(),
            updatedAt = o.str("updated_at").orEmpty(),
            htmlUrl = o.str("html_url").orEmpty(),
            body = o.str("body").orEmpty(),
            comments = o.intOr("comments"),
            isPr = o.has("pull_request"),
            authorAssoc = o.str("author_association").orEmpty()
        )

        /** 单仓 issues API 的条目（repository_url 缺省 → 调用方补 repo）。 */
        fun from(repo: String, o: JSONObject): IssueItem {
            val base = from(o.put("repository_url", "https://api.github.com/repos/$repo"))
            return if (o.has("pull_request")) base.copy(isPr = true) else base
        }
    }
}

/** PR 详情（可合并性 + 审查结论）。 */
data class PullDetail(
    val number: Int,
    val headSha: String,
    val headRef: String,
    val baseRef: String,
    val mergeable: Boolean?,
    val mergeableState: String,
    val merged: Boolean,
    val reviewDecision: String?,
    val draft: Boolean,
    val changedFiles: Int,
    val additions: Int,
    val deletions: Int,
    val commits: Int
) {
    /** 合并闸门：可合并 + 无待处理检查 + 非草稿 + 非 dirty/blocked。 */
    val mergeGate: String
        get() = when {
            merged -> "ALREADY_MERGED"
            draft -> "DRAFT"
            mergeable == false -> "CONFLICT"
            mergeableState == "blocked" -> "BLOCKED"
            mergeableState == "dirty" -> "CONFLICT"
            mergeableState == "behind" -> "BEHIND"
            else -> "OK"
        }

    companion object {
        fun from(o: JSONObject) = PullDetail(
            number = o.intOr("number"),
            headSha = o.optJSONObject("head")?.str("sha").orEmpty(),
            headRef = o.optJSONObject("head")?.str("ref").orEmpty(),
            baseRef = o.optJSONObject("base")?.str("ref").orEmpty(),
            mergeable = if (o.isNull("mergeable")) null else o.boolOr("mergeable"),
            mergeableState = o.str("mergeable_state").orEmpty(),
            merged = o.boolOr("merged"),
            reviewDecision = o.str("review_decision"),
            draft = o.boolOr("draft"),
            changedFiles = o.intOr("changed_files"),
            additions = o.intOr("additions"),
            deletions = o.intOr("deletions"),
            commits = o.intOr("commits")
        )
    }
}

// ── Release ─────────────────────────────────────────────────────────────────

data class ReleaseAsset(val name: String, val size: Long, val downloadUrl: String)

data class Release(
    val repo: String,
    val id: Long,
    val tagName: String,
    val name: String,
    val draft: Boolean,
    val prerelease: Boolean,
    val publishedAt: String,
    val htmlUrl: String,
    val body: String,
    val assets: List<ReleaseAsset>
) {
    companion object {
        fun from(repo: String, o: JSONObject) = Release(
            repo = repo,
            id = o.longOr("id"),
            tagName = o.str("tag_name").orEmpty(),
            name = o.str("name").orEmpty().ifBlank { o.str("tag_name").orEmpty() },
            draft = o.boolOr("draft"),
            prerelease = o.boolOr("prerelease"),
            publishedAt = o.str("published_at").orEmpty(),
            htmlUrl = o.str("html_url").orEmpty(),
            body = o.str("body").orEmpty(),
            assets = o.optJSONArray("assets")?.objects()?.map { ReleaseAsset(it.str("name").orEmpty(), it.longOr("size"), it.str("browser_download_url").orEmpty()) }.orEmpty()
        )
    }
}

/** 发布通道清单（Abyss-Tools-Release/version.json 的只读摘要）。 */
data class ChannelVersion(
    val versionName: String,
    val versionCode: Int,
    val tag: String,
    val publishedAt: String,
    val channel: String,
    val notes: String,
    val apkSize: Long,
    val patchFromTag: String?,
    val patchSize: Long,
    val commitSha: String?,
    /** 完整包下载地址与 SHA-256（安装最新版用）。 */
    val downloadUrl: String = "",
    val downloadSha256: String = ""
) {
    companion object {
        fun from(o: JSONObject): ChannelVersion {
            val download = o.optJSONObject("download")
            val patch = o.optJSONObject("patch")
            return ChannelVersion(
                versionName = o.str("versionName").orEmpty(),
                versionCode = o.intOr("versionCode"),
                tag = o.str("tag").orEmpty(),
                publishedAt = o.str("publishedAt").orEmpty(),
                channel = o.str("channel").orEmpty(),
                notes = o.str("notes").orEmpty(),
                apkSize = download?.longOr("sizeBytes") ?: 0L,
                patchFromTag = patch?.str("fromTag"),
                patchSize = patch?.longOr("sizeBytes") ?: 0L,
                commitSha = o.str("commitSha"),
                downloadUrl = download?.str("url").orEmpty(),
                downloadSha256 = download?.str("sha256").orEmpty()
            )
        }
    }
}

/** 通道健康裁决（channel-health.json）。 */
data class ChannelHealth(val verdict: String, val latestTag: String, val delivery: String, val skipReason: String?, val legs: Int, val aggregates: Int)

fun parseChannelHealth(o: JSONObject): ChannelHealth {
    val d = o.optJSONObject("delivery")
    val delivery = buildString {
        if (d != null && d.boolOr("patch")) append("patch")
        if (d != null && d.boolOr("full")) { if (isNotEmpty()) append(" + "); append("full") }
    }
    return ChannelHealth(
        verdict = o.str("verdict").orEmpty(),
        latestTag = o.str("latestTag").orEmpty(),
        delivery = delivery.ifBlank { "—" },
        skipReason = o.str("skipReason"),
        legs = o.intOr("legs"),
        aggregates = o.intOr("aggregates")
    )
}

/** 构建产物（Actions artifact）。 */
data class Artifact(val id: Long, val name: String, val sizeBytes: Long, val expired: Boolean, val archiveUrl: String)

fun parseArtifact(o: JSONObject) = Artifact(
    id = o.longOr("id"),
    name = o.str("name").orEmpty(),
    sizeBytes = o.longOr("size_in_bytes"),
    expired = o.boolOr("expired"),
    archiveUrl = o.str("archive_download_url").orEmpty()
)

/** 模块注册表条目（Abyss-Modules/registry.json，anur-registry-v1）。 */
data class RegistryModule(
    val id: String,
    val name: String,
    val version: String,
    val kind: String,
    val category: String,
    val summary: String,
    val risk: String,
    val official: Boolean,
    val builtin: Boolean,
    val author: String,
    val capabilities: List<String>
) {
    companion object {
        fun from(o: JSONObject) = RegistryModule(
            id = o.str("id").orEmpty(),
            name = o.str("name").orEmpty(),
            version = o.str("version").orEmpty(),
            kind = o.str("kind").orEmpty(),
            category = o.str("category").orEmpty(),
            summary = o.str("summary").orEmpty(),
            risk = o.str("risk").orEmpty(),
            official = o.boolOr("official"),
            builtin = o.boolOr("builtin"),
            author = o.optJSONObject("author")?.str("name").orEmpty(),
            capabilities = o.optJSONArray("capabilities")?.strings().orEmpty()
        )
    }
}

// ── 仓库文件 / 版本工具 ────────────────────────────────────────────────────

/** contents API 的一个条目（文件或目录）。 */
data class RepoEntry(val name: String, val path: String, val type: String, val size: Long, val sha: String) {
    val isDir: Boolean get() = type == "dir"

    companion object {
        fun from(o: JSONObject) = RepoEntry(
            name = o.str("name").orEmpty(),
            path = o.str("path").orEmpty(),
            type = o.str("type").orEmpty(),
            size = o.longOr("size"),
            sha = o.str("sha").orEmpty()
        )
    }
}

/** SemVer 工具（与深渊工具发版流水线同规则：三段整数，逐段比较）。 */
object SemVer {
    fun parse(v: String): List<Int>? {
        val parts = v.trim().removePrefix("v").split('.').map { it.toIntOrNull() }
        return if (parts.size < 2 || parts.any { it == null }) null else parts.filterNotNull()
    }

    /** a > b；任一无法解析 → false。 */
    fun gt(a: String, b: String): Boolean {
        val pa = parse(a) ?: return false
        val pb = parse(b) ?: return false
        val n = maxOf(pa.size, pb.size)
        for (i in 0 until n) {
            val x = pa.getOrElse(i) { 0 }
            val y = pb.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    fun gte(a: String, b: String): Boolean = !gt(b, a)

    fun eq(a: String, b: String): Boolean = parse(a) != null && parse(a) == parse(b)

    /** patch + 1（0.12.272 → 0.12.273）；解析失败 → 原样。 */
    fun bumpPatch(v: String): String {
        val p = parse(v)?.toMutableList() ?: return v
        while (p.size < 3) p.add(0)
        p[2] = p[2] + 1
        return p.joinToString(".")
    }

    /** 与深渊工具 auto-release「Resolve next version」同规则。 */
    fun nextVersion(appInfoVersion: String, channelVersion: String): String =
        if (gt(appInfoVersion, channelVersion)) appInfoVersion else bumpPatch(channelVersion)
}
