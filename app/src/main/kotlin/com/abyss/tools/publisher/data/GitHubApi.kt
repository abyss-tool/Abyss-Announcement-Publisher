package com.abyss.tools.publisher.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** GitHub REST 最小封装（Git Data API：blob → tree → commit → ref，单次原子提交）。 */
class GitHubApi(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .writeTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build(),
) {

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    /** 仓库名校验（避免把令牌发往拼错的地址）。 */
    fun requireValidRepo(repo: String) {
        require(Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$").matches(repo.trim())) { "仓库格式应为 owner/repo" }
    }

    /**
     * 在**指定提交的树**里读取 index.json（#1）：contents API 对 >1MB 文件不返回 content，会误判为
     * 「首次发布」而清空历史；树 + blob API 读取既无 1MB 限制，又保证索引与基树来自同一提交。
     * 返回 null = 该提交尚无 index.json（真正的首次发布）。
     */
    fun getIndexAtTree(repo: String, token: String, treeSha: String): String? {
        val tree = JSONObject(exec(token, "GET", "https://api.github.com/repos/$repo/git/trees/$treeSha", null) ?: throw IOException("tree 响应为空"))
        val entry = tree.optJSONArray("tree")?.let { arr ->
            (0 until arr.length()).map(arr::getJSONObject).firstOrNull { it.optString("path") == "index.json" }
        }
        val blobSha = entry?.optString("sha")?.takeIf { it.isNotBlank() } ?: return null
        val blob = JSONObject(exec(token, "GET", "https://api.github.com/repos/$repo/git/blobs/$blobSha", null) ?: throw IOException("blob 响应为空"))
        val b64 = blob.optString("content").replace("\n", "")
        if (b64.isBlank()) throw IOException("index.json blob 内容为空（编码 ${blob.optString("encoding")}）")
        return String(java.util.Base64.getDecoder().decode(b64), Charsets.UTF_8)
    }

    fun createBlob(repo: String, token: String, bytes: ByteArray): String {
        val body = JSONObject().put("content", java.util.Base64.getEncoder().encodeToString(bytes)).put("encoding", "base64").toString()
        return JSONObject(exec(token, "POST", "https://api.github.com/repos/$repo/git/blobs", body) ?: throw IOException("blob 响应为空")).getString("sha")
    }

    fun headCommit(repo: String, branch: String, token: String): Pair<String, String> {
        val ref = JSONObject(exec(token, "GET", "https://api.github.com/repos/$repo/git/ref/heads/$branch", null) ?: throw IOException("ref 响应为空"))
        val commitSha = ref.getJSONObject("object").getString("sha")
        val commit = JSONObject(exec(token, "GET", "https://api.github.com/repos/$repo/git/commits/$commitSha", null) ?: throw IOException("commit 响应为空"))
        return commitSha to commit.getJSONObject("tree").getString("sha")
    }

    fun createTree(repo: String, token: String, baseTree: String, entries: List<Triple<String, String, String>>): String {
        // entries: (path, mode, blobSha)
        val tree = JSONArray()
        entries.forEach { (path, mode, sha) -> tree.put(JSONObject().put("path", path).put("mode", mode).put("type", "blob").put("sha", sha)) }
        val body = JSONObject().put("base_tree", baseTree).put("tree", tree).toString()
        return JSONObject(exec(token, "POST", "https://api.github.com/repos/$repo/git/trees", body) ?: throw IOException("tree 响应为空")).getString("sha")
    }

    fun createCommit(repo: String, token: String, message: String, treeSha: String, parentSha: String): String {
        val body = JSONObject().put("message", message).put("tree", treeSha).put("parents", JSONArray().put(parentSha)).toString()
        return JSONObject(exec(token, "POST", "https://api.github.com/repos/$repo/git/commits", body) ?: throw IOException("commit 响应为空")).getString("sha")
    }

    fun updateRef(repo: String, branch: String, token: String, commitSha: String) {
        val response = exec(token, "PATCH", "https://api.github.com/repos/$repo/git/refs/heads/$branch", JSONObject().put("sha", commitSha).put("force", false).toString())
            ?: throw IOException("更新分支引用失败（仓库 / 分支不存在或令牌无写权限）")
        val moved = JSONObject(response).getJSONObject("object").optString("sha")
        check(moved == commitSha) { "分支引用未指向新提交（$moved）" }
    }

    /** 返回响应体；404 返回 null（用于「索引尚不存在」）。 */
    private fun exec(token: String, method: String, url: String, jsonBody: String?): String? {
        val builder = Request.Builder()
            .url(url)
            .header("Accept", "application/vnd.github+json")
            .header("Authorization", "Bearer $token")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .header("User-Agent", "Abyss-Announcement-Publisher")
        if (jsonBody != null) builder.method(method, jsonBody.toRequestBody(jsonType))
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (response.code == 404) return null
            if (!response.isSuccessful) {
                val message = try { JSONObject(text).optString("message") } catch (e: Exception) { "" }
                throw IOException("GitHub $method ${response.code}${if (message.isNotBlank()) "：$message" else ""}")
            }
            return text
        }
    }
}
