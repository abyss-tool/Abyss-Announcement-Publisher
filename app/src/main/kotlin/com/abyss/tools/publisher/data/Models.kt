package com.abyss.tools.publisher.data

import org.json.JSONArray
import org.json.JSONObject

/** 一条公告（index.json 条目，与主 App AnnouncementRepository 同契约）。 */
data class Announcement(
    val id: String,
    val title: String,
    val date: String,
    val body: String,
    val images: List<String> = emptyList(),
    val files: List<AnnouncementFile> = emptyList(),
    val minAppVersion: String? = null,
)

data class AnnouncementFile(val name: String, val path: String, val sizeBytes: Long)

/** 待发布的草稿（UI → 仓库）。 */
data class PublishDraft(
    val title: String,
    val body: String,
    val minAppVersion: String?,
    val images: List<ByteArray>,
    val files: List<Pair<String, ByteArray>>,
)

private fun java.time.OffsetDateTime.withNanoSameSecond(): java.time.OffsetDateTime = withNano(0)

object AnnouncementIndex {
    const val SCHEMA = "abyss-announcements-v1"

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
                    .put("minAppVersion", a.minAppVersion ?: JSONObject.NULL),
            )
        }
        val generatedAt = java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(java.time.OffsetDateTime.now().withNanoSameSecond())
        return JSONObject().put("schema", SCHEMA).put("generatedAt", generatedAt).put("announcements", arr).toString(2)
    }

    /** 解析存量 index.json（新条目插到最前 = 最新优先）。 */
    fun decode(raw: String): List<Announcement> {
        val arr = JSONObject(raw).optJSONArray("announcements") ?: JSONArray()
        val out = ArrayList<Announcement>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val images = ArrayList<String>()
            o.optJSONArray("images")?.let { for (j in 0 until it.length()) images.add(it.getString(j)) }
            val files = ArrayList<AnnouncementFile>()
            o.optJSONArray("files")?.let { for (j in 0 until it.length()) files.add(AnnouncementFile(it.getJSONObject(j).optString("name"), it.getJSONObject(j).optString("path"), it.getJSONObject(j).optLong("sizeBytes"))) }
            out.add(
                Announcement(
                    id = o.optString("id"),
                    title = o.optString("title"),
                    date = o.optString("date"),
                    body = o.optString("body"),
                    images = images,
                    files = files,
                    minAppVersion = if (o.isNull("minAppVersion")) null else o.optString("minAppVersion"),
                ),
            )
        }
        return out
    }
}
