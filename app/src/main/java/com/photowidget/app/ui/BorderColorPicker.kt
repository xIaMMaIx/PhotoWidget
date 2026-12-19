package com.photowidget.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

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

/** สีสำเร็จรูป และปุ่มสีรุ้งที่เปิดให้กำหนดสีเอง */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BorderColorPicker(color: Int, onChange: (Int) -> Unit) {
    val custom = color !in PRESETS
    var open by rememberSaveable { mutableStateOf(custom) }
    val primary = MaterialTheme.colorScheme.primary

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PRESETS.forEach { preset ->
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color(preset))
                        .border(if (preset == color) 3.dp else 1.dp, primary, CircleShape)
                        .clickable { onChange(preset) },
                )
            }
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Brush.sweepGradient(HUES))
                    .border(if (custom) 3.dp else 1.dp, primary, CircleShape)
                    .clickable { open = !open }
                    .semantics { contentDescription = "กำหนดสีเอง" },
            )
        }
        if (open) CustomColor(color, onChange)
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
