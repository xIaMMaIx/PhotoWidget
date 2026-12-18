package com.photowidget.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.RemoteViews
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
        ids.forEach { update(context, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        id: Int,
        options: Bundle,
    ) {
        update(context, id)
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

        /** ลำดับ (ใน adapter) ของรูปที่ถูกแตะ */
        const val EXTRA_POSITION = "position"

        private const val EXTRA_REVISION = "revision"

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
            val manager = AppWidgetManager.getInstance(context)
            if (!isOurWidget(context, id)) return
            val config = WidgetStore(context).load(id)

            if (config.photos.isEmpty()) {
                val views = RemoteViews(context.packageName, R.layout.widget_empty)
                views.setOnClickPendingIntent(R.id.root, editIntent(context, id))
                manager.updateAppWidget(id, views)
                return
            }

            val views = RemoteViews(context.packageName, layoutFor(config))
            val adapter = Intent(context, PhotoFlipperService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                // Android 15+ (เช่น HyperOS 4) แคชรายการรูปตาม intent และไม่สน
                // notifyAppWidgetViewDataChanged จึงต้องให้ intent เปลี่ยนทุกครั้งที่อัปเดต
                // ไม่งั้นลากขยายหรือแก้ไขแล้ววิดเจ็ตยังแสดงรูปเดิม
                .putExtra(EXTRA_REVISION, SystemClock.elapsedRealtimeNanos())
            // data ต้องไม่ซ้ำกัน ไม่งั้นระบบจะใช้ factory ร่วมกันระหว่างวิดเจ็ต
            adapter.data = Uri.parse(adapter.toUri(Intent.URI_INTENT_SCHEME))
            @Suppress("DEPRECATION")
            views.setRemoteAdapter(R.id.flipper, adapter)

            // shortcut ผ่าน TapActivity ซึ่งรับมือกรณีแอปปลายทางถูกลบไปแล้ว
            val tap = when (config.tapAction) {
                TapAction.SHORTCUT -> tapIntent(context, id)
                TapAction.EDIT -> editIntent(context, id, mutable = true)
                TapAction.NEXT -> PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, widgetProvider)
                        .setAction(ACTION_NEXT)
                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag(),
                )
            }
            views.setPendingIntentTemplate(R.id.flipper, tap)

            manager.updateAppWidget(id, views)
            @Suppress("DEPRECATION")
            manager.notifyAppWidgetViewDataChanged(id, R.id.flipper)
        }

        private fun tapIntent(context: Context, id: Int): PendingIntent {
            val intent = Intent(context, TapActivity::class.java)
                .setData(Uri.parse("photowidget://tap/$id"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            return PendingIntent.getActivity(
                context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutableFlag(),
            )
        }

        private fun mutableFlag() =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0

        private fun editIntent(context: Context, id: Int, mutable: Boolean = false): PendingIntent {
            val intent = Intent(context, ConfigureActivity::class.java)
                .setAction(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE)
                .setData(Uri.parse("photowidget://edit/$id"))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            val flag = if (mutable) mutableFlag() else PendingIntent.FLAG_IMMUTABLE
            // คนละ request code ระหว่างแบบ mutable กับ immutable
            val requestCode = if (mutable) -id else id
            return PendingIntent.getActivity(
                context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or flag,
            )
        }
    }
}
