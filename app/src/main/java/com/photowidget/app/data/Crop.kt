package com.photowidget.app.data

/** กรอบ crop ในพิกัดของรูปต้นฉบับ */
data class CropRect(val left: Float, val top: Float, val width: Float, val height: Float)

const val MAX_ZOOM = 4f

/**
 * กรอบที่ใหญ่ที่สุดตามอัตราส่วน [ratio] (กว้าง/สูง) หารด้วย [zoom]
 * วางให้จุดกลางอยู่ที่ [focusX],[focusY] (0..1) โดยไม่ล้นขอบรูป
 */
fun cropRect(
    srcWidth: Float,
    srcHeight: Float,
    ratio: Float,
    focusX: Float,
    focusY: Float,
    zoom: Float,
): CropRect {
    val z = zoom.coerceIn(1f, MAX_ZOOM)
    val wide = srcWidth / srcHeight > ratio
    val width = (if (wide) srcHeight * ratio else srcWidth) / z
    val height = (if (wide) srcHeight else srcWidth / ratio) / z
    val left = (focusX * srcWidth - width / 2).coerceIn(0f, maxOf(0f, srcWidth - width))
    val top = (focusY * srcHeight - height / 2).coerceIn(0f, maxOf(0f, srcHeight - height))
    return CropRect(left, top, width, height)
}
