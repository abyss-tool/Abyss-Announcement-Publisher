package com.abyss.sovereign.data

import org.json.JSONObject

/**
 * 模块注册表数据面（abyss-tool/Abyss-Modules，anurjs 官方注册表 anur-registry-v1）。
 *
 * 索引签名是跨仓路径：签名钥只在 Abyss-Tools 的 Actions secret 里，Abyss-Modules 没有这把钥。
 * [resignRegistry] 把这条手工链路收成一步：
 *   ① 触发 Abyss-Tools「Sign Anur Registry」（workflow_dispatch，输入 registry_ref）
 *   ② 轮询该次运行直到结束
 *   ③ 下载产物 `anur-registry-signature`，取出 `registry.json.minisig`
 *   ④ 与 Abyss-Modules main 上的现有签名比对；不同则以单个原子 commit 回写
 * 每一步的进展经 [onProgress] 回传给 UI；任何一步失败都停下并说明原因，不留下半成品。
 */
class ModulesRepository(private val api: GitHubClient, private val actions: ActionsRepository) {

    data class RegistrySummary(
        val registryVersion: String,
        val generatedAt: String,
        val modules: List<RegistryModule>,
        val officialCount: Int,
        val builtinCount: Int
    )

    suspend fun registry(repo: String, ref: String = "main"): RegistrySummary {
        val raw = api.readFile(repo, ref, "registry.json") ?: throw GitHubApiException(404, "$repo 上没有 registry.json")
        val o = JSONObject(raw)
        val modules = o.optJSONArray("modules")?.objects()?.map { RegistryModule.from(it) }.orEmpty()
        return RegistrySummary(
            registryVersion = o.str("registryVersion").orEmpty(),
            generatedAt = o.str("generatedAt").orEmpty(),
            modules = modules,
            officialCount = modules.count { it.official },
            builtinCount = modules.count { it.builtin }
        )
    }

    /** 注册表上的开放 PR / Issue（投稿机器人 submit-bot 开的 PR + 模块投稿 Issue）。 */
    suspend fun submissions(repo: String): List<IssueItem> =
        api.getArray("repos/$repo/issues", mapOf("state" to "open", "per_page" to "30", "sort" to "updated"))
            .objects().map { IssueItem.from(repo, it) }.sortedByDescending { it.updatedAt }

    /**
     * 一键重签并回写。返回回写 commit 的 html_url；签名未变化时返回 null（无需提交）。
     * @param registryRef 要签名的 Abyss-Modules ref（分支 / 标签 / 提交）
     */
    suspend fun resignRegistry(
        registryRef: String,
        toolsRepo: String = "abyss-tool/Abyss-Tools",
        modulesRepo: String = "abyss-tool/Abyss-Modules",
        onProgress: (String) -> Unit = {}
    ): String? {
        onProgress("触发「Sign Anur Registry」（registry_ref=$registryRef）")
        val before = System.currentTimeMillis()
        actions.dispatch(toolsRepo, SIGN_WORKFLOW, "main", mapOf("registry_ref" to registryRef))
        val run = actions.findDispatchedRun(toolsRepo, SIGN_WORKFLOW, before)
            ?: throw GitHubApiException(404, "未找到刚触发的签名运行 —— 请到 Abyss-Tools 的 Actions 页确认")
        onProgress("签名运行 #${run.id} 已入队，等待完成…")
        val result = actions.waitForCompletion(toolsRepo, run.id) { r -> onProgress("签名运行进行中：${r.status}") }
        val done = when (result) {
            is ActionsRepository.WorkflowResult.Done -> result.run
            is ActionsRepository.WorkflowResult.Timeout -> throw GitHubApiException(408, "签名运行超过等待时限（${result.run.status}）—— 稍后可在 Actions 页查看，产物保留 7 天")
        }
        if (done.conclusion != "success") throw GitHubApiException(500, "签名运行未成功（${done.conclusion ?: done.status}）—— 常见原因：Abyss-Tools 缺 RELEASE_SIGNING_KEY，或 registry_ref 不存在")
        onProgress("下载签名产物…")
        val artifact = actions.artifacts(toolsRepo, done.id).firstOrNull { it.name == SIGN_ARTIFACT && !it.expired }
            ?: throw GitHubApiException(404, "运行没有产物 $SIGN_ARTIFACT（或已过期）")
        val sig = actions.artifactEntry(toolsRepo, artifact, ".minisig")
            ?: throw GitHubApiException(404, "产物里没有 registry.json.minisig")
        val current = runCatching { api.readFile(modulesRepo, "main", SIGNATURE_PATH) }.getOrNull()
        if (current != null && current.toByteArray(Charsets.UTF_8).contentEquals(sig)) {
            onProgress("签名与 main 上的一致，无需回写")
            return null
        }
        onProgress("回写 $SIGNATURE_PATH 到 $modulesRepo main…")
        val commit = api.commitFiles(
            repo = modulesRepo,
            branch = "main",
            message = "chore(registry): 重签索引（registry_ref=$registryRef，经 Abyss Sovereign）",
            files = listOf(FileUpload(SIGNATURE_PATH, sig))
        )
        onProgress("已回写：${commit.htmlUrl}")
        return commit.htmlUrl
    }

    companion object {
        const val SIGN_WORKFLOW = "anur-registry-sign.yml"
        const val SIGN_ARTIFACT = "anur-registry-signature"
        const val SIGNATURE_PATH = "registry.json.minisig"
    }
}
