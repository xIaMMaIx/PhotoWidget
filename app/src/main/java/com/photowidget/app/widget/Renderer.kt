package com.photowidget.app.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.photowidget.app.data.Photo
import com.photowidget.app.data.cropRect
import kotlin.math.roundToInt

/** crop ตามอัตราส่วน แล้ววาดมุมโค้งและขอบลงใน bitmap เลย เพื่อให้ได้ผลเหมือนกันทุก launcher */
fun renderPhoto(
    source: Bitmap,
    photo: Photo,
    ratio: Float,
    outWidth: Int,
    cornerPx: Float,
    borderPx: Float,
    borderColor: Int,
    fitWithBlur: Boolean = false,
): Bitmap {
    val outHeight = (outWidth / ratio).roundToInt()
    val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val bounds = RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat())
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    if (fitWithBlur) {
        val blurred = blurredCover(source, outWidth, outHeight)
        try {
            val clip = Path().apply { addRoundRect(bounds, cornerPx, cornerPx, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clip)
            canvas.drawBitmap(blurred, null, bounds, paint)
            val fitMatrix = Matrix().apply {
                setRectToRect(
                    RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
                    bounds,
                    Matrix.ScaleToFit.CENTER,
                )
            }
            canvas.drawBitmap(source, fitMatrix, paint)
            canvas.restore()
        } finally {
            blurred.recycle()
        }
    } else {
        val crop = cropRect(
            source.width.toFloat(), source.height.toFloat(), ratio,
            photo.focusX, photo.focusY, photo.zoom,
        )
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        shader.setLocalMatrix(Matrix().apply {
            setRectToRect(
                RectF(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height),
                bounds,
                Matrix.ScaleToFit.FILL,
            )
        })
        paint.shader = shader
        canvas.drawRoundRect(bounds, cornerPx, cornerPx, paint)
    }

    if (borderPx > 0f) {
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = borderPx
        paint.color = borderColor
        bounds.inset(borderPx / 2, borderPx / 2)
        val radius = maxOf(0f, cornerPx - borderPx / 2)
        canvas.drawRoundRect(bounds, radius, radius, paint)
    }
    return out
}

/**
 * สร้างพื้นหลังเบลอแบบเต็มกรอบด้วยการย่อเล็กแล้วขยายกลับหลายรอบ (ไม่ใช้ RenderScript)
 * คืน bitmap ขนาดเล็กพร้อมขยายกลับลงกรอบตอนวาด
 */
fun blurredCover(source: Bitmap, targetWidth: Int, targetHeight: Int): Bitmap {
    val ratio = targetWidth.toFloat() / targetHeight.coerceAtLeast(1)
    val crop = cropRect(source.width.toFloat(), source.height.toFloat(), ratio, 0.5f, 0.5f, 1f)
    val srcRect = RectF(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    // ย่อลงเป็นขั้นๆ เพื่อให้เกลี่ยสีเนียน
    val steps = listOf(0.25f, 0.12f, 0.06f)
    var current: Bitmap? = null
    for (factor in steps) {
        val w = (targetWidth * factor).roundToInt().coerceIn(8, 128)
        val h = (targetHeight * factor).roundToInt().coerceIn(8, 128)
        val next = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(next)
        val prev = current
        if (prev == null) {
            val m = Matrix().apply {
                setRectToRect(srcRect, RectF(0f, 0f, w.toFloat(), h.toFloat()), Matrix.ScaleToFit.FILL)
            }
            c.drawBitmap(source, m, paint)
        } else {
            c.drawBitmap(prev, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), paint)
            prev.recycle()
        }
        current = next
    }
    // ขยายกลับ 1 รอบขนาดกลางเพื่อลดรอยขั้นพิกเซล
    val tiny = current!!
    val midW = (tiny.width * 2).coerceAtMost(maxOf(16, targetWidth / 2))
    val midH = (tiny.height * 2).coerceAtMost(maxOf(16, targetHeight / 2))
    val mid = Bitmap.createScaledBitmap(tiny, midW, midH, true)
    if (mid !== tiny) tiny.recycle()
    return mid
}
