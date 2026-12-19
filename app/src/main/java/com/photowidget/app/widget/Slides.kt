package com.photowidget.app.widget

import android.app.PendingIntent
import android.content.Context
import android.widget.RemoteViews
import com.photowidget.app.R
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.Photo
import com.photowidget.app.data.WidgetConfig
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** ด้านยาวสุดของรูปที่วาดลงวิดเจ็ต */
private const val MAX_EDGE = 900

/**
 * ระบบยอมให้ bitmap ทั้งหมดใน RemoteViews รวมกันไม่เกิน 1.5 เท่าของจอ
 * กันไว้ส่วนหนึ่งเผื่อขนาดจอที่แอปเห็นเล็กกว่าจอจริง
 */
private const val BITMAP_BUDGET_SCREENS = 1.2

/**
 * วาดรูปทุกใบเป็น view ลูกของ ViewFlipper โดยตรง ไม่ผ่าน adapter/RemoteViewsService
 * เพราะ launcher ของ HyperOS 4 วาดรายการจาก adapter ไม่ได้ (ค้างรูปเก่า หรือขึ้นว่างทั้งที่มีรูป)
 * ขนาดรูปลดลงตามจำนวนรูป เพื่อให้รวมกันไม่เกินเพดานหน่วยความจำของวิดเจ็ต
 */
fun photoSlides(
    context: Context,
    id: Int,
    config: WidgetConfig,
    photos: List<Photo>,
    click: (position: Int) -> PendingIntent,
): List<RemoteViews> {
    val density = context.resources.displayMetrics.density

    // โหมดเต็มวิดเจ็ตใช้อัตราส่วนของกรอบจริง จึง crop ใหม่ทุกครั้งที่ลากขยาย
    val box = widgetBox(context, id) ?: WidgetBox(180f, 180f)
    val target = config.aspect.ratio ?: box.ratio
    val fitDp = minOf(box.width, box.height * target)
    val outWidth = slideWidth(context, target, fitDp * density, photos.size)
    val pxPerDp = outWidth / fitDp
    val cornerPx = if (config.aspect == Aspect.CIRCLE) outWidth / 2f else config.cornerDp * pxPerDp

    val images = ImageStore(context)
    return photos.mapIndexed { position, photo ->
        val item = RemoteViews(context.packageName, R.layout.widget_item)
        images.load(photo.file, MAX_EDGE)?.let { source ->
            item.setImageViewBitmap(
                R.id.photo,
                renderPhoto(
                    source, photo, target, outWidth,
                    cornerPx, config.borderDp * pxPerDp, config.borderColor,
                ),
            )
        }
        item.setOnClickPendingIntent(R.id.photo, click(position))
        item
    }
}

/** ความกว้าง (px) ของรูปแต่ละใบ: พอดีกรอบ แต่ไม่เกิน MAX_EDGE และไม่เกินงบหน่วยความจำ */
internal fun slideWidth(context: Context, ratio: Float, fitPx: Float, count: Int): Int {
    val maxWidth = (if (ratio >= 1f) MAX_EDGE.toFloat() else MAX_EDGE * ratio).roundToInt()
    val screen = context.resources.displayMetrics
    val budget = screen.widthPixels.toDouble() * screen.heightPixels * 4 * BITMAP_BUDGET_SCREENS
    // กว้าง w สูง w/ratio ใช้ 4 byte ต่อ pixel
    val budgetWidth = sqrt(budget / count.coerceAtLeast(1) * ratio / 4).toInt()
    val cap = minOf(maxWidth, budgetWidth)
    return fitPx.roundToInt().coerceIn(minOf(120, cap), cap)
}
