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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.photowidget.app.data.Aspect
import com.photowidget.app.data.MAX_PHOTOS
import com.photowidget.app.data.MAX_ZOOM
import com.photowidget.app.data.Photo
import com.photowidget.app.data.TapAction
import com.photowidget.app.data.cropRect
import com.photowidget.app.data.exceeds
import com.photowidget.app.data.minZoom
import com.photowidget.app.widget.WidgetBox
import com.photowidget.app.widget.blurredCover
import com.photowidget.app.widget.isOurWidget
import com.photowidget.app.widget.widgetBox
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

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

private val TABS = listOf("รูป", "กรอบ", "การทำงาน")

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
    val pager = rememberPagerState { TABS.size }
    val scope = rememberCoroutineScope()
    // กรอบตัวอย่างค่อยๆ เปลี่ยนรูปทรงเมื่อเลือกอัตราส่วนใหม่
    val shownRatio by animateFloatAsState(ratio, springy(), label = "ratio")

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

    // ชิปมีระยะแตะขั้นต่ำ 48dp ทำให้แต่ละบรรทัดห่างเกินไป
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 38.dp) {
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = { TopAppBar(title = { Text("ตั้งค่าวิดเจ็ต") }, expandedHeight = 48.dp) },
        bottomBar = {
            val source = remember { MutableInteractionSource() }
            Button(
                onClick = onSave,
                interactionSource = source,
                enabled = count > 0 && !model.importing,
                modifier = Modifier.navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp).swells(source, .03f).fillMaxWidth(),
            ) { Text("บันทึก") }
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            val photo = config.photos.getOrNull(model.selected)
            AnimatedContent(
                targetState = photo?.file,
                modifier = Modifier.fillMaxWidth().height(260.dp).padding(horizontal = 12.dp),
                transitionSpec = {
                    (fadeIn(springy(.3f, 1f)) + scaleIn(springy(.4f, .7f), initialScale = .9f))
                        .togetherWith(fadeOut(springy(.2f, 1f))) using null
                },
                contentAlignment = Alignment.Center,
                label = "preview",
            ) { file ->
                val shown = config.photos.firstOrNull { it.file == file }
                val bitmap = shown?.let { model.bitmaps[it.file] }
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { when {
                    shown != null && bitmap != null -> Box(
                        Modifier
                            .aspectRatio(box.ratio)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                            .padding(padDp.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CropEditor(
                            bitmap, shown, shownRatio, ratio, shape,
                            config.borderDp, config.borderColor,
                            fitWhole = config.aspect == Aspect.FIT,
                        ) { changed ->
                            // รูปเก่าที่กำลังจางออกต้องไม่แก้ค่าของรูปใหม่
                            model.editSelected { if (it.file == changed.file) changed else it }
                        }
                    }
                    model.importing -> CircularProgressIndicator()
                    else -> Button(onClick = pick) { Text("เลือกรูป") }
                } }
            }

            PillTabs(
                labels = TABS,
                selected = pager.targetPage,
                position = { pager.currentPage + pager.currentPageOffsetFraction },
                onSelect = { index -> scope.launch { pager.animateScrollToPage(index, animationSpec = springy(.4f, .9f)) } },
                modifier = Modifier.padding(horizontal = 12.dp).padding(top = 6.dp),
            )

            HorizontalPager(pager, Modifier.weight(1f), verticalAlignment = Alignment.Top) { page ->
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    when (page) {
                        0 -> {
                            Text(
                                "รูปภาพ $count/$MAX_PHOTOS · ลากเพื่อเลื่อน สองนิ้วเพื่อย่อ/ขยาย · กดค้างรูปย่อเพื่อเรียง",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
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
                                    SpringTextButton("◀ เลื่อน", enabled = model.selected > 0 && !model.importing) { model.moveSelected(-1) }
                                    SpringTextButton("เลื่อน ▶", enabled = model.selected < count - 1 && !model.importing) { model.moveSelected(1) }
                                    SpringTextButton("ลบรูป", enabled = !model.importing, onClick = model::removeSelected)
                                }
                            }
                            Section("รูปทรง")
                            ChoiceGrid(
                                listOf(Aspect.FILL, Aspect.FIT, Aspect.CIRCLE, Aspect.SQUARE, Aspect.LANDSCAPE, Aspect.PORTRAIT)
                                    .map { it to it.label },
                                config.aspect,
                            ) { value -> model.update { it.copy(aspect = value) } }
                            if (photo != null) {
                                Section("จัดภาพ")
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    itemVerticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SpringChip(photo.flipX, "กลับซ้าย-ขวา") { model.editSelected { it.copy(flipX = !it.flipX) } }
                                    SpringChip(photo.flipY, "กลับบน-ล่าง") { model.editSelected { it.copy(flipY = !it.flipY) } }
                                    if (config.aspect != Aspect.FIT) {
                                        SpringTextButton("รีเซ็ตกรอบ") {
                                            model.editSelected { it.copy(focusX = .5f, focusY = .5f, zoom = 1f) }
                                        }
                                    }
                                }
                            }
                            // มีผลเฉพาะรูปที่ไม่เต็มกรอบ
                            val image = photo?.let { model.bitmaps[it.file] }
                            val fitWhole = config.aspect == Aspect.FIT
                            val hasGap = photo != null && image != null &&
                                (fitWhole || photo.leavesGap(image.width.toFloat(), image.height.toFloat(), ratio))
                            Reveal(hasGap) {
                                Column {
                                    Section("พื้นหลังของรูปนี้")
                                    Choices(
                                        listOf(true to "เบลอ", false to "ใส"),
                                        photo?.usesBlur(fitWhole) ?: true,
                                    ) { value -> model.editSelected { it.copy(blurBackground = value) } }
                                }
                            }
                        }

                        1 -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                // วงกลมไม่ใช้มุมโค้ง
                                NumberSetting(
                                    "มุมโค้ง", config.cornerDp, 0..48, Modifier.weight(1f),
                                    enabled = config.aspect != Aspect.CIRCLE,
                                ) { v -> model.update { it.copy(cornerDp = v) } }
                                NumberSetting("ระยะขอบ", config.paddingDp, 0..24, Modifier.weight(1f)) { v ->
                                    model.update { it.copy(paddingDp = v) }
                                }
                            }
                            val selectedPhoto = config.photos.getOrNull(model.selected)
                            val selectedBitmap = selectedPhoto?.let { model.bitmaps[it.file] }
                            BorderColorEditor(
                                color = config.borderColor,
                                originalColor = model.originalBorderColor,
                                borderDp = config.borderDp,
                                previewBitmap = selectedBitmap,
                                onBorderDpChange = { width -> model.update { it.copy(borderDp = width) } },
                            ) { color ->
                                model.update {
                                    it.copy(
                                        borderColor = color,
                                        borderDp = if (it.borderDp == 0) 1 else it.borderDp,
                                    )
                                }
                            }
                        }

                        else -> {
                            Section("สลับรูปทุก")
                            ChoiceGrid(
                                listOf(5 to "5 วิ", 15 to "15 วิ", 30 to "30 วิ", 60 to "1 นาที", 300 to "5 นาที", 0 to "ไม่สลับ"),
                                config.intervalSec,
                            ) { value -> model.update { it.copy(intervalSec = value) } }

                            // แบบไม่สลับเองไม่สุ่มลำดับ
                            Reveal(config.intervalSec != 0) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("สุ่มลำดับรูป", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                    Switch(
                                        checked = config.shuffle,
                                        onCheckedChange = { on -> model.update { it.copy(shuffle = on) } },
                                    )
                                }
                            }

                            Section("เมื่อแตะวิดเจ็ต")
                            ChoiceGrid(
                                listOf(TapAction.NEXT to "รูปถัดไป", TapAction.EDIT to "แก้ไข", TapAction.SHORTCUT to "Shortcut"),
                                config.tapAction,
                            ) { value -> model.update { it.copy(tapAction = value) } }
                            Reveal(config.tapAction == TapAction.SHORTCUT) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    ShortcutEditor(config.shortcut) { value -> model.update { it.copy(shortcut = value) } }
                                }
                            }
                        }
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

    val list = rememberLazyListState()
    // ถ้าแถวรูปเลื่อนได้ แรงปัดที่เหลือตอนสุดแถวต้องไม่พาไปเปลี่ยนแท็บ
    val keepSwipe = remember(list) {
        object : NestedScrollConnection {
            private val scrolls get() = list.canScrollForward || list.canScrollBackward
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource) =
                if (scrolls) Offset(available.x, 0f) else Offset.Zero
            override suspend fun onPostFling(consumed: Velocity, available: Velocity) =
                if (scrolls) Velocity(available.x, 0f) else Velocity.Zero
        }
    }

    LazyRow(
        Modifier.nestedScroll(keepSwipe),
        state = list,
        contentPadding = PaddingValues(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(photos, key = { _, p -> p.file }) { index, item ->
            val corner = RoundedCornerShape(8.dp)
            val isDragging = draggingKey == item.file
            val source = remember { MutableInteractionSource() }
            val lift by animateFloatAsState(if (isDragging) 1.08f else 1f, springy(.3f, .6f), label = "lift")
            val ring by animateDpAsState(if (index == model.selected) 3.dp else 0.dp, springy(damping = 1f), label = "ring")
            // ใบที่กำลังลากตามนิ้วอยู่แล้ว ให้เฉพาะใบอื่นเลื่อนหลบ
            var modifier = (if (isDragging) Modifier else Modifier.animateItem())
                .size(64.dp)
                .zIndex(if (isDragging) 1f else 0f)
                .graphicsLayer {
                    translationX = if (isDragging) dragOffsetX else 0f
                    scaleX = lift
                    scaleY = lift
                }
                .swells(source, .06f)
                .clip(corner)
                .clickable(source, LocalIndication.current) { model.selected = index }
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
            if (ring > 0.dp) {
                modifier = modifier.border(ring, MaterialTheme.colorScheme.primary, corner)
            }
            val thumb = model.bitmaps[item.file]
            if (thumb != null) {
                Image(thumb, "รูปที่ ${index + 1}", modifier.checkerboard(6.dp).flipped(item), contentScale = ContentScale.Crop)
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
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 2.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> Choices(options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
        options.forEach { (value, label) ->
            SpringChip(value == current, label) { onPick(value) }
        }
    }
}

/** กลับภาพตามค่าของรูป พิกัดนิ้วใน modifier ถัดไปถูกกลับตามไปด้วย จึงยังลากตามทิศที่เห็น */
@Composable
internal fun Modifier.flipped(photo: Photo?): Modifier {
    val x by animateFloatAsState(if (photo?.flipX == true) -1f else 1f, springy(.45f, .75f), label = "flipX")
    val y by animateFloatAsState(if (photo?.flipY == true) -1f else 1f, springy(.45f, .75f), label = "flipY")
    return graphicsLayer {
        scaleX = x
        scaleY = y
    }
}

private fun Photo.leavesGap(width: Float, height: Float, ratio: Float): Boolean =
    cropRect(width, height, ratio, focusX, focusY, zoom).exceeds(width, height)

@Composable
private fun CropEditor(
    bitmap: ImageBitmap,
    photo: Photo,
    ratio: Float,
    /** อัตราส่วนปลายทางของ [ratio] ที่กำลังเคลื่อนอยู่ ใช้ทำพื้นหลังเบลอครั้งเดียว */
    settledRatio: Float,
    shape: Shape,
    borderDp: Int,
    borderColor: Int,
    fitWhole: Boolean,
    onChange: (Photo) -> Unit,
) {
    val current by rememberUpdatedState(photo)
    val change by rememberUpdatedState(onChange)
    val width = bitmap.width.toFloat()
    val height = bitmap.height.toFloat()

    var modifier = Modifier.flipped(photo).aspectRatio(ratio).clip(shape).checkerboard()
    if (borderDp > 0) modifier = modifier.border(borderDp.dp, Color(borderColor), shape)

    val crop = cropRect(width, height, ratio, photo.focusX, photo.focusY, photo.zoom)
    val needsBackground = (fitWhole || crop.exceeds(width, height)) && photo.usesBlur(fitWhole)
    val bg = remember(bitmap, settledRatio, needsBackground) {
        if (!needsBackground) return@remember null
        val h = 240
        val w = (h * settledRatio).roundToInt().coerceAtLeast(1)
        blurredCover(bitmap.asAndroidBitmap(), w, h).asImageBitmap()
    }
    if (fitWhole) {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (bg != null) Image(bg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Image(bitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
        return
    }

    Canvas(
        modifier.pointerInput(bitmap, settledRatio) {
            detectTransformGestures { _, pan, zoomChange, _ ->
                val p = current
                val zoom = (p.zoom * zoomChange).coerceIn(minZoom(width, height, settledRatio), MAX_ZOOM)
                val before = cropRect(width, height, settledRatio, p.focusX, p.focusY, p.zoom)
                val focusX = (before.left + before.width / 2 - pan.x * before.width / size.width) / width
                val focusY = (before.top + before.height / 2 - pan.y * before.height / size.height) / height
                // เก็บจุดกลางที่ถูกจำกัดแล้ว เพื่อไม่ให้ลากกลับแล้วค้าง
                val after = cropRect(width, height, settledRatio, focusX, focusY, zoom)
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
        if (bg != null) {
            drawImage(bg, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
        }
        // วาดทั้งใบแล้วให้ clip ของกรอบตัดส่วนเกิน จึงใช้ได้ทั้งตอนขยายและย่อ
        val scaleX = size.width / crop.width
        val scaleY = size.height / crop.height
        drawImage(
            bitmap,
            dstOffset = IntOffset((-crop.left * scaleX).roundToInt(), (-crop.top * scaleY).roundToInt()),
            dstSize = IntSize((width * scaleX).roundToInt(), (height * scaleY).roundToInt()),
        )
    }
}
