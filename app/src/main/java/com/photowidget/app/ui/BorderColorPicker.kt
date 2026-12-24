package com.photowidget.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_RECENT_COLORS = 6

private val PRESETS =
    listOf(0xFFFFFFFF, 0xFF000000, 0xFF9AA0A6, 0xFFE8C9A0, 0xFF88C0D0, 0xFFE59AA8).map { it.toInt() }

private fun hsvColor(hue: Float, saturation: Float, value: Float): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, value))

private fun toHsv(color: Int) = FloatArray(3).also { android.graphics.Color.colorToHSV(color, it) }

internal fun hexText(color: Int) = "%06X".format(java.util.Locale.ROOT, color and 0xFFFFFF)

/** เก็บเฉพาะเลขฐาน 16 ไม่เกิน 6 ตัว จึงวางรหัสแบบมี # ได้ */
internal fun cleanHex(text: String) =
    text.uppercase(java.util.Locale.ROOT).filter { it in '0'..'9' || it in 'A'..'F' }.take(6)

/** null ถ้ายังพิมพ์ไม่ครบ 6 ตัว */
internal fun parseHex(hex: String): Int? =
    if (hex.length == 6) hex.toIntOrNull(16)?.let { it or 0xFF000000.toInt() } else null

/** จัดการสีที่ใช้ล่าสุด (ไม่ซ้ำ สูงสุด 6 สี) */
internal fun addRecentColor(existing: List<Int>, color: Int): List<Int> {
    val opaque = color or 0xFF000000.toInt()
    return (listOf(opaque) + existing.filter { it != opaque }).take(MAX_RECENT_COLORS)
}

internal object RecentBorderColors {
    private const val PREFS = "app"
    private const val KEY = "recent_border_colors"

    fun load(context: Context): List<Int> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.toIntOrNull() }.take(MAX_RECENT_COLORS)
    }

    fun record(context: Context, color: Int): List<Int> {
        val updated = addRecentColor(load(context), color)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, updated.joinToString(",")).apply()
        return updated
    }
}

/** ดึงสีเด่น 4–5 สีจากรูปที่เลือกอยู่ด้วย Palette */
private fun extractPhotoColors(bitmap: Bitmap): List<Int> {
    val palette = Palette.from(bitmap).maximumColorCount(12).generate()
    val picks = listOfNotNull(
        palette.vibrantSwatch?.rgb,
        palette.lightVibrantSwatch?.rgb,
        palette.darkVibrantSwatch?.rgb,
        palette.mutedSwatch?.rgb,
        palette.lightMutedSwatch?.rgb,
        palette.darkMutedSwatch?.rgb,
        palette.dominantSwatch?.rgb,
    ) + palette.swatches.sortedByDescending { it.population }.map { it.rgb }
    return picks.map { it or 0xFF000000.toInt() }.distinct().take(5)
}

/** สร้าง bitmap วงล้อสี HSV (cached ตามค่าความสว่าง v เพื่อให้ลากนิ้วลื่น 60fps) */
private fun createColorWheelBitmap(sizePx: Int, value: Float): ImageBitmap {
    val r = sizePx / 2f
    val pixels = IntArray(sizePx * sizePx)
    val hsv = floatArrayOf(0f, 0f, value)
    for (y in 0 until sizePx) {
        val dy = y - r
        val rowOffset = y * sizePx
        for (x in 0 until sizePx) {
            val dx = x - r
            val dist = sqrt(dx * dx + dy * dy)
            if (dist <= r) {
                var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                if (angle < 0f) angle += 360f
                hsv[0] = angle
                hsv[1] = (dist / r).coerceIn(0f, 1f)
                val alpha = if (dist > r - 1.5f) ((r - dist) / 1.5f * 255f).roundToInt().coerceIn(0, 255) else 255
                pixels[rowOffset + x] = (android.graphics.Color.HSVToColor(hsv) and 0x00FFFFFF) or (alpha shl 24)
            }
        }
    }
    return Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** ตัวเลือกสีขอบแบบฝังในแท็บ "เส้นขอบ" พร้อมแท็บ "กำหนดเอง" (Color Wheel) ต่อจาก "สำเร็จรูป" */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BorderColorEditor(
    color: Int,
    originalColor: Int,
    borderDp: Int,
    previewBitmap: ImageBitmap?,
    onBorderDpChange: (Int) -> Unit,
    onChange: (Int) -> Unit,
) {
    val context = LocalContext.current
    val recent = remember(context) { RecentBorderColors.load(context) }
    val suggested by produceState<List<Int>>(emptyList(), previewBitmap) {
        value = if (previewBitmap != null) {
            withContext(Dispatchers.Default) {
                runCatching { extractPhotoColors(previewBitmap.asAndroidBitmap()) }.getOrDefault(emptyList())
            }
        } else emptyList()
    }

    // จำค่า HSV เพื่อไม่ให้จุดบนวงล้อกระโดดเมื่อปรับความสว่างเป็น 0 หรือเลือกสีเทา/ขาว/ดำ
    var heldHsv by remember { mutableStateOf(toHsv(color)) }
    val hsv = if (hsvColor(heldHsv[0], heldHsv[1], heldHsv[2]) == color) heldHsv else toHsv(color)
    val setHsv = { h: Float, s: Float, v: Float ->
        heldHsv = floatArrayOf(h, s, v)
        onChange(hsvColor(h, s, v))
    }

    // แยก 2 แท็บ: Preset (จากรูปนี้ / ล่าสุด / สำเร็จรูป อยู่ด้วยกัน) และ Custom (Color Wheel)
    var colorTab by rememberSaveable { mutableIntStateOf(0) }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        var hex by remember(color) { mutableStateOf(hexText(color)) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            NumberSetting("เส้นขอบ", borderDp, 0..12, Modifier.weight(1f), onChange = onBorderDpChange)
            // [สีเดิม|สีปัจจุบัน] #HEX
            var typing by remember { mutableStateOf(false) }
            val focusManager = LocalFocusManager.current
            SettingCell("สีเส้นขอบ", Modifier.weight(1f), typing) {
                Row(
                    Modifier
                        .padding(start = 5.dp)
                        .clip(CircleShape)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                ) {
                    Box(
                        Modifier
                            .size(width = 26.dp, height = 28.dp)
                            .background(Color(originalColor))
                            .clickable {
                                heldHsv = toHsv(originalColor)
                                onChange(originalColor)
                            }
                            .semantics { contentDescription = "คืนสีเดิม" },
                    )
                    Box(Modifier.size(width = 26.dp, height = 28.dp).background(Color(color)))
                }
                val textColor = if (hex.length == 6) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error
                val textStyle = MaterialTheme.typography.titleSmall.copy(color = textColor)
                BasicTextField(
                    value = hex,
                    onValueChange = { text ->
                        hex = cleanHex(text)
                        parseHex(hex)?.let { parsed ->
                            heldHsv = toHsv(parsed)
                            onChange(parsed)
                        }
                    },
                    singleLine = true,
                    textStyle = textStyle,
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        keyboardType = KeyboardType.Ascii,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .onFocusChanged { typing = it.isFocused }
                        .semantics { contentDescription = "รหัสสี" },
                    decorationBox = { field ->
                        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("#", style = textStyle)
                            field()
                        }
                    },
                )
            }
        }

        // ปุ่มสลับ 2 แท็บ: Preset | Custom
        val pill by animateFloatAsState(colorTab.toFloat(), springy(), label = "colorTab")
        PillTabs(listOf("Preset", "Custom"), colorTab, { pill }, { colorTab = it })

        // เข้าจากฝั่งเดียวกับแท็บที่เลือก
        AnimatedContent(
            targetState = colorTab,
            transitionSpec = {
                val side = if (targetState > initialState) 1 else -1
                (slideInHorizontally(springy()) { side * it / 4 } + fadeIn(springy(.3f, 1f)))
                    .togetherWith(slideOutHorizontally(springy()) { -side * it / 4 } + fadeOut(springy(.2f, 1f)))
            },
            label = "colorTab",
        ) { tab ->
            if (tab == 0) {
                Column(
                    Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (suggested.isNotEmpty()) {
                        SwatchSection("จากรูปนี้", suggested, color) { swatch ->
                            heldHsv = toHsv(swatch)
                            onChange(swatch)
                        }
                    }
                    if (recent.isNotEmpty()) {
                        SwatchSection("ล่าสุด", recent, color) { swatch ->
                            heldHsv = toHsv(swatch)
                            onChange(swatch)
                        }
                    }
                    SwatchSection("สำเร็จรูป", PRESETS, color) { swatch ->
                        heldHsv = toHsv(swatch)
                        onChange(swatch)
                    }
                }
            } else {
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        HsvColorWheel(
                            hue = hsv[0],
                            saturation = hsv[1],
                            value = hsv[2],
                            onPick = { h, s -> setHsv(h, s, hsv[2]) },
                            modifier = Modifier.size(176.dp),
                        )
                        BrightnessBar(
                            value = hsv[2],
                            bright = Color(hsvColor(hsv[0], hsv[1], 1f)),
                            onChange = { v -> setHsv(hsv[0], hsv[1], v) },
                            modifier = Modifier.size(width = 36.dp, height = 176.dp),
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchSection(label: String, colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            colors.forEach { swatch ->
                val source = remember { MutableInteractionSource() }
                val ring by animateDpAsState(if (swatch == selected) 3.dp else 1.dp, springy(), label = "ring")
                Box(
                    Modifier
                        .swells(source, .15f)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color(swatch))
                        .border(
                            ring.coerceAtLeast(1.dp),
                            MaterialTheme.colorScheme.primary,
                            CircleShape,
                        )
                        .clickable(source, LocalIndication.current) { onPick(swatch) }
                        .semantics { contentDescription = "#${hexText(swatch)}" },
                )
            }
        }
    }
}

/** วงล้อสี HSV แบบลาก/แตะได้จริง วาดลง bitmap แค่ตอนค่าความสว่างเปลี่ยน */
@Composable
private fun HsvColorWheel(
    hue: Float,
    saturation: Float,
    value: Float,
    onPick: (hue: Float, saturation: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val wheelBitmap = remember(value) { createColorWheelBitmap(256, value) }
    val pickState by rememberUpdatedState(onPick)

    fun handlePoint(offset: Offset, width: Float, height: Float) {
        val r = minOf(width, height) / 2f
        val dx = offset.x - width / 2f
        val dy = offset.y - height / 2f
        var angle = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
        if (angle < 0f) angle += 360f
        val sat = (sqrt(dx * dx + dy * dy) / r).coerceIn(0f, 1f)
        pickState(angle, sat)
    }

    Canvas(
        modifier
            .semantics { contentDescription = "วงล้อสี" }
            .pointerInput(Unit) {
                detectTapGestures { offset -> handlePoint(offset, size.width.toFloat(), size.height.toFloat()) }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    handlePoint(change.position, size.width.toFloat(), size.height.toFloat())
                }
            },
    ) {
        val diameter = minOf(size.width, size.height).roundToInt()
        val left = ((size.width - diameter) / 2f).roundToInt()
        val top = ((size.height - diameter) / 2f).roundToInt()
        drawImage(
            wheelBitmap,
            dstOffset = IntOffset(left, top),
            dstSize = IntSize(diameter, diameter),
        )
        val r = diameter / 2f
        val rad = hue * PI / 180.0
        val cx = size.width / 2f + (cos(rad) * saturation * r).toFloat()
        val cy = size.height / 2f + (sin(rad) * saturation * r).toFloat()
        drawCircle(Color(hsvColor(hue, saturation, value)), radius = 11.dp.toPx(), center = Offset(cx, cy))
        drawCircle(Color.White, radius = 11.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.35f), radius = 12.5.dp.toPx(), center = Offset(cx, cy), style = Stroke(1.dp.toPx()))
    }
}

/** แถบความสว่างแนวตั้ง (บน = สว่างสุด) ลากขึ้นลงจึงไม่ชนกับการปัดเปลี่ยนแท็บ */
@Composable
private fun BrightnessBar(value: Float, bright: Color, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onChange)
    val outline = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier
            .semantics {
                contentDescription = "ความสว่าง"
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
                setProgress { change(it.coerceIn(0f, 1f)); true }
            }
            .pointerInput(Unit) {
                detectTapGestures { change((1f - it.y / size.height).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectVerticalDragGestures { pointer, _ ->
                    pointer.consume()
                    change((1f - pointer.position.y / size.height).coerceIn(0f, 1f))
                }
            },
    ) {
        val round = CornerRadius(size.width / 2f)
        drawRoundRect(Brush.verticalGradient(listOf(bright, Color.Black)), cornerRadius = round)
        drawRoundRect(outline, cornerRadius = round, style = Stroke(1.dp.toPx()))
        // หัวจับอยู่ในแถบเสมอแม้ค่าสุดขอบ
        val radius = size.width / 2f - 3.dp.toPx()
        val travel = size.height - size.width
        val center = Offset(size.width / 2f, size.width / 2f + (1f - value) * travel)
        drawCircle(lerp(Color.Black, bright, value), radius, center)
        drawCircle(Color.White, radius, center, style = Stroke(3.dp.toPx()))
        drawCircle(Color.Black.copy(alpha = 0.35f), radius + 1.5.dp.toPx(), center, style = Stroke(1.dp.toPx()))
    }
}
