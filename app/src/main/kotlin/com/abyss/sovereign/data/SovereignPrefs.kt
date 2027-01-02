package com.abyss.sovereign.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Abyss Sovereign 的本机配置 —— 组织 / 内容仓 / 背景 / 本机历史。
 * 令牌不在这里：见 [TokenStore]（Android Keystore AES-GCM 加密）。
 *
 * 安全口径：
 * - `allowBackup=false`（无云备份 / 无设备迁移）；
 * - 令牌仅以 Keystore 密文落私有 prefs，密钥不可导出；绝不写入日志 / 任何提交内容。
 */
object SovereignPrefs {

    /** 组织登录名（默认 abyss-tool）。 */
    const val DEFAULT_ORG = GitHubClient.DEFAULT_ORG

    /** 作者公告内容仓（主 App 升级首启读取的 index.json 所在）。 */
    const val DEFAULT_ANNOUNCEMENTS_REPO = "abyss-tool/Abyss-Announcements"
    const val DEFAULT_RELEASE_REPO = "abyss-tool/Abyss-Tools-Release"
    const val DEFAULT_FEEDBACK_REPO = "abyss-tool/Abyss-Feedback"
    const val DEFAULT_MODULES_REPO = "abyss-tool/Abyss-Modules"
    const val DEFAULT_TOOLS_REPO = "abyss-tool/Abyss-Tools"

    private const val PREFS = "sovereign_prefs"
    private const val KEY_ORG = "org"
    private const val KEY_ANNOUNCEMENTS = "announcements_repo"
    private const val KEY_HISTORY = "history"
    private const val KEY_BACKGROUND = "background_style"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun org(context: Context): String = prefs(context).getString(KEY_ORG, DEFAULT_ORG)?.trim()?.ifBlank { null } ?: DEFAULT_ORG
    fun saveOrg(context: Context, org: String) = prefs(context).edit().putString(KEY_ORG, org.trim()).apply()

    fun announcementsRepo(context: Context): String =
        prefs(context).getString(KEY_ANNOUNCEMENTS, DEFAULT_ANNOUNCEMENTS_REPO)?.trim()?.ifBlank { null } ?: DEFAULT_ANNOUNCEMENTS_REPO
    fun saveAnnouncementsRepo(context: Context, repo: String) = prefs(context).edit().putString(KEY_ANNOUNCEMENTS, repo.trim()).apply()

    /** 背景风格 key（null = 默认「深渊」；见 ui.glass.BackgroundStyle）。 */
    fun backgroundStyle(context: Context): String? = prefs(context).getString(KEY_BACKGROUND, null)
    fun saveBackgroundStyle(context: Context, key: String) = prefs(context).edit().putString(KEY_BACKGROUND, key).apply()

    /** 单条本机操作留痕（仅展示用）。 */
    data class HistoryItem(val timeMs: Long, val kind: String, val title: String, val ok: Boolean, val url: String?)

    fun history(context: Context): List<HistoryItem> = runCatching {
        val raw = prefs(context).getString(KEY_HISTORY, null) ?: return emptyList()
        JSONArray(raw).objects().map {
            HistoryItem(it.longOr("timeMs"), it.str("kind").orEmpty(), it.str("title").orEmpty(), it.boolOr("ok"), it.str("url"))
        }
    }.getOrDefault(emptyList())

    fun addHistory(context: Context, item: HistoryItem) {
        val next = (history(context) + item).takeLast(40)
        val arr = JSONArray()
        next.forEach { arr.put(JSONObject().put("timeMs", it.timeMs).put("kind", it.kind).put("title", it.title).put("ok", it.ok).put("url", it.url ?: JSONObject.NULL)) }
        prefs(context).edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clearHistory(context: Context) = prefs(context).edit().remove(KEY_HISTORY).apply()

    // ── 启动锁定（设备凭据 / 指纹 / 密码）──
    private const val KEY_APP_LOCK = "app_lock"
    fun appLock(context: Context): Boolean = prefs(context).getBoolean(KEY_APP_LOCK, false)
    fun saveAppLock(context: Context, enabled: Boolean) = prefs(context).edit().putBoolean(KEY_APP_LOCK, enabled).apply()
}

/** GitHub 令牌的本地保存：Android Keystore AES/GCM 加密（密钥不可导出），密文落私有 prefs。 */
class TokenStore(context: android.content.Context) {
    private val prefs = context.getSharedPreferences("sovereign_token", android.content.Context.MODE_PRIVATE)

    private fun key(): javax.crypto.SecretKey {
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

    fun has(): Boolean = prefs.contains(KEY_CIPHER)

    fun clear() = prefs.edit().remove(KEY_IV).remove(KEY_CIPHER).apply()

    private companion object {
        const val ALIAS = "abyss_sovereign_pat"
        const val KEY_IV = "iv"
        const val KEY_CIPHER = "cipher"
    }
}

/** 配图工具箱：photo picker 落盘 + 上传前压缩（EXIF 摆正 + 最长边 ≤ 1600 + JPEG 85）。 */
object ImageKit {

    /** 单条公告配图上限。 */
    const val MAX_IMAGES = 9

    /** 单个附件上限（与仓库前身契约一致）。 */
    const val MAX_ATTACHMENT_BYTES: Long = 20L * 1024 * 1024

    private const val MAX_DIMENSION = 1600
    private const val JPEG_QUALITY = 85

    /** 选中文件落盘 `cacheDir/picked/`；Uri 当前不可读 → null（调用方静默跳过）。 */
    fun stage(context: Context, uri: android.net.Uri): File? = runCatching {
        val dir = File(context.cacheDir, "picked").apply { mkdirs() }
        val out = File(dir, "pick-${System.currentTimeMillis()}-${(100..999).random()}.img")
        context.contentResolver.openInputStream(uri)!!.use { input ->
            out.outputStream().use { output -> input.copyTo(output) }
        }
        out
    }.getOrNull()

    /** 读 Uri 的显示名（文件选择器附件）。 */
    fun displayName(context: Context, uri: android.net.Uri): String = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
            if (c.moveToFirst() && idx >= 0) c.getString(idx) else null
        }
    }.getOrNull() ?: uri.lastPathSegment ?: "file"

    /**
     * 上传前压缩：按 EXIF 方向摆正，最长边 ≤ 1600px，JPEG 85，输出到 cacheDir/upload/ 下的 .jpg。
     * 解码失败（损坏文件）回退原文件直传 —— 发布不断链。
     */
    fun compress(context: Context, source: File): File = runCatching {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeFile(source.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return source

        // 先按 2 的幂采样粗缩（内存峰值可控），再精缩到目标边
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        while (longest / (sample * 2) >= MAX_DIMENSION) sample *= 2
        val decoded = android.graphics.BitmapFactory.decodeFile(
            source.absolutePath,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return source
        val oriented = applyExif(source, decoded)

        val scale = minOf(1f, MAX_DIMENSION.toFloat() / maxOf(oriented.width, oriented.height))
        val scaled = if (scale < 1f) {
            android.graphics.Bitmap.createScaledBitmap(
                oriented,
                (oriented.width * scale).toInt().coerceAtLeast(1),
                (oriented.height * scale).toInt().coerceAtLeast(1),
                true
            )
        } else {
            oriented
        }
        val out = File(File(context.cacheDir, "upload").apply { mkdirs() },
            "img-${System.currentTimeMillis()}-${(100..999).random()}.jpg")
        out.outputStream().use { fos ->
            scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, JPEG_QUALITY, fos)
        }
        if (scaled !== oriented) oriented.recycle()
        if (oriented !== decoded) decoded.recycle()
        out
    }.getOrDefault(source)

    /** 竖拍照片的旋转只在 EXIF 里，重新编码会丢标签 → 先按方向摆正。 */
    private fun applyExif(source: File, bitmap: android.graphics.Bitmap): android.graphics.Bitmap {
        val orientation = runCatching {
            android.media.ExifInterface(source.absolutePath)
                .getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(android.media.ExifInterface.ORIENTATION_NORMAL)
        val degrees = when (orientation) {
            android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = android.graphics.Matrix().apply { postRotate(degrees) }
        return android.graphics.Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    /** 发送成功后的缓存清理（picked + upload 两目录整清，失败路径保留供重试）。 */
    fun clearCache(context: Context) {
        listOf("picked", "upload").forEach { name ->
            runCatching { File(context.cacheDir, name).deleteRecursively() }
        }
    }
}
