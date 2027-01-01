package com.abyss.tools.publisher.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** GitHub REST 最小封装（Git Data API：blob → tree → commit → ref，单次原子提交）。 */
class GitHubApi(private val client: OkHttpClient = OkHttpClient()) {

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    fun getIndex(repo: String, branch: String, token: String): Pair<String, String> {
        // GET contents/index.json → sha + content(base64)；404 = 首次发布（空索引）
        val response = exec(token, "GET", "https://api.github.com/repos/$repo/contents/index.json?ref=$branch", null)
        if (response == null) return "" to ""
        val obj = JSONObject(response)
        val content = obj.optString("content").replace("\n", "")
        return obj.optString("sha") to String(java.util.Base64.getDecoder().decode(content), Charsets.UTF_8)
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
        exec(token, "PATCH", "https://api.github.com/repos/$repo/git/refs/heads/$branch", JSONObject().put("sha", commitSha).put("force", false).toString())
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
