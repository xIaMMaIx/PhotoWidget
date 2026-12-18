package com.photowidget.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.SizeF

/** ขนาดจริงของวิดเจ็ตบนหน้าจอ หน่วย dp */
data class WidgetBox(val width: Float, val height: Float) {
    val ratio get() = width / height
}

/** null ถ้า launcher ยังไม่แจ้งขนาด */
fun widgetBox(context: Context, id: Int): WidgetBox? {
    val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
    val landscape =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    return exactBox(options, landscape) ?: rangeBox(options, landscape)
}

/**
 * Android 12+ launcher แจ้งขนาดจริงทีละแบบ (แนวตั้ง/แนวนอน) ใน OPTION_APPWIDGET_SIZES
 * ซึ่งตรงกว่าช่วง min/max เช่น HyperOS 4 ที่ค่า min/max ไม่ตรงกรอบจริง ทำให้โหมดเต็มกรอบเพี้ยน
 */
private fun exactBox(options: Bundle, landscape: Boolean): WidgetBox? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    @Suppress("DEPRECATION")
    val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
        ?.filter { it.width > 0f && it.height > 0f }
    return pickSize(sizes.orEmpty().map { WidgetBox(it.width, it.height) }, landscape)
}

/** แนวตั้งเซลล์แคบและสูงกว่า จึงเลือกแบบที่กว้างน้อยสุด แนวนอนเลือกแบบที่กว้างมากสุด */
fun pickSize(sizes: List<WidgetBox>, landscape: Boolean): WidgetBox? =
    if (landscape) sizes.maxByOrNull { it.width } else sizes.minByOrNull { it.width }

/** launcher แจ้งเป็นช่วง: แนวตั้งคือ (กว้างน้อยสุด, สูงมากสุด) แนวนอนคือ (กว้างมากสุด, สูงน้อยสุด) */
private fun rangeBox(options: Bundle, landscape: Boolean): WidgetBox? {
    val width = options.getInt(
        if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
        else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
    )
    val height = options.getInt(
        if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
        else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
    )
    return if (width > 0 && height > 0) WidgetBox(width.toFloat(), height.toFloat()) else null
}
