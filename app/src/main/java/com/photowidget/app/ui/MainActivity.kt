package com.photowidget.app.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.widget.PhotoWidget
import com.photowidget.app.widget.widgetComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class PlacedWidget(val id: Int, val aspect: String, val count: Int, val cover: String?)

internal fun placedWidgets(context: Context): List<PlacedWidget> {
    val store = WidgetStore(context)
    return AppWidgetManager.getInstance(context).getAppWidgetIds(widgetComponent(context)).map { id ->
        val config = store.load(id)
        PlacedWidget(id, config.aspect.label, config.photos.size, config.photos.firstOrNull()?.file)
    }
}

/** คัดลอกหน้าตาจาก [sourceId] ไปยังวิดเจ็ตปลายทางทุกตัว แล้ววาดปลายทางใหม่ */
internal fun copyStyleToWidgets(context: Context, sourceId: Int, targetIds: List<Int>): Int {
    val store = WidgetStore(context)
    val source = store.load(sourceId)
    var copied = 0
    for (targetId in targetIds) {
        if (targetId == sourceId) continue
        val target = store.load(targetId)
        store.save(targetId, target.copyStyleFrom(source))
        PhotoWidget.updateLater(context, targetId)
        copied++
    }
    return copied
}

private fun pin(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    // ระบบจะเติม EXTRA_APPWIDGET_ID ให้เมื่อวางสำเร็จ จึงต้องเป็น mutable
    val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
    val configure = PendingIntent.getActivity(
        context,
        0,
        Intent(context, ConfigureActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or flag,
    )
    manager.requestPinAppWidget(widgetComponent(context), null, configure)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch(Dispatchers.IO) {
            ImageStore(applicationContext).deleteOrphans(WidgetStore(applicationContext).referencedFiles())
        }
        setContent {
            var mode by remember { mutableStateOf(ThemePrefs.load(this)) }
            AppTheme(mode) {
                MainScreen(mode) {
                    mode = it
                    ThemePrefs.save(this, it)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun ComponentActivity.MainScreen(mode: ThemeMode, onMode: (ThemeMode) -> Unit) {
    var widgets by remember { mutableStateOf(emptyList<PlacedWidget>()) }
    var menuForId by remember { mutableStateOf<Int?>(null) }
    var copyFromId by remember { mutableStateOf<Int?>(null) }
    LifecycleResumeEffect(Unit) {
        widgets = placedWidgets(this@MainScreen)
        onPauseOrDispose {}
    }
    val canPin = AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported

    Scaffold(topBar = { TopAppBar(title = { Text("Photo Widget") }) }) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                if (canPin) {
                    OutlinedButton(onClick = { pin(this@MainScreen) }) { Text("+ เพิ่มวิดเจ็ต") }
                } else {
                    Text("กดค้างที่หน้าจอหลัก → วิดเจ็ต → Photo Widget")
                }
            }
            item { Heading("วิดเจ็ตของฉัน") }
            if (widgets.isEmpty()) {
                item { Text("ยังไม่มีวิดเจ็ตบนหน้าจอ") }
            }
            items(widgets, key = { it.id }) { widget ->
                Box {
                    WidgetRow(
                        widget = widget,
                        onLongClick = if (widgets.size > 1) { { menuForId = widget.id } } else null,
                    ) {
                        startActivity(
                            Intent(this@MainScreen, ConfigureActivity::class.java)
                                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widget.id),
                        )
                    }
                    DropdownMenu(
                        expanded = menuForId == widget.id,
                        onDismissRequest = { menuForId = null },
                    ) {
                        DropdownMenuItem(
                            text = { Text("คัดลอกหน้าตาไป...") },
                            onClick = {
                                menuForId = null
                                copyFromId = widget.id
                            },
                        )
                    }
                }
            }
            item {
                Heading("ธีม")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach {
                        FilterChip(selected = it == mode, onClick = { onMode(it) }, label = { Text(it.label) })
                    }
                }
            }
        }
    }

    copyFromId?.let { sourceId ->
        val targets = widgets.filter { it.id != sourceId }
        val checked = remember(sourceId) { mutableStateListOf<Int>() }
        AlertDialog(
            onDismissRequest = { copyFromId = null },
            title = { Text("คัดลอกหน้าตาไปที่") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "จะคัดลอกกรอบรูป มุมโค้ง ขอบ สีขอบ ระยะขอบ และเวลาสลับรูป (ไม่คัดลอกรูปและ shortcut)",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    targets.forEach { target ->
                        val isChecked = target.id in checked
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .combinedClickable(onClick = {
                                    if (isChecked) checked.remove(target.id) else checked.add(target.id)
                                })
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { on ->
                                    if (on) {
                                        if (target.id !in checked) checked.add(target.id)
                                    } else {
                                        checked.remove(target.id)
                                    }
                                },
                            )
                            Text("${target.count} รูป · กรอบรูป: ${target.aspect}")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = checked.isNotEmpty(),
                    onClick = {
                        val n = copyStyleToWidgets(applicationContext, sourceId, checked.toList())
                        widgets = placedWidgets(this@MainScreen)
                        Toast.makeText(this@MainScreen, "คัดลอกไป $n วิดเจ็ตแล้ว", Toast.LENGTH_SHORT).show()
                        copyFromId = null
                    },
                ) { Text("คัดลอก") }
            },
            dismissButton = {
                TextButton(onClick = { copyFromId = null }) { Text("ยกเลิก") }
            },
        )
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(vertical = 8.dp), style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComponentActivity.WidgetRow(
    widget: PlacedWidget,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cover by produceState<ImageBitmap?>(null, widget.cover) {
        value = widget.cover?.let { name ->
            withContext(Dispatchers.IO) {
                ImageStore(applicationContext).load(name, 200)?.asImageBitmap()
            }
        }
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val box = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
            val image = cover
            if (image != null) {
                Image(image, null, box.checkerboard(6.dp), contentScale = ContentScale.Crop)
            } else {
                Box(box.background(MaterialTheme.colorScheme.surface))
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text("${widget.count} รูป")
                Text("กรอบรูป: ${widget.aspect}", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
