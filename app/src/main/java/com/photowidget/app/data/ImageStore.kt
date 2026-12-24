package com.photowidget.app.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.util.UUID
import kotlin.math.ceil

/** เก็บสำเนารูปแบบย่อไว้ในพื้นที่ของแอป รูปจึงยังอยู่แม้ต้นฉบับถูกลบ */
class ImageStore(private val context: Context) {
    private val dir = File(context.filesDir, "photos")

    fun file(name: String) = File(dir, name)

    /** คืนชื่อไฟล์ที่เก็บ หรือ null ถ้าอ่านรูปไม่ได้ */
    fun import(uri: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        open(uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), STORE_PX)
        }
        val decoded = open(uri).use { BitmapFactory.decodeStream(it, null, options) } ?: return null

        val exif = open(uri).use { ExifInterface(it) }
        val scale = minOf(1f, STORE_PX.toFloat() / maxOf(decoded.width, decoded.height))
        val matrix = Matrix().apply {
            postScale(scale, scale)
            if (exif.isFlipped) postScale(-1f, 1f)
            postRotate(exif.rotationDegrees.toFloat())
        }
        val bitmap = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)

        dir.mkdirs()
        val keepAlpha = hasTransparentPixel(bitmap)
        val ext = if (keepAlpha) "png" else "jpg"
        val format = if (keepAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        val quality = if (keepAlpha) 100 else 90
        val name = "${UUID.randomUUID()}.$ext"
        try {
            file(name).outputStream().use { bitmap.compress(format, quality, it) }
        } finally {
            if (bitmap !== decoded) decoded.recycle()
            bitmap.recycle()
        }
        name
    }.getOrNull()

    /** เช็กจริงว่ามี pixel ที่ alpha < 255 หรือไม่ เพื่อไม่บันทึก PNG ที่ทึบทั้งใบให้เปลืองพื้นที่ */
    private fun hasTransparentPixel(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val w = bitmap.width
        val h = bitmap.height
        val row = IntArray(w)
        for (y in 0 until h) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (pixel in row) {
                if ((pixel ushr 24) < 255) return true
            }
        }
        return false
    }

    /** true ถ้าไฟล์ยังมีอยู่และอ่านขนาดรูปได้ */
    fun isReadable(name: String): Boolean {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file(name).path, bounds)
        return bounds.outWidth > 0 && bounds.outHeight > 0
    }

    fun load(name: String, maxPx: Int): Bitmap? {
        val path = file(name).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), maxPx)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    /**
     * โหลดรูปโดยเลือก inSampleSize ให้ยังมีความละเอียดพอสำหรับ crop ลงกรอบ (outWidth × outWidth/ratio)
     * ตามค่า [zoom] — ลดจำนวน pixel ที่ต้องถอดรหัสโดยไม่ลดคุณภาพของรูปผลลัพธ์
     */
    fun loadForCrop(name: String, ratio: Float, outWidth: Int, zoom: Float): Bitmap? {
        val path = file(name).path
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val targetLongEdge = cropTargetLongEdge(bounds.outWidth, bounds.outHeight, ratio, outWidth, zoom)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(maxOf(bounds.outWidth, bounds.outHeight), targetLongEdge)
        }
        return BitmapFactory.decodeFile(path, options)
    }

    fun delete(names: Iterable<String>) = names.forEach { file(it).delete() }

    /** ลบไฟล์ค้างที่ไม่มีวิดเจ็ตไหนใช้แล้ว (เก่ากว่า 1 วัน กันลบของที่กำลังตั้งค่าอยู่) */
    fun deleteOrphans(referenced: Set<String>) {
        val limit = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        dir.listFiles()
            ?.filter { it.name !in referenced && it.lastModified() < limit }
            ?.forEach { it.delete() }
    }

    private fun open(uri: Uri) =
        context.contentResolver.openInputStream(uri) ?: error("cannot open $uri")

    private fun sampleSize(longEdge: Int, target: Int): Int {
        var sample = 1
        while (longEdge / (sample * 2) >= target) sample *= 2
        return sample
    }

    private companion object {
        const val STORE_PX = 1600
    }
}

/** ด้านยาวขั้นต่ำ (px) ที่รูปต้นฉบับต้องมีเพื่อให้ crop แล้วไม่เสียความคมชัด */
internal fun cropTargetLongEdge(
    srcWidth: Int,
    srcHeight: Int,
    ratio: Float,
    outWidth: Int,
    zoom: Float,
): Int {
    val srcW = srcWidth.toFloat()
    val srcH = srcHeight.toFloat()
    val outHeight = outWidth / ratio
    val z = zoom.coerceIn(minZoom(srcW, srcH, ratio), MAX_ZOOM)
    val wide = srcW / srcH > ratio
    val scale = (if (wide) outHeight / srcH else outWidth / srcW) * z
    return ceil(maxOf(srcW, srcH) * scale).toInt().coerceAtLeast(1)
}
