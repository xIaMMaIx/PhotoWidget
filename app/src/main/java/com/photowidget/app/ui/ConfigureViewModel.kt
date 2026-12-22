package com.photowidget.app.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.MAX_PHOTOS
import com.photowidget.app.data.Photo
import com.photowidget.app.data.WidgetConfig
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.widget.PhotoWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ConfigureViewModel(app: Application) : AndroidViewModel(app) {
    private val images = ImageStore(app)
    private val store = WidgetStore(app)
    private var widgetId = 0
    private var original = WidgetConfig()
    private val imported = mutableSetOf<String>()
    private var importedCount by mutableIntStateOf(0)
    private var saved = false

    var config by mutableStateOf(WidgetConfig())
        private set
    val originalBorderColor: Int
        get() = original.borderColor
    val hasUnsavedChanges: Boolean
        get() = config != original || importedCount > 0
    var selected by mutableIntStateOf(0)
    var importing by mutableStateOf(false)
        private set
    var failed by mutableIntStateOf(0)
        private set
    val bitmaps = mutableStateMapOf<String, ImageBitmap>()

    fun start(id: Int) {
        if (widgetId != 0) return
        widgetId = id
        original = store.load(id)
        config = original
        viewModelScope.launch { original.photos.forEach { loadBitmap(it.file) } }
    }

    fun update(change: (WidgetConfig) -> WidgetConfig) {
        config = change(config)
    }

    fun add(uris: List<Uri>) {
        if (uris.isEmpty() || importing) return
        importing = true
        viewModelScope.launch {
            failed = 0
            val firstNew = config.photos.size
            for (uri in uris.take(MAX_PHOTOS - firstNew)) {
                val name = withContext(Dispatchers.IO) { images.import(uri) }
                if (name == null) {
                    failed++
                    continue
                }
                imported += name
                importedCount = imported.size
                loadBitmap(name)
                config = config.copy(photos = config.photos + Photo(name))
            }
            if (config.photos.size > firstNew) selected = firstNew
            importing = false
        }
    }

    private suspend fun loadBitmap(name: String) {
        val bitmap = withContext(Dispatchers.IO) { images.load(name, 800) }
        if (bitmap != null) bitmaps[name] = bitmap.asImageBitmap()
    }

    fun editSelected(change: (Photo) -> Photo) {
        config = config.copy(
            photos = config.photos.mapIndexed { i, p -> if (i == selected) change(p) else p },
        )
    }

    fun removeSelected() {
        if (importing) return
        config = config.copy(photos = config.photos.filterIndexed { i, _ -> i != selected })
        selected = selected.coerceIn(0, maxOf(0, config.photos.lastIndex))
    }

    fun moveSelected(step: Int) {
        if (importing) return
        val target = selected + step
        if (target !in config.photos.indices) return
        val list = config.photos.toMutableList()
        list.add(target, list.removeAt(selected))
        config = config.copy(photos = list)
        selected = target
    }

    fun save() {
        // รูปที่ถูกแชร์เข้ามาระหว่างเปิดหน้านี้อยู่ ต้องไม่ถูกเขียนทับหาย
        val shared = store.load(widgetId).photos.filter { p -> original.photos.none { it.file == p.file } }
        config = config.copy(photos = (config.photos + shared).take(MAX_PHOTOS))
        // shortcut ที่ยังกรอกไม่ครบถือว่าไม่ได้ตั้ง
        if (config.shortcut?.value?.isBlank() == true) config = config.copy(shortcut = null)
        store.save(widgetId, config)
        val app = getApplication<Application>()
        if (config.borderDp > 0) RecentBorderColors.record(app, config.borderColor)
        val used = config.photos.map { it.file }.toSet()
        val unused = (original.photos.map { it.file } + imported).filter { it !in used }
        saved = true
        // ถ้าแก้แค่ shortcut (โดยไม่ได้เปลี่ยนโหมดการแตะ) ไม่ต้องวาดวิดเจ็ตใหม่ เพราะ TapActivity อ่านค่าจาก store เอง
        // แต่ถ้ากดบันทึกโดยไม่แก้อะไรเลยให้วาดใหม่ตามเดิม เผื่อใช้กู้ตอน launcher ค้างภาพเก่า
        val onlyShortcutChanged = shared.isEmpty() &&
            config != original &&
            config.tapAction == original.tapAction &&
            config.copy(shortcut = original.shortcut) == original
        if (!onlyShortcutChanged) {
            PhotoWidget.updateThenDelete(app, widgetId, unused, afterClose = true)
        } else {
            PhotoWidget.deleteFilesLater(app, unused)
        }
    }

    /** ออกโดยไม่บันทึก: ลบรูปที่เพิ่งนำเข้า */
    override fun onCleared() {
        if (!saved) images.delete(imported)
    }
}
