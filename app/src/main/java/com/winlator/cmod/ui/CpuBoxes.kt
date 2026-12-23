package com.winlator.cmod.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.hairlineColor

private val GAP = 6.dp
private val SMALLEST = 38.dp
private val LARGEST = 52.dp

/** How many boxes go into one row of [width]dp: all cores when they are wide enough to tap, else half of them, and so on. */
internal fun cpuColumns(count: Int, width: Float): Int {
    var columns = count.coerceAtLeast(1)
    while (columns > 1 && (width - GAP.value * (columns - 1)) / columns < SMALLEST.value) columns = (columns + 1) / 2
    return columns
}

/** The processor cores as a row of small square switches; every core is visible without scrolling. */
@Composable
internal fun CpuBoxes(selected: List<Boolean>, onToggle: (Int, Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = cpuColumns(selected.size, maxWidth.value)
        val side = min(LARGEST, (maxWidth - GAP * (columns - 1)) / columns)
        Column(verticalArrangement = Arrangement.spacedBy(GAP)) {
            selected.indices.chunked(columns).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(GAP)) {
                    row.forEach { index -> CpuBox(index, selected[index], side) { onToggle(index, !selected[index]) } }
                }
            }
        }
    }
}

@Composable
private fun CpuBox(index: Int, on: Boolean, side: androidx.compose.ui.unit.Dp, onClick: () -> Unit) {
    Surface(
        checked = on,
        onCheckedChange = { onClick() },
        modifier = Modifier.size(side).semantics { role = Role.Checkbox; contentDescription = "CPU$index" },
        shape = WinZShapes.Small,
        color = if (on) controlAccentColor() else MaterialTheme.colorScheme.surfaceVariant,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(1.dp, if (on) controlAccentColor() else hairlineColor())
    ) {
        Column(
            Modifier.clearAndSetSemantics {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("CPU", fontSize = 10.sp, lineHeight = 11.sp)
            Text("$index", fontSize = 16.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
