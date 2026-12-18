package com.photowidget.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.RemoteViews
import java.util.concurrent.Executors
import com.photowidget.app.R
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.WidgetConfig
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.ui.ConfigureActivity
import com.photowidget.app.ui.TapActivity

/** ชื่อคลาสคงเป็น SquareWidget เพื่อให้วิดเจ็ตที่วางไว้จากเวอร์ชันก่อนไม่หาย */
class SquareWidget : PhotoWidget()

val widgetProvider = SquareWidget::class.java

fun widgetComponent(context: Context) = ComponentName(context, widgetProvider)

/** false ถ้า id นี้ไม่ใช่วิดเจ็ตของแอปเรา */
fun isOurWidget(context: Context, id: Int): Boolean =
    AppWidgetManager.getInstance(context).getAppWidgetInfo(id)?.provider == widgetComponent(context)

abstract class PhotoWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val app = context.applicationContext
        worker.execute {
            try {
                ids.forEach { update(app, it) }
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) {
        // ระหว่างลากขยาย launcher ส่งขนาดมาติดกันหลายครั้ง วาดรอบเดียวเมื่อขนาดนิ่งแล้ว
        val generation = (settleGeneration[id] ?: 0) + 1
        settleGeneration[id] = generation
        val pending = goAsync()
        val app = context.applicationContext
        settleHandler.postDelayed({
            if (settleGeneration[id] != generation) {
                pending.finish()
                return@postDelayed
            }
            worker.execute {
                try {
                    update(app, id)
                } finally {
                    pending.finish()
                }
            }
        }, SETTLE_MS)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = WidgetStore(context)
        ids.forEach { id ->
            ImageStore(context).delete(store.load(id).photos.map { it.file })
            store.delete(id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_NEXT) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        if (id != 0) showNext(context, id, intent.getIntExtra(EXTRA_POSITION, -1))
    }

    companion object {
        private const val ACTION_NEXT = "com.photowidget.app.NEXT"

        /** ลำดับของรูปที่ถูกแตะ */
        const val EXTRA_POSITION = "position"

        /** รอให้ขนาดนิ่งก่อนวาด (หน่วย ms) */
        private const val SETTLE_MS = 400L
        private val settleHandler = Handler(Looper.getMainLooper())
        private val settleGeneration = mutableMapOf<Int, Int>()

        /** วาดวิดเจ็ตทีละงานตามลำดับ ไม่ให้ผลของการวาดครั้งก่อนมาทับครั้งหลัง */
        private val worker = Executors.newSingleThreadExecutor()

        /** อัปเดตในเบื้องหลัง สำหรับเรียกจากหน้าจอ เพราะการวาดรูปหลายใบใช้เวลา */
        fun updateLater(context: Context, id: Int) {
            val app = context.applicationContext
            worker.execute { update(app, id) }
        }

        fun layoutFor(config: WidgetConfig): Int {
            if (config.photos.size < 2) return R.layout.widget_manual
            return when (config.intervalSec) {
                5 -> R.layout.widget_5s
                15 -> R.layout.widget_15s
                30 -> R.layout.widget_30s
                60 -> R.layout.widget_1m
                300 -> R.layout.widget_5m
                else -> R.layout.widget_manual
            }
        }

        /**
         * ระบุรูปถัดไปแบบตายตัว ไม่ใช้ showNext เพราะ launcher อาจ apply คำสั่งเดิมซ้ำ
         * ตอนดึง view ใหม่ ทำให้แตะแล้วรูปเปลี่ยนแค่ครั้งเว้นครั้ง
         */
        fun showNext(context: Context, id: Int, current: Int) {
            val config = WidgetStore(context).load(id)
            if (current < 0 || config.photos.size < 2) return
            val views = RemoteViews(context.packageName, layoutFor(config))
            views.setDisplayedChild(R.id.flipper, (current + 1) % config.photos.size)
            AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id, views)
        }

        fun update(context: Context, id: Int) {
            if (!isOurWidget(context, id)) return
            AppWidgetManager.getInstance(context).updateAppWidget(id, buildViews(context, id))
        }

        /** หน้าตาทั้งหมดของวิดเจ็ต: รูปทุกใบอยู่ใน RemoteViews เดียว */
        fun buildViews(context: Context, id: Int): RemoteViews {
            val config = WidgetStore(context).load(id)
            if (config.photos.isEmpty()) {
                val views = RemoteViews(context.packageName, R.layout.widget_empty)
                views.setOnClickPendingIntent(R.id.root, editIntent(context, id))
                return views
            }

            val views = RemoteViews(context.packageName, layoutFor(config))
            val photos = if (config.shuffle) config.photos.shuffled() else config.photos
            // shortcut ผ่าน TapActivity ซึ่งรับมือกรณีแอปปลายทางถูกลบไปแล้ว
            val slides = photoSlides(context, id, config, photos) { position ->
                when (config.tapAction) {
                    TapAction.SHORTCUT -> tapIntent(context, id)
                    TapAction.EDIT -> editIntent(context, id)
                    TapAction.NEXT -> nextIntent(context, id, position)
                }
            }
            views.removeAllViews(R.id.flipper)
            slides.forEach { views.addView(R.id.flipper, it) }
            return views
        }

        private fun nextIntent(context: Context, id: Int, position: Int): PendingIntent {
            val intent = Intent(context, widgetProvider)
                .setAction(ACTION_NEXT)
                .setData(Uri.parse("photowidget://next/$id/$position"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(EXTRA_POSITION, position)
            return PendingIntent.getBroadcast(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun tapIntent(context: Context, id: Int): PendingIntent {
            val intent = Intent(context, TapActivity::class.java)
                .setData(Uri.parse("photowidget://tap/$id"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }

        private fun editIntent(context: Context, id: Int): PendingIntent {
            val intent = Intent(context, ConfigureActivity::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setData(Uri.parse("photowidget://edit/$id"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
