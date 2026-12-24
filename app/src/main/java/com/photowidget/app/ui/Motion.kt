package com.photowidget.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterIsInstance

/*
 * motion ของหน้าตั้งค่า: ทุกอย่างเป็น spring ที่หันกลับกลางทางได้โดยไม่กระโดด
 * Compose ใช้ค่า "ความเร็วแอนิเมชัน" ของเครื่องให้เอง ถ้าผู้ใช้ปิดไว้ทุกอย่างจะไปถึงค่าสุดท้ายทันที
 */

/** [response] คือเวลาคร่าวๆ เป็นวินาที [damping] ยิ่งน้อยยิ่งเด้ง */
internal fun <T> springy(response: Float = .35f, damping: Float = .8f): FiniteAnimationSpec<T> {
    val w = (2 * PI / response).toFloat()
    return spring(dampingRatio = damping, stiffness = w * w)
}

/** พองขึ้นตอนกดแล้วเด้งกลับ แตะเร็วแค่ไหนก็เห็น ต้องวางก่อน clip */
@Composable
internal fun Modifier.swells(source: InteractionSource, by: Float): Modifier {
    val press = remember { Animatable(0f) }
    LaunchedEffect(source) {
        source.interactions.filterIsInstance<PressInteraction>().collectLatest {
            if (it is PressInteraction.Press) {
                press.snapTo(maxOf(press.value, .4f))
                press.animateTo(1f, springy(.26f, .7f))
            } else {
                press.animateTo(0f, springy(.42f, .5f))
            }
        }
    }
    return graphicsLayer {
        val scale = 1f + by * press.value
        scaleX = scale
        scaleY = scale
    }
}

@Composable
internal fun SpringChip(selected: Boolean, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                label,
                // ชิปที่ถูกยืดให้เต็มคอลัมน์ต้องมีข้อความอยู่กลาง
                if (modifier === Modifier) Modifier else Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        },
        modifier = modifier.swells(source, .06f),
        interactionSource = source,
    )
}

@Composable
internal fun SpringTextButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.swells(source, .08f).height(36.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
        interactionSource = source,
    ) { Text(label) }
}

/** ส่วนที่โผล่หรือหายตามค่าที่เลือก */
@Composable
internal fun Reveal(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = expandVertically(springy()) + fadeIn(springy()),
        exit = shrinkVertically(springy(damping = 1f)) + fadeOut(springy(.2f, 1f)),
    ) { content() }
}

/**
 * แท็บแบบแคปซูล [position] เป็นตำแหน่งต่อเนื่อง (0 = แท็บแรก) จึงเลื่อนตามนิ้วที่กำลังปัดได้
 * ขอบหน้าไปก่อนขอบหลัง แคปซูลจึงยืดระหว่างทาง
 */
@Composable
internal fun PillTabs(
    labels: List<String>,
    selected: Int,
    position: () -> Float,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val style = MaterialTheme.typography.labelLarge
    Row(
        modifier
            .fillMaxWidth()
            .clip(CircleShape)
            .background(colors.surfaceVariant)
            .padding(3.dp)
            .drawBehind {
                val at = position().coerceIn(0f, labels.lastIndex.toFloat())
                val base = floor(at)
                val part = at - base
                val width = size.width / labels.size
                val left = (base + part * part) * width
                val right = (base + 1f + 1f - (1f - part) * (1f - part)) * width
                drawRoundRect(
                    colors.primary,
                    topLeft = Offset(left, 0f),
                    size = Size(right - left, size.height),
                    cornerRadius = CornerRadius(size.height / 2f),
                )
            }
            .selectableGroup(),
    ) {
        labels.forEachIndexed { index, label ->
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .selectable(
                        selected = selected == index,
                        interactionSource = source,
                        indication = null,
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    )
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    label,
                    Modifier.swells(source, .1f),
                    style = style,
                    maxLines = 1,
                    // สีตามส่วนที่แคปซูลทับอยู่ อ่านตอนวาดจึงไม่ต้อง recompose ทุกเฟรม
                    color = {
                        val away = abs(position() - index).coerceAtMost(1f)
                        lerp(colors.onSurfaceVariant, colors.onPrimary, 1f - away * away)
                    },
                )
            }
        }
    }
}

/** หัวข้อเล็กกับตัวควบคุมสูงเท่ากัน ใช้วางคู่กันเป็นสองคอลัมน์ [typing] = กำลังพิมพ์อยู่ในช่องนี้ */
@Composable
internal fun SettingCell(
    title: String,
    modifier: Modifier = Modifier,
    typing: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val focus by animateFloatAsState(if (typing) 1f else 0f, springy(.4f, .55f), label = "focus")
    val ring = MaterialTheme.colorScheme.primary
    Column(modifier) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Row(
            Modifier
                .padding(top = 2.dp)
                .fillMaxWidth()
                .height(38.dp)
                .graphicsLayer {
                    scaleX = 1f + .03f * focus
                    scaleY = 1f + .06f * focus
                }
                .drawWithContent {
                    drawContent()
                    // วงแหวนโตขึ้นตอนเริ่มพิมพ์
                    val width = 2.dp.toPx() * focus
                    if (width > 0f) {
                        drawRoundRect(
                            ring,
                            topLeft = Offset(width / 2, width / 2),
                            size = Size(size.width - width, size.height - width),
                            cornerRadius = CornerRadius(size.height / 2),
                            style = Stroke(width),
                        )
                    }
                }
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** ปรับตัวเลขด้วย − / + (กดค้างให้วิ่ง) หรือแตะตัวเลขเพื่อพิมพ์ ไม่ใช้การลากแนวนอน จึงไม่ชนกับการปัดเปลี่ยนแท็บ */
@Composable
internal fun NumberSetting(
    title: String,
    value: Int,
    range: IntRange,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onChange: (Int) -> Unit,
) {
    var typing by remember { mutableStateOf(false) }
    val source = remember { MutableInteractionSource() }
    SettingCell(title, modifier, typing) {
        StepButton("−", "ลด$title", enabled && value > range.first) { onChange((value - 1).coerceIn(range)) }
        if (typing) {
            NumberInput(title, value, range, Modifier.weight(1f), onChange) { typing = false }
        } else {
            AnimatedContent(
                targetState = value,
                transitionSpec = {
                    // ค่าเพิ่มดันขึ้นจากข้างล่าง ค่าลดลงมาจากข้างบน
                    val side = if (targetState > initialState) 1 else -1
                    (slideInVertically(springy()) { side * it } + fadeIn(springy(.3f, 1f)))
                        .togetherWith(slideOutVertically(springy()) { -side * it } + fadeOut(springy(.2f, 1f)))
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .swells(source, .25f)
                    .clickable(source, null, enabled, onClickLabel = "พิมพ์ค่า") { typing = true }
                    .semantics { contentDescription = "$title $value dp" },
                contentAlignment = Alignment.Center,
                label = title,
            ) {
                Text(
                    "$it",
                    Modifier.fillMaxWidth().wrapContentHeight(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .35f),
                )
            }
        }
        StepButton("+", "เพิ่ม$title", enabled && value < range.last) { onChange((value + 1).coerceIn(range)) }
    }
}

/** ช่องพิมพ์ตัวเลข ค่ามีผลทันทีที่พิมพ์ ถ้าเกินช่วงใช้ค่าที่ใกล้ที่สุด ถ้าว่างไว้ใช้ค่าเดิม */
@Composable
private fun NumberInput(
    title: String,
    value: Int,
    range: IntRange,
    modifier: Modifier,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val manager = LocalFocusManager.current
    val pop = remember { Animatable(.75f) }
    var focused by remember { mutableStateOf(false) }
    // เลือกไว้ทั้งหมด พิมพ์ทับได้เลย
    var text by remember { mutableStateOf(TextFieldValue("$value", TextRange(0, "$value".length))) }
    val typed = text.text.toIntOrNull()
    LaunchedEffect(Unit) {
        focus.requestFocus()
        pop.animateTo(1f, springy(.35f, .5f))
    }
    // กด − / + ระหว่างพิมพ์: ให้ข้อความตามค่าใหม่
    LaunchedEffect(value) {
        if (text.text.isNotEmpty() && typed?.coerceIn(range) != value) {
            text = TextFieldValue("$value", TextRange("$value".length))
        }
    }
    val colors = MaterialTheme.colorScheme
    BasicTextField(
        value = text,
        onValueChange = { new ->
            val digits = new.text.filter { it in '0'..'9' }.take(2)
            text = if (digits == new.text) new else TextFieldValue(digits, TextRange(digits.length))
            digits.toIntOrNull()?.let { onChange(it.coerceIn(range)) }
        },
        singleLine = true,
        textStyle = MaterialTheme.typography.titleSmall.copy(
            color = if (typed == null || typed in range) colors.onSurface else colors.error,
            textAlign = TextAlign.Center,
        ),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { manager.clearFocus() }),
        modifier = modifier
            .graphicsLayer {
                scaleX = pop.value
                scaleY = pop.value
            }
            .focusRequester(focus)
            .onFocusChanged {
                if (focused && !it.isFocused) onDone()
                focused = it.isFocused
            }
            .semantics { contentDescription = "พิมพ์$title" },
    )
}

/** ตัวเลือกเรียงสามคอลัมน์กว้างเท่ากัน จึงไม่มีตัวที่ตกลงมาบรรทัดเดียวโดดๆ */
@Composable
internal fun <T> ChoiceGrid(options: List<Pair<T, String>>, current: T, onPick: (T) -> Unit) {
    Column {
        options.chunked(3).forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                line.forEach { (value, label) ->
                    SpringChip(value == current, label, Modifier.weight(1f)) { onPick(value) }
                }
                repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun StepButton(sign: String, description: String, enabled: Boolean, onStep: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val step by rememberUpdatedState(onStep)
    var repeated by remember { mutableStateOf(false) }
    LaunchedEffect(pressed) {
        if (!pressed) return@LaunchedEffect
        repeated = false
        delay(400)
        repeated = true
        while (true) {
            step()
            delay(70)
        }
    }
    Box(
        Modifier
            .size(width = 48.dp, height = 38.dp)
            // ปล่อยนิ้วหลังกดค้างต้องไม่นับเพิ่มอีกหนึ่ง
            .clickable(source, LocalIndication.current, enabled, role = Role.Button) { if (!repeated) step() }
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            sign,
            Modifier.swells(source, .3f),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else .35f),
        )
    }
}
