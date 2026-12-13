package com.photowidget.app.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import com.photowidget.app.data.MAX_PHOTOS
import com.photowidget.app.data.addSharedPhotos
import com.photowidget.app.widget.PhotoWidget
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** ปลายทางของเมนู "แชร์" ในแกลเลอรี: เลือกว่าจะเพิ่มรูปเข้าวิดเจ็ตไหน */
class ShareActivity : ComponentActivity() {
    private var busy by mutableStateOf(false)

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = sharedUris(intent)
        if (uris.isEmpty()) {
            finish()
            return
        }
        val widgets = placedWidgets(this)
        setContent {
            AppTheme(ThemePrefs.load(this)) {
                Scaffold(topBar = { TopAppBar(title = { Text("เพิ่ม ${uris.size} รูปเข้าวิดเจ็ต") }) }) { padding ->
                    LazyColumn(
                        Modifier.padding(padding).fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (busy) item { LinearProgressIndicator() }
                        if (widgets.isEmpty()) {
                            item { Text("ยังไม่มีวิดเจ็ตบนหน้าจอ วางวิดเจ็ต Photo Widget ก่อน แล้วแชร์อีกครั้ง") }
                        }
                        items(widgets, key = { it.id }) { widget ->
                            WidgetRow(widget) {
                                if (widget.count >= MAX_PHOTOS) {
                                    toast("วิดเจ็ตนี้มีครบ $MAX_PHOTOS รูปแล้ว")
                                } else {
                                    add(widget.id, uris)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun add(widgetId: Int, uris: List<Uri>) {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            // นำเข้าจนจบแม้ผู้ใช้กดย้อนกลับ จะได้ไม่เหลือไฟล์ค้างครึ่งๆ
            val added = withContext(Dispatchers.IO + NonCancellable) {
                addSharedPhotos(applicationContext, widgetId, uris).also {
                    PhotoWidget.update(applicationContext, widgetId)
                }
            }
            val skipped = uris.size - added
            toast(if (skipped == 0) "เพิ่มแล้ว $added รูป" else "เพิ่มแล้ว $added รูป ข้าม $skipped รูป")
            finish()
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private fun sharedUris(intent: Intent): List<Uri> = when (intent.action) {
        Intent.ACTION_SEND -> listOfNotNull(
            IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java),
        )
        Intent.ACTION_SEND_MULTIPLE ->
            IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                .orEmpty()
        else -> emptyList()
    }
}
