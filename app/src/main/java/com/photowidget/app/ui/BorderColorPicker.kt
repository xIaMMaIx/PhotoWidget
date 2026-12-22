package com.photowidget.app.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.palette.graphics.Palette
import com.photowidget.app.data.Photo
import com.photowidget.app.data.cropRect
import com.photowidget.app.widget.blurredCover
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private const val MAX_RECENT_COLORS = 6

private val PRESETS =
    listOf(0xFFFFFFFF, 0xFF000000, 0xFF9AA0A6, 0xFFE8C9A0, 0xFF88C0D0, 0xFFE59AA8).map { it.toInt() }

private val HUES = List(7) { Color(hsvColor(it * 60f, 1f, 1f)) }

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

/** ปุ่มวงกลมสีเดียว แตะเพื่อเปิด ModalBottomSheet เลือกสีขอบ */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BorderColorPicker(
    color: Int,
    previewBitmap: ImageBitmap?,
    previewPhoto: Photo?,
    previewRatio: Float,
    previewShape: Shape,
    borderDp: Int,
    paddingDp: Int = 0,
    fitWithBlur: Boolean = false,
    onChange: (Int) -> Unit,
) {
    val context = LocalContext.current
    var open by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf(color) }
    var recent by remember { mutableStateOf(RecentBorderColors.load(context)) }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .clip(CircleShape)
            .clickable {
                draft = color
                recent = RecentBorderColors.load(context)
                open = true
            }
            .padding(vertical = 4.dp, horizontal = 2.dp),
    ) {
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color(color))
                .border(2.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .semantics { contentDescription = "เลือกสีขอบ" },
        )
        Text("#${hexText(color)}", style = MaterialTheme.typography.bodyMedium)
    }

    if (open) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val suggested by produceState<List<Int>>(emptyList(), previewBitmap) {
            value = if (previewBitmap != null) {
                withContext(Dispatchers.Default) {
                    runCatching { extractPhotoColors(previewBitmap.asAndroidBitmap()) }.getOrDefault(emptyList())
                }
            } else emptyList()
        }

        ModalBottomSheet(
            onDismissRequest = { open = false }, // ปัดปิด = ยกเลิก คืนสีเดิม (ไม่อัปเดต onChange)
            sheetState = sheetState,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("สีขอบ", style = MaterialTheme.typography.titleMedium)

                if (previewBitmap != null && previewPhoto != null) {
                    Box(
                        Modifier.fillMaxWidth().height(96.dp).padding((paddingDp / 2).dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        var mod = Modifier.aspectRatio(previewRatio).clip(previewShape).checkerboard()
                        if (borderDp > 0) mod = mod.border(borderDp.dp, Color(draft), previewShape)
                        if (fitWithBlur) {
                            val bg = remember(previewBitmap, previewRatio) {
                                val h = 120
                                val w = (h * previewRatio).roundToInt().coerceAtLeast(1)
                                blurredCover(previewBitmap.asAndroidBitmap(), w, h).asImageBitmap()
                            }
                            Box(mod, contentAlignment = Alignment.Center) {
                                Image(bg, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                Image(previewBitmap, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                            }
                        } else {
                            Canvas(mod) {
                                val w = previewBitmap.width.toFloat()
                                val h = previewBitmap.height.toFloat()
                                val crop = cropRect(w, h, previewRatio, previewPhoto.focusX, previewPhoto.focusY, previewPhoto.zoom)
                                val srcLeft = crop.left.roundToInt().coerceIn(0, maxOf(0, previewBitmap.width - 1))
                                val srcTop = crop.top.roundToInt().coerceIn(0, maxOf(0, previewBitmap.height - 1))
                                val srcWidth = crop.width.roundToInt().coerceIn(1, previewBitmap.width - srcLeft)
                                val srcHeight = crop.height.roundToInt().coerceIn(1, previewBitmap.height - srcTop)
                                drawImage(
                                    previewBitmap,
                                    srcOffset = IntOffset(srcLeft, srcTop),
                                    srcSize = IntSize(srcWidth, srcHeight),
                                    dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                                )
                            }
                        }
                    }
                }

                SwatchRow("สีสำเร็จรูป", PRESETS, draft) { draft = it }
                if (recent.isNotEmpty()) {
                    SwatchRow("ใช้ล่าสุด", recent, draft) { draft = it }
                }
                if (suggested.isNotEmpty()) {
                    SwatchRow("สีจากรูปนี้", suggested, draft) { draft = it }
                }

                CustomColor(draft) { draft = it }

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { open = false },
                        modifier = Modifier.weight(1f),
                    ) { Text("ยกเลิก") }
                    Button(
                        onClick = {
                            recent = RecentBorderColors.record(context, draft)
                            onChange(draft)
                            open = false
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text("ใช้สีนี้") }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SwatchRow(label: String, colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    val primary = MaterialTheme.colorScheme.primary
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            colors.forEach { swatch ->
                Box(
                    Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Color(swatch))
                        .border(if (swatch == selected) 3.dp else 1.dp, primary, CircleShape)
                        .clickable { onPick(swatch) }
                        .semantics { contentDescription = "#${hexText(swatch)}" },
                )
            }
        }
    }
}

@Composable
private fun CustomColor(color: Int, onChange: (Int) -> Unit) {
    // สีเทา/ดำไม่มีเฉดในตัว จึงจำตำแหน่งแถบไว้ตราบที่ยังเป็นสีเดียวกัน ไม่ให้แถบกระโดดกลับ
    var held by remember { mutableStateOf(toHsv(color)) }
    val hsv = if (hsvColor(held[0], held[1], held[2]) == color) held else toHsv(color)
    val (hue, saturation, value) = hsv
    val set = { h: Float, s: Float, v: Float ->
        held = floatArrayOf(h, s, v)
        onChange(hsvColor(h, s, v))
    }

    GradientSlider("เฉดสี", hue, 360f, HUES) { set(it, saturation, value) }
    GradientSlider(
        "ความสด", saturation, 1f,
        listOf(Color(hsvColor(hue, 0f, value)), Color(hsvColor(hue, 1f, value))),
    ) { set(hue, it, value) }
    GradientSlider(
        "ความสว่าง", value, 1f,
        listOf(Color.Black, Color(hsvColor(hue, saturation, 1f))),
    ) { set(hue, saturation, it) }

    var hex by remember(color) { mutableStateOf(hexText(color)) }
    OutlinedTextField(
        value = hex,
        onValueChange = { text ->
            hex = cleanHex(text)
            parseHex(hex)?.let(onChange)
        },
        label = { Text("รหัสสี") },
        prefix = { Text("#") },
        singleLine = true,
        isError = hex.length != 6,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GradientSlider(label: String, value: Float, max: Float, colors: List<Color>, onChange: (Float) -> Unit) {
    Column {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = 0f..max,
            modifier = Modifier.semantics { contentDescription = label },
            track = {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(16.dp)
                        .clip(CircleShape)
                        .background(Brush.horizontalGradient(colors))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
                )
            },
        )
    }
}
