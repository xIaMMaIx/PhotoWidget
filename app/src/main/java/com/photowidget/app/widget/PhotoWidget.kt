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
            positions(context).edit().remove(id.toString()).apply()
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_NEXT) return super.onReceive(context, intent)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        if (id != 0) showNext(context, id)
    }

    companion object {
        private const val ACTION_NEXT = "com.photowidget.app.NEXT"

        /** รอให้ขนาดนิ่งก่อนวาด (หน่วย ms) */
        private const val SETTLE_MS = 400L
        /** รอให้ launcher วาดเสร็จก่อนส่งคำสั่งให้เริ่มสลับ (หน่วย ms) */
        private const val NUDGE_MS = 500L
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
         * แอปจำเองว่ารูปไหนแสดงอยู่ ไม่เชื่อลำดับที่ติดมากับการแตะ เพราะ launcher ของ HyperOS 4
         * ส่ง click ของรูปเก่ามาหลังวนครบรอบ ทำให้แตะแล้ววนอยู่แค่ 2 รูป
         */
        fun showNext(context: Context, id: Int) {
            val config = WidgetStore(context).load(id)
            if (config.photos.size < 2) return
            val next = (shownPhoto(context, id) + 1) % config.photos.size
            setShownPhoto(context, id, next)
            if (!flips(config)) {
                // แบบไม่สลับเองมีรูปเดียวในวิดเจ็ต จึงวาดรูปถัดไปใหม่ทั้งหมด
                update(context, id)
                return
            }
            // ระบุรูปแบบตายตัว กันไม่ให้ launcher ที่ apply คำสั่งเดิมซ้ำเลื่อนรูปเกิน
            val views = RemoteViews(context.packageName, layoutFor(config))
            views.setDisplayedChild(R.id.flipper, next)
            AppWidgetManager.getInstance(context).partiallyUpdateAppWidget(id, views)
        }

        private fun flips(config: WidgetConfig) = layoutFor(config) != R.layout.widget_manual

        private fun positions(context: Context) =
            context.getSharedPreferences("shown_photo", Context.MODE_PRIVATE)

        fun shownPhoto(context: Context, id: Int): Int = positions(context).getInt(id.toString(), 0)

        private fun setShownPhoto(context: Context, id: Int, position: Int) {
            positions(context).edit().putInt(id.toString(), position).apply()
        }

        fun update(context: Context, id: Int) {
            if (!isOurWidget(context, id)) return
            val manager = AppWidgetManager.getInstance(context)
            manager.updateAppWidget(id, buildViews(context, id))
            val config = WidgetStore(context).load(id)
            if (config.photos.size < 2 || !flips(config)) return
            /*
             * launcher ของ HyperOS 4 ใช้ ViewFlipper ตัวเดิมต่อ ถ้าเดิมไม่สลับเอง ก็จะยังไม่สลับ
             * จนกว่าจะได้คำสั่งแบบเดียวกับการแตะ จึงส่งคำสั่งนั้นตามไปหลังวาดเสร็จ
             */
            val nudge = RemoteViews(context.packageName, layoutFor(config))
            nudge.setDisplayedChild(R.id.flipper, 0)
            settleHandler.postDelayed({ manager.partiallyUpdateAppWidget(id, nudge) }, NUDGE_MS)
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
            // แบบไม่สลับเองวาดใหม่ทุกครั้งที่แตะ ถ้าสุ่มด้วยจะได้รูปซ้ำและวนไม่ครบ จึงไม่สุ่ม
            val ordered = if (config.shuffle && flips(config)) config.photos.shuffled() else config.photos
            /*
             * launcher ของ HyperOS 4 อาจใช้ ViewFlipper ตัวเดิมต่อตอนเปลี่ยน layout และ RemoteViews
             * สั่งหยุดสลับไม่ได้ จึงตั้งช่วงเวลาเองทุกครั้ง และแบบไม่สลับเองใส่แค่รูปที่แสดงอยู่รูปเดียว
             */
            val photos = if (flips(config)) {
                // วาดใหม่ทั้งหมด ViewFlipper กลับไปเริ่มที่รูปแรก
                setShownPhoto(context, id, 0)
                views.setInt(R.id.flipper, "setFlipInterval", config.intervalSec * 1000)
                ordered
            } else {
                views.setInt(R.id.flipper, "setFlipInterval", Int.MAX_VALUE)
                listOf(ordered[shownPhoto(context, id) % ordered.size])
            }
            // shortcut ผ่าน TapActivity ซึ่งรับมือกรณีแอปปลายทางถูกลบไปแล้ว
            val slides = photoSlides(context, id, config, photos) { _ ->
                when (config.tapAction) {
                    TapAction.SHORTCUT -> tapIntent(context, id)
                    TapAction.EDIT -> editIntent(context, id)
                    TapAction.NEXT -> nextIntent(context, id)
                }
            }
            views.removeAllViews(R.id.flipper)
            slides.forEach { views.addView(R.id.flipper, it) }
            return views
        }

        private fun nextIntent(context: Context, id: Int): PendingIntent {
            val intent = Intent(context, widgetProvider)
                .setAction(ACTION_NEXT)
                .setData(Uri.parse("photowidget://next/$id"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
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
