package com.photowidget.app.data

import android.content.Context
import android.net.Uri

/**
 * นำรูปที่ถูกแชร์มาต่อท้ายรูปของวิดเจ็ต (ไม่เกิน [MAX_PHOTOS])
 * คืนจำนวนรูปที่เพิ่มได้จริง
 */
fun addSharedPhotos(context: Context, widgetId: Int, uris: List<Uri>): Int {
    val store = WidgetStore(context)
    val images = ImageStore(context)
    val room = MAX_PHOTOS - store.load(widgetId).photos.size
    // รับเฉพาะ content:// กันแอปอื่นส่ง path ของไฟล์ภายในแอปเรามาให้อ่าน
    val added = uris.asSequence()
        .filter { it.scheme == "content" }
        .mapNotNull { images.import(it) }
        .take(room.coerceAtLeast(0))
        .map { Photo(it) }
        .toList()
    if (added.isNotEmpty()) {
        val config = store.load(widgetId)
        store.save(widgetId, config.copy(photos = config.photos + added))
    }
    return added.size
}
