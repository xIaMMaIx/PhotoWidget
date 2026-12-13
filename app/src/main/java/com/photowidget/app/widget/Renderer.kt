package com.photowidget.app.widget

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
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
): Bitmap {
    val outHeight = (outWidth / ratio).roundToInt()
    val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val crop = cropRect(
        source.width.toFloat(), source.height.toFloat(), ratio,
        photo.focusX, photo.focusY, photo.zoom,
    )
    val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    shader.setLocalMatrix(Matrix().apply {
        setRectToRect(
            RectF(crop.left, crop.top, crop.left + crop.width, crop.top + crop.height),
            RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat()),
            Matrix.ScaleToFit.FILL,
        )
    })
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    paint.shader = shader
    val bounds = RectF(0f, 0f, outWidth.toFloat(), outHeight.toFloat())
    canvas.drawRoundRect(bounds, cornerPx, cornerPx, paint)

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
