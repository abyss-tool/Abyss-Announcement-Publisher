package com.abyss.tools.publisher.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** 配图压缩：按 EXIF 方向摆正，长边 ≤ 1600px，JPEG 82（发布器 README 契约）。 */
object ImageCompress {
    fun compress(bytes: ByteArray, maxEdge: Int = 1600, quality: Int = 82): ByteArray {
        if (bytes.size > MAX_INPUT_BYTES) throw IllegalArgumentException("图片超过 20MB 上限")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            // 无法解码（HEIC 于 API 26/27 等）：拒绝而不是把原字节伪装成 jpg
            throw IllegalArgumentException("不支持的图片格式")
        }
        var sample = 1
        while (bounds.outWidth / sample > maxEdge * 2 || bounds.outHeight / sample > maxEdge * 2) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: throw IllegalArgumentException("图片解码失败")
        val oriented = applyExif(bytes, decoded)
        val scale = maxEdge.toFloat() / maxOf(oriented.width, oriented.height).coerceAtLeast(1)
        val scaled = if (scale < 1f) Bitmap.createScaledBitmap(oriented, (oriented.width * scale).toInt(), (oriented.height * scale).toInt(), true) else oriented
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, quality, out)
        return out.toByteArray()
    }

    /** 竖拍照片的旋转只在 EXIF 里，重新编码会丢标签 → 先按方向摆正（#1）。 */
    private fun applyExif(bytes: ByteArray, bitmap: Bitmap): Bitmap {
        val orientation = try {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } catch (e: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }
        val degrees = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bitmap
        }
        val matrix = Matrix().apply { postRotate(degrees) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    const val MAX_INPUT_BYTES: Int = 20 * 1024 * 1024
}
