package com.photowidget.app.ui

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.photowidget.app.data.BackupManager
import com.photowidget.app.data.ImageStore
import com.photowidget.app.data.ImportedBackup
import com.photowidget.app.data.Photo
import com.photowidget.app.data.WidgetStore
import com.photowidget.app.widget.PhotoWidget
import com.photowidget.app.widget.widgetComponent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class PlacedWidget(val id: Int, val aspect: String, val count: Int, val cover: Photo?)

internal fun placedWidgets(context: Context): List<PlacedWidget> {
    val store = WidgetStore(context)
    return AppWidgetManager.getInstance(context).getAppWidgetIds(widgetComponent(context)).map { id ->
        val config = store.load(id)
        PlacedWidget(id, config.aspect.label, config.photos.size, config.photos.firstOrNull())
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
    var pendingBackup by remember { mutableStateOf<ImportedBackup?>(null) }
    var backupBusy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/zip")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        lifecycleScope.launch {
            val ids = placedWidgets(applicationContext).map { it.id }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        BackupManager.exportBackup(applicationContext, out, ids)
                    } ?: error("cannot open output stream")
                }
            }
            backupBusy = false
            val msg = result.fold(
                onSuccess = { "สำรอง $it วิดเจ็ตแล้ว" },
                onFailure = { "สำรองไม่สำเร็จ: ${it.message}" },
            )
            Toast.makeText(this@MainScreen, msg, Toast.LENGTH_SHORT).show()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        backupBusy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        BackupManager.readBackup(applicationContext, input)
                    } ?: error("cannot open input stream")
                }
            }
            backupBusy = false
            result.fold(
                onSuccess = { backup ->
                    if (backup.widgets.isEmpty()) {
                        BackupManager.discard(backup)
                        Toast.makeText(this@MainScreen, "ไฟล์สำรองไม่มีวิดเจ็ต", Toast.LENGTH_SHORT).show()
                    } else {
                        widgets = placedWidgets(this@MainScreen)
                        pendingBackup = backup
                    }
                },
                onFailure = {
                    Toast.makeText(this@MainScreen, "นำเข้าไม่สำเร็จ: ${it.message}", Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    LifecycleResumeEffect(Unit) {
        widgets = placedWidgets(this@MainScreen)
        onPauseOrDispose {}
    }
    val canPin = AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported

    Scaffold(
        topBar = { TopAppBar(title = { Text("Photo Widget") }, expandedHeight = 48.dp) },
        floatingActionButton = {
            if (canPin) AddButton { pin(this@MainScreen) }
        },
    ) { padding ->
        // มือถือได้ 2 คอลัมน์ จอกว้างได้มากกว่านั้น ส่วนอื่นนอกจากวิดเจ็ตกินเต็มแถว
        val fullRow: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
        LazyVerticalGrid(
            GridCells.Adaptive(160.dp),
            Modifier.padding(padding).fillMaxSize(),
            // เว้นล่างไว้ให้เลื่อนของชิ้นสุดท้ายพ้นปุ่ม + ได้
            contentPadding = PaddingValues(start = 12.dp, top = 6.dp, end = 12.dp, bottom = 108.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (!canPin) item(span = fullRow) {
                Text("กดค้างที่หน้าจอหลัก → วิดเจ็ต → Photo Widget")
            }
            item(span = fullRow) { Heading("วิดเจ็ตของฉัน") }
            if (widgets.isEmpty()) {
                item(span = fullRow) { Text("ยังไม่มีวิดเจ็ตบนหน้าจอ") }
            }
            items(widgets, key = { it.id }) { widget ->
                Box(Modifier.animateItem()) {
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
            item(span = fullRow) {
                Column {
                    Heading("ธีม")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ThemeMode.entries.forEach {
                            SpringChip(it == mode, it.label) { onMode(it) }
                        }
                    }
                }
            }
            item(span = fullRow) {
                Column {
                    Heading("สำรองและกู้คืน")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = !backupBusy && widgets.isNotEmpty(),
                            onClick = { exportLauncher.launch("photowidget-backup.zip") },
                        ) { Text("สำรองข้อมูล (.zip)") }
                        OutlinedButton(
                            enabled = !backupBusy,
                            onClick = { importLauncher.launch(arrayOf("application/zip")) },
                        ) { Text("กู้คืนข้อมูล") }
                    }
                    Text(
                        "สำรองข้ามเครื่องและข้ามคีย์เซ็นแอปได้ หลังนำเข้าจะให้จับคู่กับวิดเจ็ตที่วางอยู่บนหน้าจอ",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }
    }

    pendingBackup?.let { backup ->
        val mapping = remember(backup) {
            mutableStateMapOf<Int, Int>().apply {
                widgets.forEachIndexed { idx, w ->
                    if (idx < backup.widgets.size) put(w.id, idx)
                }
            }
        }
        var pickerForTarget by remember(backup) { mutableStateOf<Int?>(null) }
        AlertDialog(
            onDismissRequest = {
                BackupManager.discard(backup)
                pendingBackup = null
            },
            title = { Text("จับคู่วิดเจ็ตที่นำเข้า") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (widgets.isEmpty()) {
                        Text("ยังไม่มีวิดเจ็ตบนหน้าจอ กรุณาวางวิดเจ็ต Photo Widget ก่อนแล้วกู้คืนอีกครั้ง")
                    } else {
                        Text(
                            "พบ ${backup.widgets.size} ชุดการตั้งค่า เลือกชุดที่จะใส่ให้แต่ละวิดเจ็ตบนหน้าจอ",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        widgets.forEach { target ->
                            val pickedIndex = mapping[target.id]
                            val picked = pickedIndex?.let { backup.widgets.getOrNull(it) }
                            Box {
                                OutlinedButton(
                                    onClick = { pickerForTarget = target.id },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    val targetLabel = "วิดเจ็ต #${target.id} (${target.count} รูป)"
                                    val pickedLabel = picked?.let {
                                        "ชุด ${pickedIndex + 1}: ${it.config.photos.size} รูป (${it.config.aspect.label})"
                                    } ?: "ข้าม"
                                    Text("$targetLabel ← $pickedLabel")
                                }
                                DropdownMenu(
                                    expanded = pickerForTarget == target.id,
                                    onDismissRequest = { pickerForTarget = null },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text("ข้าม") },
                                        onClick = {
                                            mapping.remove(target.id)
                                            pickerForTarget = null
                                        },
                                    )
                                    backup.widgets.forEachIndexed { idx, item ->
                                        DropdownMenuItem(
                                            text = { Text("ชุด ${idx + 1}: ${item.config.photos.size} รูป · ${item.config.aspect.label}") },
                                            onClick = {
                                                mapping[target.id] = idx
                                                pickerForTarget = null
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = mapping.isNotEmpty() && !backupBusy,
                    onClick = {
                        val chosen = mapping.toMap()
                        pendingBackup = null
                        backupBusy = true
                        lifecycleScope.launch {
                            val count = withContext(Dispatchers.IO) {
                                BackupManager.applyMapping(applicationContext, backup, chosen)
                            }
                            backupBusy = false
                            widgets = placedWidgets(this@MainScreen)
                            Toast.makeText(this@MainScreen, "กู้คืน $count วิดเจ็ตแล้ว", Toast.LENGTH_SHORT).show()
                        }
                    },
                ) { Text("กู้คืน") }
            },
            dismissButton = {
                TextButton(onClick = {
                    BackupManager.discard(backup)
                    pendingBackup = null
                }) { Text("ยกเลิก") }
            },
        )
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

private val AddGray = Color(0xFF6B7280)

/** ปุ่ม + ลอย: เด้งโผล่ตอนเปิด แล้วกระโดดพร้อมหมุนหนึ่งครั้งทุกครั้งที่กลับเข้าหน้านี้ */
@Composable
private fun ComponentActivity.AddButton(onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val show = remember { Animatable(0f) }
    val hop = remember { Animatable(0f) }
    val turn = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // รอให้หน้าจอเปิดเสร็จก่อน จะได้เห็นการขยับ
            delay(250)
            launch { show.animateTo(1f, springy(.45f, .5f)) }
            launch { hop.animateTo(0f, springy(.5f, .35f), initialVelocity = -260f) }
            // เครื่องหมาย + หมุน 90 องศาแล้วหน้าตาเหมือนเดิม จึงเริ่มจากศูนย์ใหม่ได้
            turn.snapTo(0f)
            turn.animateTo(90f, springy(.6f, .5f))
        }
    }
    FloatingActionButton(
        onClick = onClick,
        modifier = Modifier
            .padding(end = 14.dp, bottom = 14.dp)
            .graphicsLayer {
                scaleX = show.value
                scaleY = show.value
                translationY = hop.value.dp.toPx()
            }
            .swells(source, .12f)
            .size(64.dp)
            .semantics { contentDescription = "เพิ่มวิดเจ็ต" },
        shape = CircleShape,
        containerColor = AddGray,
        contentColor = Color.White,
        interactionSource = source,
    ) {
        Text("+", Modifier.graphicsLayer { rotationZ = turn.value }, style = MaterialTheme.typography.headlineLarge)
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, Modifier.padding(vertical = 3.dp), style = MaterialTheme.typography.titleMedium)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ComponentActivity.WidgetRow(
    widget: PlacedWidget,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val cover by produceState<ImageBitmap?>(null, widget.cover?.file) {
        value = widget.cover?.file?.let { name ->
            withContext(Dispatchers.IO) {
                ImageStore(applicationContext).load(name, 200)?.asImageBitmap()
            }
        }
    }
    val source = remember { MutableInteractionSource() }
    Card(
        modifier = Modifier
            .swells(source, .02f)
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(source, LocalIndication.current, onClick = onClick, onLongClick = onLongClick),
    ) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val box = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
            val image = cover
            if (image != null) {
                Image(image, null, box.checkerboard(6.dp).flipped(widget.cover), contentScale = ContentScale.Crop)
            } else {
                Box(box.background(MaterialTheme.colorScheme.surface))
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text("${widget.count} รูป")
                Text(
                    widget.aspect,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}
