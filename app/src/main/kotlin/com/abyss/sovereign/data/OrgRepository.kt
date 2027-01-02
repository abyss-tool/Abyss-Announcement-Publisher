package com.abyss.sovereign.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * 组织总览数据面：身份、仓库清单、开放 PR / Issue 计数、发布通道清单。
 * 聚合尽量走 Search API（一次调用覆盖全组织），把配额留给运维页。
 */
class OrgRepository(private val api: GitHubClient, private val org: String) {

    suspend fun identity(): Identity = api.identity()

    /** 组织全部仓库（含私有 / 已归档），按最近推送倒序。 */
    suspend fun repos(): List<OrgRepo> {
        val all = ArrayList<OrgRepo>()
        var page = 1
        while (true) {
            val chunk = api.getArray("orgs/$org/repos", mapOf("per_page" to "100", "type" to "all", "page" to page.toString(), "sort" to "pushed")).objects().map { OrgRepo.from(it) }
            all += chunk
            if (chunk.size < 100) break
            page++
            if (page > 5) break
        }
        return all
    }

    /** 全组织开放 PR / Issue 数（Search API 各一次）。 */
    suspend fun openCounts(): Pair<Int, Int> = coroutineScope {
        val prs = async { count("is:pr is:open") }
        val issues = async { count("is:issue is:open") }
        prs.await() to issues.await()
    }

    private suspend fun count(query: String): Int = runCatching {
        api.get("search/issues", mapOf("q" to "org:$org $query", "per_page" to "1")).intOr("total_count")
    }.getOrDefault(0)

    /** 发布通道当前版本（Abyss-Tools-Release/version.json）；不可用 → null。 */
    suspend fun channelVersion(releaseRepo: String): ChannelVersion? = runCatching {
        api.readFile(releaseRepo, "main", "version.json")?.let { ChannelVersion.from(JSONObject(it)) }
    }.getOrNull()

    /** 通道健康裁决（channel-health.json）；不可用 → null。 */
    suspend fun channelHealth(releaseRepo: String): ChannelHealth? = runCatching {
        api.readFile(releaseRepo, "main", "channel-health.json")?.let { parseChannelHealth(JSONObject(it)) }
    }.getOrNull()

    /** 最近 24 小时内失败的运行数（按仓库并发取最近 10 条运行后汇总）。 */
    suspend fun recentFailures(repos: List<OrgRepo>): Int = runsAcross(api, repos.filter { !it.archived }.map { it.fullName }, 10)
        .count { it.failed && isWithin(it.updatedAt, 24 * 60 * 60 * 1000L) }
}

/** 全组织最近运行汇总（并发逐仓拉取，合并后按创建时间倒序）。 */
suspend fun runsAcross(api: GitHubClient, repos: List<String>, perRepo: Int): List<WorkflowRun> = coroutineScope {
    repos.map { repo ->
        async {
            runCatching {
                api.get("repos/$repo/actions/runs", mapOf("per_page" to perRepo.toString()))
                    .optJSONArray("workflow_runs")?.objects()?.map { WorkflowRun.from(repo, it) }
            }.getOrNull()
        }
    }.awaitAll().filterNotNull().flatten().sortedByDescending { it.createdAt }
}

/** ISO 时间戳是否在 [windowMs] 内。 */
fun isWithin(iso: String, windowMs: Long): Boolean {
    val t = parseIso(iso) ?: return false
    return System.currentTimeMillis() - t < windowMs
}

/** 解析 GitHub 的 ISO-8601 时间（2027-01-02T13:09:24Z）为 epoch 毫秒；失败 → null。 */
fun parseIso(iso: String): Long? = runCatching {
    java.time.Instant.parse(iso).toEpochMilli()
}.getOrNull()

/** 相对时间（中文）：刚刚 / N 分钟前 / N 小时前 / N 天前 / 日期。 */
fun relativeTime(iso: String): String {
    val t = parseIso(iso) ?: return iso.take(10)
    val diff = System.currentTimeMillis() - t
    val minute = 60_000L
    val hour = 60 * minute
    val day = 24 * hour
    return when {
        diff < minute -> "刚刚"
        diff < hour -> "${diff / minute} 分钟前"
        diff < day -> "${diff / hour} 小时前"
        diff < 30 * day -> "${diff / day} 天前"
        else -> iso.take(10)
    }
}
