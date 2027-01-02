package com.abyss.sovereign.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** 发布通道数据面：各仓 Release 列表（通道清单 version.json / channel-health 见 OrgRepository）。 */
class ReleaseRepository(private val api: GitHubClient) {

    suspend fun releases(repo: String, perPage: Int = 20): List<Release> =
        api.getArray("repos/$repo/releases", mapOf("per_page" to perPage.toString()))
            .objects().map { Release.from(repo, it) }

    /** 全组织最近发布的 Release（并发逐仓取最新几个，合并后按发布时间倒序）。 */
    suspend fun recentAcross(repos: List<String>, perRepo: Int = 3): List<Release> = coroutineScope {
        repos.map { repo ->
            async { runCatching { releases(repo, perRepo) }.getOrDefault(emptyList()) }
        }.awaitAll().flatten().sortedByDescending { it.publishedAt }
    }
}

/**
 * 用户反馈收件箱（abyss-tool/Abyss-Feedback）：Issue 结构见该仓 README
 * （`<!-- abyss-feedback:v1 -->` 标记 + 环境信息 + 诊断日志）。
 */
class FeedbackRepository(private val pulls: PullRepository) {

    suspend fun list(repo: String, state: String = "open"): List<IssueItem> = pulls.issuesOf(repo, state)

    suspend fun reply(repo: String, number: Int, text: String) = pulls.comment(repo, number, text)

    /** 关闭（可附一句说明）。 */
    suspend fun close(repo: String, number: Int, reason: String?) {
        if (!reason.isNullOrBlank()) pulls.comment(repo, number, reason)
        pulls.updateIssue(repo, number, state = "closed")
    }

    suspend fun reopen(repo: String, number: Int) = pulls.updateIssue(repo, number, state = "open")

    suspend fun setLabels(repo: String, number: Int, labels: List<String>) = pulls.updateIssue(repo, number, labels = labels)

    suspend fun ensureLabel(repo: String, name: String, color: String) = pulls.ensureLabel(repo, name, color)

    suspend fun comments(repo: String, number: Int) = pulls.comments(repo, number)
}
