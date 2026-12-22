package com.photowidget.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** พื้นลายตารางสำหรับดูส่วนโปร่งใสของรูป PNG */
internal fun Modifier.checkerboard(
    tile: Dp = 8.dp,
    light: Color = Color(0xFFE6E6E6),
    dark: Color = Color(0xFFC9C9C9),
): Modifier = drawBehind {
    drawRect(light)
    val cell = tile.toPx()
    if (cell <= 0f) return@drawBehind
    val cols = (size.width / cell).toInt() + 1
    val rows = (size.height / cell).toInt() + 1
    for (row in 0 until rows) {
        val startCol = row % 2
        var col = startCol
        while (col < cols) {
            drawRect(
                color = dark,
                topLeft = Offset(col * cell, row * cell),
                size = Size(cell, cell),
            )
            col += 2
        }
    }
}
