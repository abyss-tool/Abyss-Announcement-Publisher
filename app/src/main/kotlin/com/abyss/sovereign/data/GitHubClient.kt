package com.abyss.sovereign.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** GitHub REST 调用失败（已翻译为可操作的中文提示）。 */
class GitHubApiException(val code: Int, message: String) : IOException(message)

/** 一次 REST 响应：状态码 + 原始文本（按需解析为 JSONObject / JSONArray）。 */
data class ApiResponse(val code: Int, val text: String) {
    fun json(): JSONObject = JSONObject(text)
    fun array(): JSONArray = JSONArray(text)
    val isEmpty: Boolean get() = text.isBlank()
}

/** 令牌身份（/user + 响应头里的 scope / 配额）。 */
data class Identity(
    val login: String,
    val name: String,
    val avatarUrl: String,
    val htmlUrl: String,
    val scopes: List<String>,
    val rateLimit: Int,
    val rateRemaining: Int
)

/** 多文件原子提交单元：仓库相对路径 + 原始字节。 */
data class FileUpload(val path: String, val bytes: ByteArray)

/** 原子提交结果。 */
data class CommitResult(val sha: String, val htmlUrl: String)

/**
 * GitHub REST 客户端 —— Abyss Sovereign 的全部网络出口。
 *
 * 设计约束：
 * - **令牌只来自 [SovereignPrefs]（Keystore 加密）**，构造时注入，仅存内存；
 *   绝不进日志、绝不进任何提交内容；
 * - **共享 OkHttp**（连接池 / HTTP2 多路复用 —— 组织级聚合要并发打几十个请求）；
 * - **错误面翻译**：401 / 403 / 404 / 422 / 429 映射为可操作的中文提示
 *   （令牌过期 / 权限不足或配额用尽 / 仓库未授权 / 参数被拒），其余透传 message；
 * - **可取消**：协程取消同步 cancel 底层调用；网络失败折叠为 Result.failure；
 * - **变更只发一次**：所有写操作（dispatch / merge / comment / commit）没有自动重试，
 *   只有 Git Data 提交在「并发推进分支」这一种可证明安全的情形下整体重来一次。
 */
class GitHubClient(val token: String) {

    // ── 通用出口 ───────────────────────────────────────────────────────

    /** GET → JSONObject；404 抛 [GitHubApiException]（需要「不存在 = null」语义用 [getOpt]）。 */
    suspend fun get(path: String, params: Map<String, String?> = emptyMap()): JSONObject =
        response(path, params).json()

    /** GET → JSONObject 或 null（404）。 */
    suspend fun getOpt(path: String, params: Map<String, String?> = emptyMap()): JSONObject? {
        val r = rawWithHeaders("GET", path, params, null)
        if (r.code == 404) return null
        if (r.code !in 200..299) throw GitHubApiException(r.code, errorMessage(r.code, r.text, r.headers))
        return JSONObject(r.text)
    }

    /** GET → JSONArray。 */
    suspend fun getArray(path: String, params: Map<String, String?> = emptyMap()): JSONArray =
        response(path, params).array()

    /** GET → 原始文本（如纯文本清单）。 */
    suspend fun getText(path: String, params: Map<String, String?> = emptyMap()): String =
        response(path, params).text

    private suspend fun response(path: String, params: Map<String, String?>): ApiResponse {
        val (code, text) = raw("GET", path, params, null)
        return ApiResponse(code, text)
    }

    /**
     * 写操作出口（POST / PUT / PATCH / DELETE）。**不做任何自动重试** —— 调用方拿到
     * 异常后自行决定。204 / 202 空体正常返回（text 为空）。
     */
    suspend fun send(method: String, path: String, body: JSONObject? = null): ApiResponse {
        val (code, text) = raw(method, path, emptyMap(), body)
        return ApiResponse(code, text)
    }

    /**
     * 下载二进制（日志 / 构建产物）：带令牌发起，302 到签名 URL 后由 OkHttp 跨主机
     * 重定向并自动剥离 Authorization 头。
     */
    suspend fun download(url: String, accept: String = "application/vnd.github+json"): ByteArray =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .headers(commonHeaders().newBuilder().add("Accept", accept).build())
                .get()
                .build()
            client.await(request).use { resp ->
                if (!resp.isSuccessful) throw GitHubApiException(resp.code, errorMessage(resp.code, resp.body?.string().orEmpty(), resp.headers))
                resp.body?.bytes() ?: ByteArray(0)
            }
        }

    // ── 身份 ───────────────────────────────────────────────────────────

    /** 当前令牌身份 + scope + 配额（classic 令牌的 scope 来自 X-Oauth-Scopes 响应头）。 */
    suspend fun identity(): Identity {
        val (code, text, headers) = rawWithHeaders("GET", "user", emptyMap(), null)
        if (code != 200) throw GitHubApiException(code, errorMessage(code, text, headers))
        val o = JSONObject(text)
        val scopes = headers["X-Oauth-Scopes"]
            ?.split(',')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return Identity(
            login = o.optString("login"),
            name = o.optString("name").ifBlank { o.optString("login") },
            avatarUrl = o.optString("avatar_url"),
            htmlUrl = o.optString("html_url"),
            scopes = scopes,
            rateLimit = headers["X-RateLimit-Limit"]?.toIntOrNull() ?: 0,
            rateRemaining = headers["X-RateLimit-Remaining"]?.toIntOrNull() ?: 0
        )
    }

    /** 读取仓库文件字节（任意大小）：contents API 不回 >1MB 的内容 → 回退 blob API。404 → null。 */
    suspend fun readFileBytes(repo: String, ref: String, path: String): ByteArray? {
        val meta = getOpt("repos/$repo/contents/$path", mapOf("ref" to ref)) ?: return null
        val inline = meta.optString("content").replace("\n", "")
        if (inline.isNotBlank()) return Base64.getDecoder().decode(inline)
        val sha = meta.optString("sha")
        if (sha.isBlank()) return null
        val b64 = get("repos/$repo/git/blobs/$sha").optString("content").replace("\n", "")
        if (b64.isBlank()) return null
        return Base64.getDecoder().decode(b64)
    }

    /** 读取仓库文本文件（清单 / 注册表 / 工作流 YAML）。 */
    suspend fun readFile(repo: String, ref: String, path: String): String? =
        readFileBytes(repo, ref, path)?.toString(Charsets.UTF_8)

    // ── Git Data API：原子提交 ────────────────────────────────────────

    /**
     * 多文件原子提交（blobs → tree → commit → ref）：全部文件进**同一个 commit**，
     * 不出现「传了一半」的中间态，也只触发一次下游流水线。
     *
     * 竞态语义：提交期间分支被并发推进 → PATCH ref 返回 422（non-fast-forward）→
     * 等待 600ms 后拉新 head **整体重来一次**（先创建的 blob 无副作用），仍失败才报错。
     * 这是本客户端唯一的重试，且只针对可证明安全的那一种失败。
     *
     * @param deletions 需要在本次提交中删除的路径（基于 base_tree 以 sha=null 标记）
     * @param expectedHead 调用方读取数据时所基于的 head 提交。给了就必须一致 —— 不一致直接抛 422
     *   （**不**内部重试：调用方的数据已过期，必须重读重算），杜绝「读旧索引 → 基于新树写入」的丢更新。
     */
    suspend fun commitFiles(
        repo: String,
        branch: String,
        message: String,
        files: List<FileUpload>,
        deletions: List<String> = emptyList(),
        expectedHead: String? = null
    ): CommitResult {
        if (expectedHead != null) {
            return pushFiles(repo, branch, message, files, deletions, expectedHead)
        }
        var race: GitHubApiException? = null
        repeat(2) { attempt ->
            if (attempt == 1) kotlinx.coroutines.delay(600)
            try {
                return pushFiles(repo, branch, message, files, deletions, null)
            } catch (e: GitHubApiException) {
                if (e.code == 422 && e.message?.contains("fast", ignoreCase = true) == true) race = e else throw e
            }
        }
        throw race ?: GitHubApiException(422, "提交失败（分支被并发推进，请重试）")
    }

    /** 当前分支 head 提交 sha。 */
    suspend fun headOf(repo: String, branch: String): String {
        val ref = get("repos/$repo/git/ref/heads/$branch")
        return ref.optJSONObject("object")?.optString("sha")?.takeIf { it.isNotBlank() }
            ?: throw GitHubApiException(404, "分支 $branch 不存在或无读取权限")
    }

    /** 单次完整 Git Data 提交。 */
    private suspend fun pushFiles(
        repo: String,
        branch: String,
        message: String,
        files: List<FileUpload>,
        deletions: List<String>,
        expectedHead: String?
    ): CommitResult {
        val headSha = headOf(repo, branch)
        if (expectedHead != null && headSha != expectedHead) {
            throw GitHubApiException(422, "分支已被并发推进（non-fast-forward），需要基于最新内容重算")
        }
        val baseTree = get("repos/$repo/git/commits/$headSha").optJSONObject("tree")?.optString("sha")
        val tree = JSONArray()
        files.forEach { f ->
            val blobBody = JSONObject().put("content", Base64.getEncoder().encodeToString(f.bytes)).put("encoding", "base64")
            val blobSha = send("POST", "repos/$repo/git/blobs", blobBody).json().getString("sha")
            tree.put(JSONObject().put("path", f.path).put("mode", "100644").put("type", "blob").put("sha", blobSha))
        }
        deletions.forEach { p ->
            tree.put(JSONObject().put("path", p).put("mode", "100644").put("type", "blob").put("sha", JSONObject.NULL))
        }
        val treeBody = if (baseTree != null) JSONObject().put("base_tree", baseTree).put("tree", tree) else JSONObject().put("tree", tree)
        val treeSha = send("POST", "repos/$repo/git/trees", treeBody).json().getString("sha")
        val commitBody = JSONObject().put("message", message).put("tree", treeSha).put("parents", JSONArray().put(headSha))
        val commitSha = send("POST", "repos/$repo/git/commits", commitBody).json().getString("sha")
        val moved = send("PATCH", "repos/$repo/git/refs/heads/$branch", JSONObject().put("sha", commitSha).put("force", false))
            .json().optJSONObject("object")?.optString("sha")
        if (moved != commitSha) throw GitHubApiException(422, "分支引用未指向新提交（$moved）—— 可能发生并发推进")
        return CommitResult(commitSha, "https://github.com/$repo/commit/$commitSha")
    }

    /** 在 head 提交的树里找某个路径的 blob sha（不存在 → null）。 */
    suspend fun blobShaAt(repo: String, branch: String, path: String): String? {
        val head = get("repos/$repo/git/ref/heads/$branch").optJSONObject("object")?.optString("sha") ?: return null
        val treeSha = get("repos/$repo/git/commits/$head").optJSONObject("tree")?.optString("sha") ?: return null
        return findInTree(repo, treeSha, path)
    }

    private suspend fun findInTree(repo: String, treeSha: String, path: String): String? {
        val parts = path.split('/')
        var current = treeSha
        for (i in parts.indices) {
            val tree = get("repos/$repo/git/trees/$current")
            val entry = tree.optJSONArray("tree")?.let { arr -> (0 until arr.length()).map(arr::getJSONObject).firstOrNull { it.optString("path") == parts[i] } }
                ?: return null
            if (i == parts.lastIndex) return if (entry.optString("type") == "blob") entry.optString("sha") else null
            if (entry.optString("type") != "tree") return null
            current = entry.optString("sha")
        }
        return null
    }

    // ── 仓库文件 / 分支 / PR / Issue / Release ──────────────────────────

    /** 列目录（或取单文件元数据）；[path] 为空字符串 = 仓库根。404 → 空列表。
     *  contents API 对目录返回数组、对文件返回对象 —— 用 JSONTokener 兼容两者。 */
    suspend fun listDir(repo: String, ref: String, path: String): List<RepoEntry> {
        val clean = path.trim('/')
        val r = rawWithHeaders("GET", "repos/$repo/contents/$clean", mapOf("ref" to ref), null)
        if (r.code == 404) return emptyList()
        if (r.code !in 200..299) throw GitHubApiException(r.code, errorMessage(r.code, r.text, r.headers))
        return when (val v = JSONTokener(r.text).nextValue()) {
            is JSONArray -> v.objects().map { RepoEntry.from(it) }
            is JSONObject -> listOf(RepoEntry.from(v))
            else -> emptyList()
        }
    }

    /** 新建分支（从 [fromRef] 指向的提交）。已存在 → 422 原样抛出。 */
    suspend fun createBranch(repo: String, fromRef: String, newBranch: String): String {
        val head = headOf(repo, fromRef)
        send("POST", "repos/$repo/git/refs", JSONObject().put("ref", "refs/heads/$newBranch").put("sha", head))
        return newBranch
    }

    /** 开 PR，返回 html_url。 */
    suspend fun createPull(repo: String, title: String, head: String, base: String, body: String): String =
        send("POST", "repos/$repo/pulls", JSONObject().put("title", title).put("head", head).put("base", base).put("body", body))
            .json().optString("html_url")

    /** 新建 Issue，返回 html_url。 */
    suspend fun createIssue(repo: String, title: String, body: String, labels: List<String> = emptyList()): String {
        val b = JSONObject().put("title", title).put("body", body)
        if (labels.isNotEmpty()) b.put("labels", JSONArray(labels))
        return send("POST", "repos/$repo/issues", b).json().optString("html_url")
    }

    /** 编辑 Release 的标题 / 说明。 */
    suspend fun editRelease(repo: String, releaseId: Long, name: String?, body: String?) {
        val b = JSONObject()
        if (name != null) b.put("name", name)
        if (body != null) b.put("body", body)
        send("PATCH", "repos/$repo/releases/$releaseId", b)
    }

    /** 组织成员（需要 admin:org 或 Members 读权限）。 */
    suspend fun orgMembers(org: String): List<String> =
        getArray("orgs/$org/members", mapOf("per_page" to "100")).objects().mapNotNull { it.str("login") }

    /** 组织级 Actions Secrets 名单（只有名字）。 */
    suspend fun orgSecretNames(org: String): List<String> =
        get("orgs/$org/actions/secrets", mapOf("per_page" to "100")).optJSONArray("secrets")?.strings().orEmpty()

    /** 仓库级 Actions Secrets 名单（只有名字）。 */
    suspend fun repoSecretNames(repo: String): List<String> =
        get("repos/$repo/actions/secrets", mapOf("per_page" to "100")).optJSONArray("secrets")?.objects()?.mapNotNull { it.str("name") }.orEmpty()

    /** 用户所属组织。 */
    suspend fun myOrgs(): List<String> =
        getArray("user/orgs", mapOf("per_page" to "100")).objects().mapNotNull { it.str("login") }

    // ── 内部 ───────────────────────────────────────────────────────────

    private data class Raw(val code: Int, val text: String, val headers: Headers)

    private suspend fun raw(method: String, path: String, params: Map<String, String?>, body: JSONObject?): Pair<Int, String> {
        val r = rawWithHeaders(method, path, params, body)
        if (r.code !in 200..299) throw GitHubApiException(r.code, errorMessage(r.code, r.text, r.headers))
        return r.code to r.text
    }

    private suspend fun rawWithHeaders(method: String, path: String, params: Map<String, String?>, body: JSONObject?): Raw =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(apiUrl(path, params)).headers(commonHeaders())
            val request = when {
                body != null -> builder.method(method, body.toString().toRequestBody(jsonType)).build()
                method == "GET" -> builder.get().build()
                else -> builder.method(method, null).build()
            }
            client.await(request).use { resp -> Raw(resp.code, resp.body?.string().orEmpty(), resp.headers) }
        }

    private fun apiUrl(path: String, params: Map<String, String?>): HttpUrl {
        val b = "https://api.github.com/".toHttpUrl().newBuilder().addPathSegments(path.trimStart('/'))
        params.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build()
    }

    private fun commonHeaders() = Headers.Builder()
        .add("Authorization", "Bearer $token")
        .add("Accept", "application/vnd.github+json")
        .add("X-GitHub-Api-Version", "2022-11-28")
        .add("User-Agent", "Abyss-Sovereign")
        .build()

    /** HTTP 状态 → 可操作中文提示。 */
    private fun errorMessage(code: Int, body: String, headers: Headers): String {
        val api = runCatching { JSONObject(body).optString("message") }.getOrNull().orEmpty()
        val doc = runCatching { JSONObject(body).optString("documentation_url") }.getOrNull().orEmpty()
        val suffix = buildString {
            if (api.isNotBlank()) append(" —— ").append(api)
            if (doc.isNotBlank() && code == 403) append("（").append(doc).append("）")
        }
        val remaining = headers["X-RateLimit-Remaining"]?.toIntOrNull()
        val resetIn = headers["X-RateLimit-Reset"]?.toLongOrNull()?.let { (it - System.currentTimeMillis() / 1000).coerceAtLeast(0) }
        return when (code) {
            401 -> "令牌无效或已过期（classic 以 ghp_ 开头 / fine-grained 以 github_pat_ 开头，注意别混入空格）$suffix"
            403 -> if (remaining == 0) {
                "API 配额已用尽，约 ${resetIn?.div(60) ?: "?"} 分钟后恢复"
            } else {
                "权限不足：令牌缺少该操作所需的 scope，或组织 / 仓库未授权此令牌$suffix"
            }
            404 -> "仓库 / 资源不存在，或令牌无权访问$suffix"
            409 -> "操作冲突（如 PR 已合并 / 已有关闭中的状态）$suffix"
            422 -> "请求被拒绝（分支受保护 / 参数校验失败 / 并发推进）$suffix"
            429 -> "请求过于频繁，稍后再试$suffix"
            else -> "HTTP $code$suffix"
        }
    }

    private suspend fun OkHttpClient.await(request: Request): Response =
        suspendCancellableCoroutine { cont ->
            val call = newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onResponse(call: Call, response: Response) {
                    cont.resume(response)
                }

                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }
            })
        }

    companion object {
        /** 组织登录名（SovereignPrefs 可覆盖；组织控制台的所有聚合默认围绕它）。 */
        const val DEFAULT_ORG = "abyss-tool"

        /** 进程级共享客户端（连接池 / 线程池复用，令牌变更不影响）。 */
        private val client: OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        private val jsonType = "application/json; charset=utf-8".toMediaType()

        /** 仓库全名校验（避免把令牌发往拼错的地址）。 */
        private val REPO_RE = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

        fun requireValidRepo(repo: String) {
            require(REPO_RE.matches(repo.trim())) { "仓库格式应为 owner/repo" }
        }
    }
}
