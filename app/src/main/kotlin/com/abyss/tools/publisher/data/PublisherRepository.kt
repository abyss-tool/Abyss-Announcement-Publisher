package com.abyss.tools.publisher.data

import javax.crypto.SecretKey
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 发布编排：配图压缩 → 全部文件建 blob → 新 index.json → 单 commit → 推 ref。 */
class PublisherRepository(private val api: GitHubApi = GitHubApi()) {

    data class Result(val commitSha: String, val repo: String, val id: String) {
        val commitUrl: String get() = "https://github.com/$repo/commit/$commitSha"
    }

    fun publish(
        draft: PublishDraft,
        token: String,
        repo: String,
        branch: String,
        compress: (ByteArray) -> ByteArray = { it },
        onProgress: (String) -> Unit = {},
    ): Result {
        api.requireValidRepo(repo)
        // 毫秒 + 随机后缀：同一秒内两次发布不碰撞（#1）
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
        val suffix = java.util.UUID.randomUUID().toString().take(4)
        val slug = draft.title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9\\u4e00-\\u9fa5]+"), "-").trim('-').take(40).ifBlank { "note" }
        val id = "$stamp-$suffix-$slug"
        // 先钉住 head 提交：索引与基树来自同一提交，杜绝「读旧索引 → 基于新树写入」的丢更新
        val (headSha, baseTree) = api.headCommit(repo, branch, token)
        val indexRaw = api.getIndexAtTree(repo, token, baseTree)
        val existing = if (indexRaw.isNullOrBlank()) emptyList() else AnnouncementIndex.decode(indexRaw)

        val treeEntries = ArrayList<Triple<String, String, String>>()
        val imagePaths = ArrayList<String>()
        draft.images.forEachIndexed { i, bytes ->
            onProgress("上传配图 ${i + 1}/${draft.images.size}")
            val path = "media/$id-${i + 1}.jpg"
            treeEntries += Triple(path, "100644", api.createBlob(repo, token, compress(bytes)))
            imagePaths += path
        }
        val filePaths = ArrayList<AnnouncementFile>()
        draft.files.forEachIndexed { i, (name, bytes) ->
            onProgress("上传附件 ${i + 1}/${draft.files.size}")
            val safe = name.replace(Regex("[^A-Za-z0-9._\\-\\u4e00-\\u9fa5]+"), "_").take(80).ifBlank { "file" }
            val path = "files/$id-${i + 1}-$safe"
            treeEntries += Triple(path, "100644", api.createBlob(repo, token, bytes))
            filePaths += AnnouncementFile(name, path, bytes.size.toLong())
        }

        val entry = Announcement(
            id = id,
            title = draft.title.trim(),
            date = LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE),
            body = draft.body.trim(),
            images = imagePaths,
            files = filePaths,
            minAppVersion = draft.minAppVersion?.trim()?.takeIf { it.isNotBlank() && Regex("^\\d+(\\.\\d+){0,3}$").matches(it) },
        )
        val nextIndex = AnnouncementIndex.encode(listOf(entry) + existing)
        treeEntries += Triple("index.json", "100644", api.createBlob(repo, token, nextIndex.toByteArray(Charsets.UTF_8)))

        onProgress("创建提交")
        val treeSha = api.createTree(repo, token, baseTree, treeEntries)
        val commitSha = api.createCommit(repo, token, "announce: ${entry.title}", treeSha, headSha)
        api.updateRef(repo, branch, token, commitSha)
        return Result(commitSha = commitSha, repo = repo, id = id)
    }
}

/** 作者 PAT 的本地保存：Android Keystore AES/GCM 加密（密钥不可导出），密文落私有 prefs。 */
class TokenStore(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("publisher", android.content.Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val ks = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(ALIAS, null) as? java.security.KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = javax.crypto.KeyGenerator.getInstance("AES", "AndroidKeyStore")
        generator.init(
            android.security.keystore.KeyGenParameterSpec.Builder(ALIAS, android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or android.security.keystore.KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    fun save(token: String) {
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key())
        prefs.edit()
            .putString(KEY_IV, android.util.Base64.encodeToString(cipher.iv, android.util.Base64.NO_WRAP))
            .putString(KEY_CIPHER, android.util.Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)), android.util.Base64.NO_WRAP))
            .apply()
    }

    fun load(): String? {
        val iv = prefs.getString(KEY_IV, null) ?: return null
        val text = prefs.getString(KEY_CIPHER, null) ?: return null
        return try {
            val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(javax.crypto.Cipher.DECRYPT_MODE, key(), javax.crypto.spec.GCMParameterSpec(128, android.util.Base64.decode(iv, android.util.Base64.NO_WRAP)))
            String(cipher.doFinal(android.util.Base64.decode(text, android.util.Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (e: Exception) {
            // 密钥失效：按未保存处理
            clear()
            null
        }
    }

    fun clear() = prefs.edit().remove(KEY_IV).remove(KEY_CIPHER).apply()

    private companion object {
        const val ALIAS = "abyss_publisher_pat"
        const val KEY_IV = "iv"
        const val KEY_CIPHER = "cipher"
    }
}
