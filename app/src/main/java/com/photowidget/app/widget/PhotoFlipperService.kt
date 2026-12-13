package com.photowidget.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.photowidget.app.R
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.Photo
import com.photowidget.app.data.WidgetConfig
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.ui.TapActivity
import kotlin.math.roundToInt

class PhotoFlipperService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory =
        PhotoFactory(
            applicationContext,
            intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0),
        )
}

private class PhotoFactory(
    private val context: Context,
    private val id: Int,
) : RemoteViewsService.RemoteViewsFactory {
    private var config = WidgetConfig()
    private var photos = emptyList<Photo>()

    override fun onCreate() = reload()
    override fun onDataSetChanged() = reload()
    override fun onDestroy() {}

    private fun reload() {
        config = WidgetStore(context).load(id)
        photos = if (config.shuffle) config.photos.shuffled() else config.photos
    }

    override fun getCount() = photos.size

    override fun getViewAt(position: Int): RemoteViews {
        val item = RemoteViews(context.packageName, R.layout.widget_item)
        val photo = photos.getOrNull(position) ?: return item
        val density = context.resources.displayMetrics.density

        // โหมดเต็มวิดเจ็ตใช้อัตราส่วนของกรอบจริง จึง crop ใหม่ทุกครั้งที่ลากขยาย
        val box = widgetBox(context, id) ?: WidgetBox(180f, 180f)
        val target = config.aspect.ratio ?: box.ratio
        val fitDp = minOf(box.width, box.height * target)

        // จำกัดขนาด bitmap ไม่ให้เกินเพดานหน่วยความจำของวิดเจ็ต
        val maxWidth = (if (target >= 1f) MAX_EDGE.toFloat() else MAX_EDGE * target).roundToInt()
        val outWidth = (fitDp * density).roundToInt().coerceIn(minOf(120, maxWidth), maxWidth)
        val pxPerDp = outWidth / fitDp

        val source = ImageStore(context).load(photo.file, MAX_EDGE) ?: return item
        item.setImageViewBitmap(
            R.id.photo,
            renderPhoto(
                source, photo, target, outWidth,
                config.cornerDp * pxPerDp, config.borderDp * pxPerDp, config.borderColor,
            ),
        )
        item.setOnClickFillInIntent(
            R.id.photo,
            Intent()
                .putExtra(TapActivity.EXTRA_PHOTO, photo.file)
                .putExtra(PhotoWidget.EXTRA_POSITION, position),
        )
        return item
    }

    override fun getLoadingView() = RemoteViews(context.packageName, R.layout.widget_item)
    override fun getViewTypeCount() = 1
    override fun getItemId(position: Int) = position.toLong()
    override fun hasStableIds() = false

    private companion object {
        const val MAX_EDGE = 900
    }
}
