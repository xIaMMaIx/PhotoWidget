package com.photowidget.app.data

/** กรอบ crop ในพิกัดของรูปต้นฉบับ */
data class CropRect(val left: Float, val top: Float, val width: Float, val height: Float)

const val MAX_ZOOM = 4f

/** ย่อได้ถึงครึ่งหนึ่งของขนาดที่เห็นรูปทั้งใบพอดีกรอบ (1 = รูปเต็มกรอบพอดี) */
fun minZoom(srcWidth: Float, srcHeight: Float, ratio: Float): Float {
    val srcRatio = srcWidth / srcHeight
    return minOf(srcRatio / ratio, ratio / srcRatio) / 2
}

/**
 * กรอบที่ใหญ่ที่สุดตามอัตราส่วน [ratio] (กว้าง/สูง) หารด้วย [zoom]
 * วางให้จุดกลางอยู่ที่ [focusX],[focusY] (0..1) โดยไม่ล้นขอบรูป
 * ถ้าซูมต่ำกว่า 1 กรอบจะใหญ่กว่ารูปได้ โดยรูปยังอยู่ในกรอบทั้งด้านนั้น (left/top ติดลบ)
 */
fun cropRect(
    srcWidth: Float,
    srcHeight: Float,
    ratio: Float,
    focusX: Float,
    focusY: Float,
    zoom: Float,
): CropRect {
    val z = zoom.coerceIn(minZoom(srcWidth, srcHeight, ratio), MAX_ZOOM)
    val wide = srcWidth / srcHeight > ratio
    val width = (if (wide) srcHeight * ratio else srcWidth) / z
    val height = (if (wide) srcHeight else srcWidth / ratio) / z
    val left = (focusX * srcWidth - width / 2).coerceIn(minOf(0f, srcWidth - width), maxOf(0f, srcWidth - width))
    val top = (focusY * srcHeight - height / 2).coerceIn(minOf(0f, srcHeight - height), maxOf(0f, srcHeight - height))
    return CropRect(left, top, width, height)
}

/** true ถ้ารูปไม่เต็มกรอบ ต้องเติมพื้นหลัง (เผื่อค่าปัดเศษครึ่งพิกเซล) */
fun CropRect.exceeds(srcWidth: Float, srcHeight: Float): Boolean =
    width > srcWidth + 0.5f || height > srcHeight + 0.5f
