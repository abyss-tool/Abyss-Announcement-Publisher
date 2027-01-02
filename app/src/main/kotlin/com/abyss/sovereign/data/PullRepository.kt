package com.abyss.sovereign.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * PR / Issue 数据面：组织级搜索（Search API）+ 单条详情 + 检查状态 + 合并 / 评论 / 关闭 / 标签。
 *
 * 合并闸门：UI 只有在 [PullDetail.mergeGate] == OK 且检查全绿时才放开按钮，
 * 合并请求携带 head sha（GitHub 侧拒绝已漂移的 PR）；变更只发一次。
 */
class PullRepository(private val api: GitHubClient, private val org: String) {

    /** 组织级搜索：返回 (总数, 条目)。[extra] 追加到查询串（如 "repo:abyss-tool/Abyss-Tools"）。 */
    suspend fun search(
        what: String,
        page: Int = 1,
        perPage: Int = 40,
        extra: String = "",
        sort: String = "updated"
    ): Pair<Int, List<IssueItem>> {
        val q = "org:$org $what $extra".trim()
        val o = api.get("search/issues", mapOf("q" to q, "per_page" to perPage.toString(), "page" to page.toString(), "sort" to sort, "order" to "desc"))
        val items = o.optJSONArray("items")?.objects()?.map { IssueItem.from(it) }.orEmpty()
        return o.intOr("total_count") to items
    }

    suspend fun pull(repo: String, number: Int): PullDetail =
        PullDetail.from(api.get("repos/$repo/pulls/$number"))

    /** 某次提交的检查汇总：check-runs 逐条计数 + combined status 计 1 条。 */
    suspend fun checks(repo: String, sha: String): CheckState {
        var total = 0
        var passed = 0
        var failed = 0
        var pending = 0
        var neutral = 0
        val runs = api.get("repos/$repo/commits/$sha/check-runs", mapOf("per_page" to "100"))
            .optJSONArray("check_runs")?.objects().orEmpty()
        runs.forEach { r ->
            total++
            val status = r.str("status").orEmpty()
            val conclusion = r.str("conclusion")
            when {
                status != "completed" -> pending++
                conclusion == "success" -> passed++
                conclusion in setOf("skipped", "neutral") -> neutral++
                conclusion == null -> pending++
                else -> failed++
            }
        }
        val combined = runCatching { api.get("repos/$repo/commits/$sha/status") }.getOrNull()
        if (combined != null) {
            total++
            when (combined.str("state")) {
                "success" -> passed++
                "pending" -> pending++
                "error", "failure" -> failed++
                else -> neutral++
            }
        }
        return CheckState(total, passed, failed, pending, neutral)
    }

    /** 合并（默认 squash）。[headSha] 为打开详情时看到的 head，漂移即被 GitHub 拒绝。 */
    suspend fun merge(repo: String, number: Int, headSha: String, method: String = "squash"): MergeOutcome {
        val r = api.send("PUT", "repos/$repo/pulls/$number/merge", JSONObject().put("sha", headSha).put("merge_method", method))
        val o = runCatching { JSONObject(r.text) }.getOrNull()
        val merged = o?.boolOr("merged") ?: (r.code == 200)
        return MergeOutcome(merged, o?.str("sha"), o?.str("message") ?: "HTTP ${r.code}")
    }

    data class MergeOutcome(val merged: Boolean, val sha: String?, val message: String)

    suspend fun closePull(repo: String, number: Int) {
        val r = api.send("PATCH", "repos/$repo/pulls/$number", JSONObject().put("state", "closed"))
        if (r.code !in 200..299) throw GitHubApiException(r.code, "关闭失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    suspend fun comment(repo: String, number: Int, body: String) {
        val r = api.send("POST", "repos/$repo/issues/$number/comments", JSONObject().put("body", body))
        if (r.code !in 200..299) throw GitHubApiException(r.code, "评论失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    /** 改状态 / 标签（null = 不改）。 */
    suspend fun updateIssue(repo: String, number: Int, state: String? = null, labels: List<String>? = null) {
        val body = JSONObject()
        if (state != null) body.put("state", state)
        if (labels != null) body.put("labels", JSONArray(labels))
        val r = api.send("PATCH", "repos/$repo/issues/$number", body)
        if (r.code !in 200..299) throw GitHubApiException(r.code, "更新失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    /** 单仓 Issue / PR 列表（issues API；[creator] 可选过滤）。 */
    suspend fun issuesOf(repo: String, state: String = "open", perPage: Int = 50): List<IssueItem> =
        api.getArray("repos/$repo/issues", mapOf("state" to state, "per_page" to perPage.toString(), "sort" to "updated"))
            .objects().map { IssueItem.from(repo, it) }

    suspend fun comments(repo: String, number: Int): List<Pair<String, String>> =
        api.getArray("repos/$repo/issues/$number/comments", mapOf("per_page" to "30"))
            .objects().map { c -> (c.optJSONObject("user")?.str("login") ?: "?") to c.str("body").orEmpty() }

    suspend fun labels(repo: String): List<String> =
        api.getArray("repos/$repo/labels", mapOf("per_page" to "100")).objects().mapNotNull { it.str("name") }

    /** 确保标签存在（已存在时 GitHub 回 422 —— 视为成功）。 */
    suspend fun ensureLabel(repo: String, name: String, color: String) {
        val r = api.send("POST", "repos/$repo/labels", JSONObject().put("name", name).put("color", color))
        if (r.code !in 200..299 && r.code != 422) throw GitHubApiException(r.code, "创建标签失败：HTTP ${r.code}")
    }
}
