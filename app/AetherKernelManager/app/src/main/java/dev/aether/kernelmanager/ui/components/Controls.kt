package dev.aether.kernelmanager.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.viewmodel.UiState
import kotlin.math.roundToInt

/**
 * Min/max picker that can only land on entries of [table] (the kernel's own
 * frequency table). Nothing is written until Apply is pressed.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FrequencyRange(
    table: List<Long>,
    currentMin: Long?,
    currentMax: Long?,
    enabled: Boolean,
    format: (Long) -> String,
    onApply: (Long, Long) -> Unit,
) {
    if (table.size < 2) {
        Text("Frequency table not readable", style = MaterialTheme.typography.bodyMedium)
        return
    }
    fun idx(v: Long?, fallback: Int) = v?.let { x -> table.indexOfFirst { it >= x }.takeIf { it >= 0 } } ?: fallback
    val key = "${currentMin}_${currentMax}_${table.size}"
    var range by remember(key) {
        mutableStateOf(idx(currentMin, 0).toFloat()..idx(currentMax, table.lastIndex).toFloat())
    }
    val lo = range.start.roundToInt().coerceIn(0, table.lastIndex)
    val hi = range.endInclusive.roundToInt().coerceIn(lo, table.lastIndex)
    val changed = table[lo] != currentMin || table[hi] != currentMax

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Min ${format(table[lo])}", style = MaterialTheme.typography.labelLarge)
            Text("Max ${format(table[hi])}", style = MaterialTheme.typography.labelLarge)
        }
        RangeSlider(
            value = range,
            onValueChange = { range = it },
            valueRange = 0f..table.lastIndex.toFloat(),
            steps = (table.size - 2).coerceAtLeast(0),
            enabled = enabled,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(enabled = enabled && changed, onClick = {
                range = idx(currentMin, 0).toFloat()..idx(currentMax, table.lastIndex).toFloat()
            }) { Text("Reset") }
            Button(enabled = enabled && changed, onClick = { onApply(table[lo], table[hi]) }) { Text("Apply") }
        }
    }
}

/** Explains, in one place, why controls are read-only. */
@Composable
fun WriteGate(state: UiState) {
    val text = when {
        !state.deviceSupported -> "Read-only: this device is ${android.os.Build.MODEL}. Changes are enabled only on the Galaxy S20 FE SM-G780G."
        state.root == RootState.NOT_INSTALLED -> "Read-only: no root manager found. Root (Magisk or KernelSU) is required to change kernel settings."
        state.root == RootState.DENIED -> "Read-only: root access was denied. Grant root to Aether Kernel Manager in your root manager, then reopen the app."
        state.root == RootState.UNKNOWN -> "Waiting for root access…"
        else -> return
    }
    Notice(text, locked = true)
}
