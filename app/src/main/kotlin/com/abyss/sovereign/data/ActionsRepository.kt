package com.abyss.sovereign.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import org.json.JSONObject

/** 工作流元数据：REST 列表项 + 是否可手动触发 + 动态输入表单。 */
data class WorkflowMeta(val workflow: Workflow, val dispatchable: Boolean, val inputs: List<DispatchInput>)

/**
 * Actions 数据面：运行列表 / 作业与步骤 / 触发 / 取消 / 重跑 / 日志尾部 / 产物。
 *
 * 变更语义：dispatch / cancel / rerun 各只发一次；失败把 GitHub 的 message 原样带回。
 */
class ActionsRepository(private val api: GitHubClient) {

    /** 仓库的工作流列表；并发读取每个工作流文件，判定 dispatch 能力并解析输入。 */
    suspend fun workflows(repo: String): List<WorkflowMeta> = coroutineScope {
        val list = api.get("repos/$repo/actions/workflows", mapOf("per_page" to "100"))
            .optJSONArray("workflows")?.objects()?.map { o ->
                Workflow(repo, o.longOr("id"), o.str("name").orEmpty(), o.str("path").orEmpty(), o.str("state").orEmpty())
            }.orEmpty()
        list.map { wf ->
            async {
                val yaml = runCatching { api.readFile(repo, "main", wf.path) }.getOrNull()
                val dispatchable = yaml != null && WorkflowInputs.isDispatchable(yaml)
                WorkflowMeta(wf, dispatchable, if (dispatchable) WorkflowInputs.parse(yaml!!) else emptyList())
            }
        }.awaitAll()
    }

    /** 手动触发工作流（ref + 输入）。空值的可选项不发送；boolean 以 "true"/"false" 传。 */
    suspend fun dispatch(repo: String, workflow: String, ref: String, inputs: Map<String, String>) {
        val body = JSONObject().put("ref", ref)
        val sent = JSONObject()
        inputs.forEach { (k, v) -> if (v.isNotBlank()) sent.put(k, v) }
        body.put("inputs", sent)
        val r = api.send("POST", "repos/$repo/actions/workflows/$workflow/dispatches", body)
        if (r.code !in 200..299) throw GitHubApiException(r.code, "触发失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    suspend fun run(repo: String, runId: Long): WorkflowRun =
        WorkflowRun.from(repo, api.get("repos/$repo/actions/runs/$runId"))

    /** 某次运行（默认最新一次尝试）的作业与步骤。 */
    suspend fun jobs(repo: String, runId: Long): List<Job> =
        api.get("repos/$repo/actions/runs/$runId/jobs", mapOf("per_page" to "100"))
            .optJSONArray("jobs")?.objects()?.map { Job.from(it) }.orEmpty()

    suspend fun cancel(repo: String, runId: Long) {
        val r = api.send("POST", "repos/$repo/actions/runs/$runId/cancel")
        if (r.code !in 200..299) throw GitHubApiException(r.code, "取消失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    /** 重跑：[failedOnly] = 只重跑失败作业。 */
    suspend fun rerun(repo: String, runId: Long, failedOnly: Boolean) {
        val path = if (failedOnly) "repos/$repo/actions/runs/$runId/rerun-failed-jobs" else "repos/$repo/actions/runs/$runId/rerun"
        val r = api.send("POST", path)
        if (r.code !in 200..299) throw GitHubApiException(r.code, "重跑失败：HTTP ${r.code} ${r.text.take(200)}")
    }

    /** 作业日志尾部（去掉时间戳前缀），用于「失败原因」就地查看。 */
    suspend fun jobLogTail(repo: String, jobId: Long, maxLines: Int = 160): String {
        val bytes = api.download("https://api.github.com/repos/$repo/actions/jobs/$jobId/logs", accept = "application/vnd.github.raw")
        val text = bytes.toString(Charsets.UTF_8)
        val cleaned = text.lineSequence()
            .map { line -> LOG_PREFIX.replace(line, "") }
            .filter { it.isNotBlank() }
            .toList()
        val tail = if (cleaned.size > maxLines) cleaned.takeLast(maxLines) else cleaned
        val header = if (cleaned.size > maxLines) "…（已省略前 ${cleaned.size - maxLines} 行）\n" else ""
        return header + tail.joinToString("\n")
    }

    /** 运行挂载的构建产物。 */
    suspend fun artifacts(repo: String, runId: Long): List<Artifact> =
        api.get("repos/$repo/actions/runs/$runId/artifacts", mapOf("per_page" to "100"))
            .optJSONArray("artifacts")?.objects()?.map { parseArtifact(it) }.orEmpty()

    /** 下载产物 zip 并取出匹配 [suffix] 的条目（如 `registry.json.minisig`）。 */
    suspend fun artifactEntry(repo: String, artifact: Artifact, suffix: String): ByteArray? {
        val zip = api.download(artifact.archiveUrl)
        return extractZipEntry(zip, suffix)
    }

    /**
     * 轮询直到运行结束（供「触发 → 等产物 → 回写」这类引导流程使用）。
     * 超时返回最后一次看到的运行（调用方按 status 自行判断）；协程取消即停止轮询。
     */
    suspend fun waitForCompletion(repo: String, runId: Long, pollMs: Long = 15_000, maxPolls: Int = 40, onTick: (WorkflowRun) -> Unit = {}): WorkflowResult {
        repeat(maxPolls) {
            val r = run(repo, runId)
            onTick(r)
            if (!r.active) return WorkflowResult.Done(r)
            delay(pollMs)
        }
        val last = run(repo, runId)
        return WorkflowResult.Timeout(last)
    }

    /** 等待结果：结束 / 超时（带最后一次快照）。 */
    sealed interface WorkflowResult {
        data class Done(val run: WorkflowRun) : WorkflowResult
        data class Timeout(val run: WorkflowRun) : WorkflowResult
    }

    /** 在指定工作流里找到「[notBefore] 之后、由当前令牌身份触发」的那次运行（dispatch 回执）。 */
    suspend fun findDispatchedRun(repo: String, workflowFile: String, notBefore: Long): WorkflowRun? {
        repeat(6) { attempt ->
            val list = api.get("repos/$repo/actions/workflows/$workflowFile/runs", mapOf("per_page" to "10", "event" to "workflow_dispatch"))
                .optJSONArray("workflow_runs")?.objects()?.map { WorkflowRun.from(repo, it) }.orEmpty()
            val hit = list.firstOrNull { (parseIso(it.createdAt) ?: 0L) >= notBefore - 10_000 }
            if (hit != null) return hit
            delay(3_000L + attempt * 2_000L)
        }
        return null
    }

    companion object {
        /** Actions 日志行前缀：2027-01-02T13:09:24.1234567Z  */
        private val LOG_PREFIX = Regex("^\\d{4}-\\d{2}-\\d{2}T[\\d:.]+Z\\s?")

        /** 从 zip 字节里取第一个以 [suffix] 结尾的条目。 */
        fun extractZipEntry(zip: ByteArray, suffix: String): ByteArray? = runCatching {
            java.util.zip.ZipInputStream(zip.inputStream()).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name.endsWith(suffix)) {
                        return@use zis.readBytes()
                    }
                    entry = zis.nextEntry
                }
                null
            }
        }.getOrNull()
    }
}
