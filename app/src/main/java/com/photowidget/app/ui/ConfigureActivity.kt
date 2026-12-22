package com.photowidget.app.ui

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.activity.viewModels
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.MAX_PHOTOS
import com.photowidget.app.data.MAX_ZOOM
import com.photowidget.app.data.Photo
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.cropRect
import com.photowidget.app.widget.isOurWidget
import com.photowidget.app.widget.widgetBox
import kotlin.math.roundToInt

class ConfigureActivity : ComponentActivity() {
    private val model: ConfigureViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, 0)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        if (!isOurWidget(this, id)) {
            finish()
            return
        }
        model.start(id)
        setContent {
            var confirmExit by remember { mutableStateOf(false) }
            val saveAndClose = {
                model.save()
                setResult(RESULT_OK, result)
                finish()
            }
            BackHandler(enabled = model.hasUnsavedChanges) { confirmExit = true }
            AppTheme(ThemePrefs.load(this)) {
                ConfigureScreen(model, id, saveAndClose)
                if (confirmExit) {
                    AlertDialog(
                        onDismissRequest = { confirmExit = false },
                        title = { Text("ยังไม่ได้บันทึกการแก้ไข") },
                        text = { Text("ต้องการบันทึกก่อนออกหรือไม่") },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    confirmExit = false
                                    saveAndClose()
                                },
                                enabled = model.config.photos.isNotEmpty() && !model.importing,
                            ) { Text("บันทึก") }
                        },
                        dismissButton = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { confirmExit = false }) { Text("แก้ต่อ") }
                                TextButton(onClick = {
                                    confirmExit = false
                                    finish()
                                }) { Text("ไม่บันทึก") }
                            }
                        },
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ConfigureScreen(
    model: ConfigureViewModel,
    widgetId: Int,
    onSave: () -> Unit,
) {
    val config = model.config
    val context = LocalContext.current
    // ตัวอย่างต้องใช้อัตราส่วนเดียวกับที่วิดเจ็ตจะแสดงจริง
    val box = remember(widgetId) { widgetBox(context, widgetId) }
    val ratio = config.aspect.ratio ?: box?.ratio ?: 1f
    val count = config.photos.size
    val room = MAX_PHOTOS - count

    val multiple = remember(room) { PickMultipleVisualMedia(maxOf(2, room)) }
    val pickMany = rememberLauncherForActivityResult(
        multiple,
    ) { model.add(it) }
    val pickOne = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        model.add(listOfNotNull(uri))
    }
    val pick = {
        val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        if (room > 1) pickMany.launch(request) else pickOne.launch(request)
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = { TopAppBar(title = { Text("ตั้งค่าวิดเจ็ต") }) },
        bottomBar = {
            Button(
                onClick = onSave,
                enabled = count > 0 && !model.importing,
                modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            ) { Text("บันทึก") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val photo = config.photos.getOrNull(model.selected)
            Box(
                Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = photo?.let { model.bitmaps[it.file] }
                when {
                    photo != null && bitmap != null -> CropEditor(
                        bitmap, photo, ratio,
                        if (config.aspect == Aspect.CIRCLE) CircleShape else RoundedCornerShape(config.cornerDp.dp),
                        config.borderDp, config.borderColor,
                    ) { changed -> model.editSelected { changed } }
                    model.importing -> CircularProgressIndicator()
                    else -> Button(onClick = pick) { Text("เลือกรูป") }
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("รูปภาพ $count/$MAX_PHOTOS · ลากเพื่อเลื่อน สองนิ้วเพื่อซูม")
                if (model.failed > 0) {
                    Text("เปิดรูปไม่ได้ ${model.failed} รูป", color = MaterialTheme.colorScheme.error)
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(config.photos, key = { _, p -> p.file }) { index, item ->
                        val corner = RoundedCornerShape(8.dp)
                        var modifier = Modifier
                            .size(64.dp)
                            .clip(corner)
                            .clickable { model.selected = index }
                        if (index == model.selected) {
                            modifier = modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner)
                        }
                        val thumb = model.bitmaps[item.file]
                        if (thumb != null) {
                            Image(thumb, "รูปที่ ${index + 1}", modifier, contentScale = ContentScale.Crop)
                        } else {
                            Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant))
                        }
                    }
                    if (room > 0 && count > 0) {
                        item {
                            Box(
                                Modifier
                                    .size(64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable(enabled = !model.importing, onClick = pick),
                                contentAlignment = Alignment.Center,
                            ) { Text(if (model.importing) "…" else "+") }
                        }
                    }
                }
                if (count > 0) {
                    FlowRow {
                        TextButton(
                            onClick = { model.moveSelected(-1) },
                            enabled = model.selected > 0 && !model.importing,
                        ) { Text("◀ เลื่อน") }
                        TextButton(
                            onClick = { model.moveSelected(1) },
                            enabled = model.selected < count - 1 && !model.importing,
                        ) { Text("เลื่อน ▶") }
                        TextButton(onClick = {
                            model.editSelected { it.copy(focusX = .5f, focusY = .5f, zoom = 1f) }
                        }) { Text("รีเซ็ตกรอบ") }
                        TextButton(onClick = model::removeSelected, enabled = !model.importing) {
                            Text("ลบรูป")
                        }
                    }
                }
                HorizontalDivider()

                Section("รูปในกรอบ")
                Choices(
                    Aspect.entries.map { it to it.label },
                    config.aspect,
                ) { value -> model.update { it.copy(aspect = value) } }

                Section("สลับรูปทุก")
                Choices(
                    listOf(5 to "5 วิ", 15 to "15 วิ", 30 to "30 วิ", 60 to "1 นาที", 300 to "5 นาที", 0 to "ไม่สลับ"),
                    config.intervalSec,
                ) { value -> model.update { it.copy(intervalSec = value) } }

                // แบบไม่สลับเองไม่สุ่มลำดับ
                if (config.intervalSec != 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("สุ่มลำดับรูป", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                        Switch(
                            checked = config.shuffle,
                            onCheckedChange = { on -> model.update { it.copy(shuffle = on) } },
                        )
                    }
                }

                Section("เมื่อแตะวิดเจ็ต")
                Choices(
                    listOf(TapAction.NEXT to "รูปถัดไป", TapAction.EDIT to "แก้ไข", TapAction.SHORTCUT to "Shortcut"),
                    config.tapAction,
                ) { value -> model.update { it.copy(tapAction = value) } }
                if (config.tapAction == TapAction.SHORTCUT) {
                    ShortcutEditor(config.shortcut) { value -> model.update { it.copy(shortcut = value) } }
                }

                if (config.aspect != Aspect.CIRCLE) {
                    Section("มุมโค้ง ${config.cornerDp}")
                    Slider(
                        value = config.cornerDp.toFloat(),
                        onValueChange = { v -> model.update { it.copy(cornerDp = v.roundToInt()) } },
                        valueRange = 0f..48f,
                    )
                }
                Section("ความหนาขอบ ${config.borderDp}")
                Slider(
                    value = config.borderDp.toFloat(),
                    onValueChange = { v -> model.update { it.copy(borderDp = v.roundToInt()) } },
                    valueRange = 0f..12f,
                )
                if (config.borderDp > 0) {
                    val selectedPhoto = config.photos.getOrNull(model.selected)
                    val selectedBitmap = selectedPhoto?.let { model.bitmaps[it.file] }
                    val shape = if (config.aspect == Aspect.CIRCLE) CircleShape else RoundedCornerShape(config.cornerDp.dp)
                    BorderColorPicker(
                        color = config.borderColor,
                        previewBitmap = selectedBitmap,
                        previewPhoto = selectedPhoto,
                        previewRatio = ratio,
                        previewShape = shape,
                        borderDp = config.borderDp,
                    ) { color -> model.update { it.copy(borderColor = color) } }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, style = MaterialTheme.typography.titleSmall)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (value, label) ->
            FilterChip(selected = value == current, onClick = { onPick(value) }, label = { Text(label) })
        }
    }
}

@Composable
private fun CropEditor(
    bitmap: ImageBitmap,
    photo: Photo,
    ratio: Float,
    shape: Shape,
    borderDp: Int,
    borderColor: Int,
    onChange: (Photo) -> Unit,
) {
    val current by rememberUpdatedState(photo)
    val change by rememberUpdatedState(onChange)
    val width = bitmap.width.toFloat()
    val height = bitmap.height.toFloat()

    var modifier = Modifier.aspectRatio(ratio).clip(shape).checkerboard()
    if (borderDp > 0) modifier = modifier.border(borderDp.dp, Color(borderColor), shape)

    Canvas(
        modifier.pointerInput(bitmap, ratio) {
            detectTransformGestures { _, pan, zoomChange, _ ->
                val p = current
                val zoom = (p.zoom * zoomChange).coerceIn(1f, MAX_ZOOM)
                val before = cropRect(width, height, ratio, p.focusX, p.focusY, p.zoom)
                val focusX = (before.left + before.width / 2 - pan.x * before.width / size.width) / width
                val focusY = (before.top + before.height / 2 - pan.y * before.height / size.height) / height
                // เก็บจุดกลางที่ถูกจำกัดแล้ว เพื่อไม่ให้ลากกลับแล้วค้าง
                val after = cropRect(width, height, ratio, focusX, focusY, zoom)
                change(
                    p.copy(
                        focusX = (after.left + after.width / 2) / width,
                        focusY = (after.top + after.height / 2) / height,
                        zoom = zoom,
                    ),
                )
            }
        },
    ) {
        val crop = cropRect(width, height, ratio, photo.focusX, photo.focusY, photo.zoom)
        val srcLeft = crop.left.roundToInt().coerceIn(0, maxOf(0, bitmap.width - 1))
        val srcTop = crop.top.roundToInt().coerceIn(0, maxOf(0, bitmap.height - 1))
        val srcWidth = crop.width.roundToInt().coerceIn(1, bitmap.width - srcLeft)
        val srcHeight = crop.height.roundToInt().coerceIn(1, bitmap.height - srcTop)
        drawImage(
            bitmap,
            srcOffset = IntOffset(srcLeft, srcTop),
            srcSize = IntSize(srcWidth, srcHeight),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
        )
    }
}
