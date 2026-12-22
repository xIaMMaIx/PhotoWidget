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
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.MAX_PHOTOS
import com.photowidget.app.data.MAX_ZOOM
import com.photowidget.app.data.Photo
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.cropRect
import com.photowidget.app.widget.WidgetBox
import com.photowidget.app.widget.blurredCover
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

private val TABS = listOf("รูป", "หน้าตา", "การแตะ")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ConfigureScreen(
    model: ConfigureViewModel,
    widgetId: Int,
    onSave: () -> Unit,
) {
    val config = model.config
    val context = LocalContext.current
    // ตัวอย่างต้องใช้อัตราส่วนเดียวกับที่วิดเจ็ตจะแสดงจริง (หักระยะขอบออกแล้ว)
    val box = remember(widgetId) { widgetBox(context, widgetId) ?: WidgetBox(180f, 180f) }
    val padDp = config.paddingDp.coerceIn(0, 24).toFloat()
    val innerBox = WidgetBox(maxOf(16f, box.width - padDp * 2f), maxOf(16f, box.height - padDp * 2f))
    val ratio = config.aspect.ratio ?: innerBox.ratio
    val count = config.photos.size
    val room = MAX_PHOTOS - count
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    val multiple = remember(room) { PickMultipleVisualMedia(maxOf(2, room)) }
    val pickMany = rememberLauncherForActivityResult(multiple) { model.add(it) }
    val pickOne = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        model.add(listOfNotNull(uri))
    }
    val pick = {
        val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        if (room > 1) pickMany.launch(request) else pickOne.launch(request)
    }

    val shape = if (config.aspect == Aspect.CIRCLE) CircleShape else RoundedCornerShape(config.cornerDp.dp)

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
                Modifier.fillMaxWidth().height(250.dp).padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                val bitmap = photo?.let { model.bitmaps[it.file] }
                when {
                    photo != null && bitmap != null -> Box(
                        Modifier
                            .aspectRatio(box.ratio)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(padDp.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CropEditor(
                            bitmap, photo, ratio, shape,
                            config.borderDp, config.borderColor,
                            fitWithBlur = config.aspect == Aspect.FIT,
                        ) { changed -> model.editSelected { changed } }
                    }
                    model.importing -> CircularProgressIndicator()
                    else -> Button(onClick = pick) { Text("เลือกรูป") }
                }
            }

            PrimaryTabRow(selectedTabIndex = selectedTab) {
                TABS.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) },
                    )
                }
            }

            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when (selectedTab) {
                    0 -> {
                        Text("รูปภาพ $count/$MAX_PHOTOS · ลากเพื่อเลื่อน สองนิ้วเพื่อซูม · กดค้างรูปย่อเพื่อเรียง")
                        if (model.failed > 0) {
                            Text("เปิดรูปไม่ได้ ${model.failed} รูป", color = MaterialTheme.colorScheme.error)
                        }
                        ThumbnailStrip(
                            model = model,
                            room = room,
                            onPick = pick,
                        )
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
                                if (config.aspect != Aspect.FIT) {
                                    TextButton(onClick = {
                                        model.editSelected { it.copy(focusX = .5f, focusY = .5f, zoom = 1f) }
                                    }) { Text("รีเซ็ตกรอบ") }
                                }
                                TextButton(onClick = model::removeSelected, enabled = !model.importing) {
                                    Text("ลบรูป")
                                }
                            }
                        }
                        Section("รูปในกรอบ")
                        Choices(
                            Aspect.entries.map { it to it.label },
                            config.aspect,
                        ) { value -> model.update { it.copy(aspect = value) } }
                    }

                    1 -> {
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
                            Section("สีขอบ")
                            val selectedPhoto = config.photos.getOrNull(model.selected)
                            val selectedBitmap = selectedPhoto?.let { model.bitmaps[it.file] }
                            BorderColorPicker(
                                color = config.borderColor,
                                previewBitmap = selectedBitmap,
                                previewPhoto = selectedPhoto,
                                previewRatio = ratio,
                                previewShape = shape,
                                borderDp = config.borderDp,
                                paddingDp = config.paddingDp,
                                outerRatio = box.ratio,
                                fitWithBlur = config.aspect == Aspect.FIT,
                            ) { color -> model.update { it.copy(borderColor = color) } }
                        }
                        Section("ระยะขอบ ${config.paddingDp} dp")
                        Slider(
                            value = config.paddingDp.toFloat(),
                            onValueChange = { v -> model.update { it.copy(paddingDp = v.roundToInt()) } },
                            valueRange = 0f..24f,
                        )
                    }

                    else -> {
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
                    }
                }
            }
        }
    }
}

/** แถวรูปย่อที่กดค้างเพื่อลากเรียงลำดับได้ด้วย detectDragGesturesAfterLongPress (ปิดการลากระหว่าง importing) */
@Composable
private fun ThumbnailStrip(
    model: ConfigureViewModel,
    room: Int,
    onPick: () -> Unit,
) {
    val photos = model.config.photos
    val count = photos.size
    val stepPx = with(LocalDensity.current) { 72.dp.toPx() }
    var draggingKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetX by remember { mutableFloatStateOf(0f) }
    val importing by rememberUpdatedState(model.importing)

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(photos, key = { _, p -> p.file }) { index, item ->
            val corner = RoundedCornerShape(8.dp)
            val isDragging = draggingKey == item.file
            var modifier = Modifier
                .size(64.dp)
                .zIndex(if (isDragging) 1f else 0f)
                .graphicsLayer {
                    translationX = if (isDragging) dragOffsetX else 0f
                    scaleX = if (isDragging) 1.08f else 1f
                    scaleY = if (isDragging) 1.08f else 1f
                }
                .clip(corner)
                .clickable { model.selected = index }
                .pointerInput(item.file, stepPx) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            if (importing) return@detectDragGesturesAfterLongPress
                            val currentIdx = model.config.photos.indexOfFirst { it.file == item.file }
                            if (currentIdx >= 0) {
                                model.selected = currentIdx
                                draggingKey = item.file
                                dragOffsetX = 0f
                            }
                        },
                        onDrag = { change, dragAmount ->
                            if (importing || draggingKey != item.file) return@detectDragGesturesAfterLongPress
                            change.consume()
                            dragOffsetX += dragAmount.x
                            while (dragOffsetX >= stepPx && model.selected < model.config.photos.lastIndex) {
                                model.moveSelected(1)
                                dragOffsetX -= stepPx
                            }
                            while (dragOffsetX <= -stepPx && model.selected > 0) {
                                model.moveSelected(-1)
                                dragOffsetX += stepPx
                            }
                        },
                        onDragEnd = {
                            draggingKey = null
                            dragOffsetX = 0f
                        },
                        onDragCancel = {
                            draggingKey = null
                            dragOffsetX = 0f
                        },
                    )
                }
            if (index == model.selected) {
                modifier = modifier.border(3.dp, MaterialTheme.colorScheme.primary, corner)
            }
            val thumb = model.bitmaps[item.file]
            if (thumb != null) {
                Image(thumb, "รูปที่ ${index + 1}", modifier.checkerboard(6.dp), contentScale = ContentScale.Crop)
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
                        .clickable(enabled = !model.importing, onClick = onPick)
                        .semantics { contentDescription = "เพิ่มรูป" },
                    contentAlignment = Alignment.Center,
                ) { Text(if (model.importing) "…" else "+") }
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
    fitWithBlur: Boolean,
    onChange: (Photo) -> Unit,
) {
    val current by rememberUpdatedState(photo)
    val change by rememberUpdatedState(onChange)
    val width = bitmap.width.toFloat()
    val height = bitmap.height.toFloat()

    var modifier = Modifier.aspectRatio(ratio).clip(shape).checkerboard()
    if (borderDp > 0) modifier = modifier.border(borderDp.dp, Color(borderColor), shape)

    if (fitWithBlur) {
        val bg = remember(bitmap, ratio) {
            val h = 240
            val w = (h * ratio).roundToInt().coerceAtLeast(1)
            blurredCover(bitmap.asAndroidBitmap(), w, h).asImageBitmap()
        }
        Box(modifier, contentAlignment = Alignment.Center) {
            Image(bg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        return
    }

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
