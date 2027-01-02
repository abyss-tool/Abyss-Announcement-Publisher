package com.abyss.sovereign.data

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 一条公告（index.json 条目，与主 App AnnouncementRepository 同契约：abyss-announcements-v1）。 */
data class Announcement(
    val id: String,
    val title: String,
    val date: String,
    val body: String,
    val images: List<String> = emptyList(),
    val files: List<AnnouncementFile> = emptyList(),
    val minAppVersion: String? = null
)

data class AnnouncementFile(val name: String, val path: String, val sizeBytes: Long)

/** 待发布的草稿（UI → 仓库）。 */
data class PublishDraft(
    val title: String,
    val body: String,
    val minAppVersion: String?,
    val images: List<ByteArray>,
    val files: List<Pair<String, ByteArray>>
)

object AnnouncementIndex {
    const val SCHEMA = "abyss-announcements-v1"
    const val INDEX_PATH = "index.json"

    fun encode(entries: List<Announcement>): String {
        val arr = JSONArray()
        entries.forEach { a ->
            val files = JSONArray()
            a.files.forEach { f -> files.put(JSONObject().put("name", f.name).put("path", f.path).put("sizeBytes", f.sizeBytes)) }
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("title", a.title)
                    .put("date", a.date)
                    .put("body", a.body)
                    .put("images", JSONArray(a.images))
                    .put("files", files)
                    .put("minAppVersion", a.minAppVersion ?: JSONObject.NULL)
            )
        }
        val generatedAt = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(LocalDateTime.now().atZone(java.time.ZoneId.systemDefault()).withNano(0))
        return JSONObject().put("schema", SCHEMA).put("generatedAt", generatedAt).put("announcements", arr).toString(2)
    }

    /** 解析 index.json（最新优先）。 */
    fun decode(raw: String): List<Announcement> {
        val arr = JSONObject(raw).optJSONArray("announcements") ?: JSONArray()
        val out = ArrayList<Announcement>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val images = o.optJSONArray("images")?.strings().orEmpty()
            val files = o.optJSONArray("files")?.objects()?.map { AnnouncementFile(it.str("name").orEmpty(), it.str("path").orEmpty(), it.longOr("sizeBytes")) }.orEmpty()
            out.add(
                Announcement(
                    id = o.str("id").orEmpty(),
                    title = o.str("title").orEmpty(),
                    date = o.str("date").orEmpty(),
                    body = o.str("body").orEmpty(),
                    images = images,
                    files = files,
                    minAppVersion = if (o.isNull("minAppVersion")) null else o.str("minAppVersion")
                )
            )
        }
        return out
    }
}

/**
 * 作者公告发布编排：配图压缩 → 全部文件建 blob → 新 index.json → 单 commit → 推 ref。
 * 内容仓契约不变：`index.json`（新条目插到最前）+ `media/<id>-<N>.jpg` + `files/<id>-<N>-<原名>`。
 */
class AnnouncementRepository(private val api: GitHubClient) {

    data class Result(val commitSha: String, val repo: String, val id: String) {
        val commitUrl: String get() = "https://github.com/$repo/commit/$commitSha"
    }

    suspend fun publish(
        draft: PublishDraft,
        repo: String,
        branch: String,
        compress: (ByteArray) -> ByteArray = { it },
        onProgress: (String) -> Unit = {}
    ): Result {
        GitHubClient.requireValidRepo(repo)
        // 毫秒 + 随机后缀：同一秒内两次发布不碰撞
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        val suffix = java.util.UUID.randomUUID().toString().take(4)
        val slug = draft.title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "-").trim('-').take(40).ifBlank { "note" }
        val id = "$stamp-$suffix-$slug"

        // 配图 / 附件随索引进同一个 commit
        val uploads = ArrayList<FileUpload>()
        val imagePaths = ArrayList<String>()
        draft.images.forEachIndexed { i, bytes ->
            onProgress("上传配图 ${i + 1}/${draft.images.size}")
            val path = "media/$id-${i + 1}.jpg"
            uploads += FileUpload(path, compress(bytes))
            imagePaths += path
        }
        val filePaths = ArrayList<AnnouncementFile>()
        draft.files.forEachIndexed { i, (name, bytes) ->
            onProgress("上传附件 ${i + 1}/${draft.files.size}")
            val safe = name.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]+"), "_").take(80).ifBlank { "file" }
            val path = "files/$id-${i + 1}-$safe"
            uploads += FileUpload(path, bytes)
            filePaths += AnnouncementFile(name, path, bytes.size.toLong())
        }

        // 先钉住 head 提交：索引与父提交来自同一提交；提交时若 head 已漂移（422）→ 基于新 head 重读重算一次
        onProgress("创建提交")
        val commit = mutateIndex(repo, branch, "announce: ${draft.title.trim()}", extra = uploads) { existing ->
            val entry = Announcement(
                id = id,
                title = draft.title.trim(),
                date = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE),
                body = draft.body.trim(),
                images = imagePaths,
                files = filePaths,
                minAppVersion = draft.minAppVersion?.trim()?.takeIf { it.isNotBlank() && Regex("^\\d+(\\.\\d+){0,3}$").matches(it) }
            )
            listOf(entry) + existing
        }
        return Result(commitSha = commit.sha, repo = repo, id = id)
    }

    /**
     * 「读索引 → 变换 → 以同一 head 为父提交原子写入」的通用骨架。
     * [transform] 接收基于某 head 读到的现有公告，返回新列表；[extra] 为随索引一起提交的其它文件。
     */
    private suspend fun mutateIndex(
        repo: String,
        branch: String,
        message: String,
        extra: List<FileUpload> = emptyList(),
        deletions: List<String> = emptyList(),
        transform: (List<Announcement>) -> List<Announcement>
    ): CommitResult {
        repeat(2) { attempt ->
            if (attempt == 1) kotlinx.coroutines.delay(600)
            val head = api.headOf(repo, branch)
            val existing = list(repo, branch, head)
            val nextIndex = AnnouncementIndex.encode(transform(existing)).toByteArray(Charsets.UTF_8)
            try {
                return api.commitFiles(repo, branch, message, extra + FileUpload(AnnouncementIndex.INDEX_PATH, nextIndex), deletions, expectedHead = head)
            } catch (e: GitHubApiException) {
                if (e.code == 422 && attempt == 0) return@repeat // head 漂移：重读重算一次
                throw e
            }
        }
        throw GitHubApiException(422, "内容仓正被并发修改，请稍后重试")
    }

    /** 内容仓在 [ref]（分支 / 提交 sha）上的公告列表（最新优先）；尚无 index.json → 空列表。 */
    suspend fun list(repo: String, branch: String = "main", ref: String = branch): List<Announcement> {
        val raw = api.readFile(repo, ref, AnnouncementIndex.INDEX_PATH) ?: return emptyList()
        return runCatching { AnnouncementIndex.decode(raw) }.getOrDefault(emptyList())
    }

    /** 编辑一条公告（标题 / 正文 / 最低版本），索引与父提交钉在同一 head。 */
    suspend fun edit(repo: String, branch: String, id: String, title: String, body: String, minAppVersion: String?): String {
        val commit = mutateIndex(repo, branch, "announce: 编辑「$title」") { list ->
            list.map { if (it.id == id) it.copy(title = title.trim(), body = body.trim(), minAppVersion = minAppVersion) else it }
        }
        return commit.htmlUrl
    }

    /**
     * 删除一条公告：从 index.json 移除条目，并删除其 media / files 资源（单个原子 commit）。
     * 返回 commit 链接。
     */
    suspend fun delete(repo: String, branch: String, id: String): String {
        val existing = list(repo, branch)
        val target = existing.firstOrNull { it.id == id } ?: throw GitHubApiException(404, "公告不存在：$id")
        val removals = target.images + target.files.map { it.path }
        val commit = mutateIndex(repo, branch, "announce: 删除「${target.title}」", deletions = removals) { list ->
            list.filter { it.id != id }
        }
        return commit.htmlUrl
    }
}
