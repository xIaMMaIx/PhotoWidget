package com.photowidget.app.ui

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.photowidget.app.data.ActionType
import com.photowidget.app.data.PhotoAction
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.widget.PhotoWidget

/**
 * ตัวกลางที่ไม่มีหน้าจอ: รับการแตะรูปแล้วทำ action ของรูปนั้น
 * ต้องเป็น activity เพราะ Android ไม่ให้ receiver เปิดแอปอื่นจากเบื้องหลัง
 */
class TapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle()
        finish()
    }

    private fun handle() {
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val config = WidgetStore(this).load(id)
        val file = intent.getStringExtra(EXTRA_PHOTO)
        val action = config.photos.firstOrNull { it.file == file }?.action

        if (action == null) {
            when (config.tapAction) {
                TapAction.NEXT ->
                    PhotoWidget.showNext(this, id, intent.getIntExtra(PhotoWidget.EXTRA_POSITION, -1))
                TapAction.EDIT -> edit(id)
            }
            return
        }
        val target = actionIntent(this, action)
        try {
            if (target == null) throw ActivityNotFoundException()
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, "เปิดไม่ได้ ลองตั้งค่ารูปนี้ใหม่", Toast.LENGTH_LONG).show()
            edit(id)
        }
    }

    private fun edit(id: Int) {
        startActivity(
            Intent(this, ConfigureActivity::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
        )
    }

    companion object {
        const val EXTRA_PHOTO = "photo"
    }
}

/** null ถ้าแอปปลายทางไม่มีอยู่แล้ว */
fun actionIntent(context: Context, action: PhotoAction): Intent? = when (action.type) {
    ActionType.APP -> context.packageManager.getLaunchIntentForPackage(action.value)
    ActionType.LINK -> Intent(Intent.ACTION_VIEW, Uri.parse(normalizeLink(action.value)))
    // เปิดหน้าโทร/ข้อความพร้อมเบอร์ ผู้ใช้กดยืนยันเอง จึงไม่ต้องขอสิทธิ์
    ActionType.DIAL -> Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", action.value, null))
    ActionType.SMS -> Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", action.value, null))
}

/** พิมพ์แค่ "example.com" ก็ได้ */
fun normalizeLink(text: String): String {
    val link = text.trim()
    return if (Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:").containsMatchIn(link)) link else "https://$link"
}
