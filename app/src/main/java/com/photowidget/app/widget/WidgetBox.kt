package com.photowidget.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration

/** ขนาดจริงของวิดเจ็ตบนหน้าจอ หน่วย dp */
data class WidgetBox(val width: Float, val height: Float) {
    val ratio get() = width / height
}

/** null ถ้า launcher ยังไม่แจ้งขนาด */
fun widgetBox(context: Context, id: Int): WidgetBox? {
    val options = AppWidgetManager.getInstance(context).getAppWidgetOptions(id)
    // launcher แจ้งเป็นช่วง: แนวตั้งคือ (กว้างน้อยสุด, สูงมากสุด) แนวนอนคือ (กว้างมากสุด, สูงน้อยสุด)
    val landscape =
        context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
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
