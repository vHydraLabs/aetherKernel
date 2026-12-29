package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.ButtonStyle
import dev.aether.kernelmanager.ui.ios.IosRangeSlider
import dev.aether.kernelmanager.ui.ios.PillButton
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState
import kotlin.math.roundToInt

/** Explains why controls are read-only; shows nothing when writes are allowed. */
@Composable
fun WriteGate(state: UiState) {
    val text = when {
        !state.deviceSupported -> "Read-only: this device is ${android.os.Build.MODEL}. Changes are enabled only on the Galaxy S20 FE SM-G780G."
        state.root == RootState.NOT_INSTALLED -> "Read-only: no root manager found. Root (Magisk or KernelSU) is required to change kernel settings."
        state.root == RootState.DENIED -> "Read-only: root access was denied. Grant root to Aether Kernel Manager in your root manager, then reopen the app."
        state.root == RootState.UNKNOWN -> "Waiting for root access…"
        else -> return
    }
    Banner(text, Icons.Rounded.Lock, Ios.colors.orange)
}

/**
 * Min/max picker over the kernel's own frequency table: the slider snaps to
 * table entries only, so no value outside the table can be produced.
 */
@Composable
fun FrequencyRange(
    table: List<Long>,
    curMin: Long?,
    curMax: Long?,
    enabled: Boolean,
    format: (Long?) -> String,
    onApply: (Long, Long) -> Unit,
) {
    if (table.size < 2) {
        Text("Frequency table not readable", style = Ios.type.subheadline, color = Ios.colors.secondaryLabel)
        return
    }
    fun idx(v: Long?, fallback: Int) = v?.let { x -> table.indexOfFirst { it >= x }.takeIf { it >= 0 } } ?: fallback
    val startLo = idx(curMin, 0); val startHi = idx(curMax, table.lastIndex)
    var range by remember(table, curMin, curMax) { mutableStateOf(startLo.toFloat()..startHi.toFloat()) }
    val lo = range.start.roundToInt(); val hi = range.endInclusive.roundToInt()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(format(table[lo]), style = Ios.type.subheadline, fontWeight = FontWeight.SemiBold, color = Ios.colors.label)
        Text("  –  ", style = Ios.type.subheadline, color = Ios.colors.secondaryLabel)
        Text(format(table[hi]), style = Ios.type.subheadline, fontWeight = FontWeight.SemiBold, color = Ios.colors.label,
            modifier = Modifier.weight(1f))
        PillButton("Apply", { onApply(table[lo], table[hi]) }, enabled = enabled && (lo != startLo || hi != startHi),
            style = ButtonStyle.Tinted, small = true)
    }
    IosRangeSlider(range, { range = it }, 0f..table.lastIndex.toFloat(), steps = (table.size - 2).coerceAtLeast(0), enabled = enabled)
}
