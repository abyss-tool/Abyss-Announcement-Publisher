package com.abyss.sovereign.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONObject

/**
 * 发布通道与补丁管理（深渊工具）：patches.json 差分腿、通道健康、补发差分、交付模式。
 * 这些动作全部是 Abyss-Tools 上的 workflow_dispatch，经 UI 确认后只发一次。
 */
class ChannelRepository(private val api: GitHubClient, private val actions: ActionsRepository) {

    /** patches.json 里的一条差分腿。 */
    data class PatchLeg(val fromTag: String, val toTag: String, val sizeBytes: Long, val direct: Boolean)

    data class PatchIndex(val latestTag: String, val legs: Int, val aggregates: List<PatchLeg>) {
        /** 可一步直达最新版的来源版本数。 */
        val directCount: Int get() = aggregates.count { it.direct }
    }

    /** 通道健康（channel-health.json）。 */
    data class Health(val verdict: String, val latestTag: String, val delivery: String, val skipReason: String?, val legs: Int, val windowReachable: Int)

    suspend fun patchIndex(releaseRepo: String): PatchIndex? = runCatching {
        val o = JSONObject(api.readFile(releaseRepo, "main", "patches.json") ?: return null)
        val latest = o.str("latestTag").orEmpty()
        val legs = o.optJSONArray("aggregates")?.objects()?.map { a ->
            val to = a.str("toTag").orEmpty()
            // 直达腿 = 终点就是通道现值最新版
            PatchLeg(a.str("fromTag").orEmpty(), to, a.longOr("sizeBytes"), direct = to == latest)
        }.orEmpty()
        PatchIndex(latest, o.intOr("legs", legs.size), legs)
    }.getOrNull()

    suspend fun health(releaseRepo: String): Health? = runCatching {
        val o = JSONObject(api.readFile(releaseRepo, "main", "channel-health.json") ?: return null)
        val d = o.optJSONObject("delivery")
        val delivery = listOfNotNull(if (d?.boolOr("patch") == true) "patch" else null, if (d?.boolOr("full") == true) "full" else null).joinToString(" + ").ifBlank { "—" }
        val window = o.optJSONObject("windowReachability")?.length() ?: 0
        Health(
            verdict = o.str("verdict").orEmpty(),
            latestTag = o.str("latestTag").orEmpty(),
            delivery = delivery,
            skipReason = o.str("skipReason"),
            legs = o.intOr("legs"),
            windowReachable = window
        )
    }.getOrNull()

    /** 补发差分（对通道现值最新版重建差分腿；[tag] 留空 = 通道现值）。 */
    suspend fun deltaRepair(toolsRepo: String, tag: String) =
        actions.dispatch(toolsRepo, "delta_repair.yml", "main", mapOf("tag" to tag))

    /** 手动交付（交付方式 auto / patch / full）。 */
    suspend fun autoRelease(toolsRepo: String, deliveryMode: String) =
        actions.dispatch(toolsRepo, "auto-release.yml", "main", mapOf("delivery_mode" to deliveryMode))

    /** 手动发布（更新要点分号分隔；通道；交付方式）。 */
    suspend fun release(toolsRepo: String, notes: String, channel: String, deliveryMode: String) =
        actions.dispatch(toolsRepo, "release.yml", "main", mapOf("notes" to notes, "channel" to channel, "delivery_mode" to deliveryMode))
}

/** 权限体检：用只读调用探测令牌在组织里实际能做什么，结果逐项打勾 / 打叉。 */
class DiagnosticsRepository(private val api: GitHubClient) {

    data class Check(val name: String, val ok: Boolean, val detail: String)

    suspend fun run(org: String, toolsRepo: String, releaseRepo: String): List<Check> = coroutineScope {
        listOf(
            async { check("身份与配额") { val id = api.identity(); "@${id.login} · 配额 ${id.rateRemaining}/${id.rateLimit}" } },
            async { check("组织仓库清单") { "${api.getArray("orgs/$org/repos", mapOf("per_page" to "1", "type" to "all")).length()} 个可读（首页）" } },
            async { check("组织成员（admin:org / Members）") { "${api.orgMembers(org).size} 名成员" } },
            async { check("组织 Secrets 名单") { api.orgSecretNames(org).joinToString("、").ifBlank { "（无）" } } },
            async { check("Abyss-Tools 仓库 Secrets 名单") { api.repoSecretNames(toolsRepo).joinToString("、").ifBlank { "（无）" } } },
            async { check("Actions 运行读取") { "最近 ${api.get("repos/$toolsRepo/actions/runs", mapOf("per_page" to "1")).intOr("total_count")} 次" } },
            async { check("工作流文件读取（dispatch 前置）") { "${api.get("repos/$toolsRepo/actions/workflows").optJSONArray("workflows")?.length() ?: 0} 个工作流" } },
            async { check("发布仓清单读取") { JSONObject(api.readFile(releaseRepo, "main", "version.json") ?: "").str("versionName")?.let { "线上 v$it" } ?: "无" } },
            async { check("开放 PR 搜索") { "${api.get("search/issues", mapOf("q" to "org:$org is:pr is:open", "per_page" to "1")).intOr("total_count")} 个" } }
        ).awaitAll()
    }

    private suspend fun check(name: String, block: suspend () -> String): Check =
        runCatching { Check(name, true, block()) }.getOrElse { Check(name, false, it.message ?: "失败") }
}
