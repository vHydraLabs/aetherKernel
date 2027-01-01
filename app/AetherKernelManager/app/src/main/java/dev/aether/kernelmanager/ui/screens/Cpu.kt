package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.CpuPolicy
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.Bar
import dev.aether.kernelmanager.ui.ios.GroupContent
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PickerRow
import dev.aether.kernelmanager.ui.ios.khz
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState

private val GOVERNOR_HELP = mapOf(
    "schedutil" to "Follows scheduler (WALT) load. Stock choice on this device.",
    "performance" to "Holds the maximum allowed frequency. More heat and drain.",
    "powersave" to "Holds the minimum allowed frequency.",
    "conservative" to "Steps frequency gradually with load.",
    "ondemand" to "Jumps to high frequency under load, then backs off.",
    "userspace" to "Frequency is set by a userspace daemon; nothing here sets it.",
)

@Composable
fun CpuScreen(state: UiState, scroll: ScrollState, onGovernor: (CpuPolicy, String) -> Unit, onLimits: (CpuPolicy, Long, Long) -> Unit) {
    val s = state.snapshot
    Page("Processor", scroll, subtitle = "Snapdragon 865 · Kryo 585") {
        WriteGate(state)
        if (s == null || s.cpu.isEmpty()) {
            Banner("No cpufreq policies are readable.", Icons.Rounded.Info, Ios.colors.gray)
            return@Page
        }
        s.cpu.forEach { p -> Policy(p, state.canWrite && !state.busy, onGovernor, onLimits) }
        Banner("Frequencies come from the SM8250 hardware table (cpufreq-hw), which signed firmware programs: " +
            "CPU overclocking is not possible on this SoC. Thermal and LMh limits can lower the real clock at any time.",
            Icons.Rounded.Thermostat, Ios.colors.accent)
    }
}

@Composable
private fun Policy(p: CpuPolicy, enabled: Boolean, onGovernor: (CpuPolicy, String) -> Unit, onLimits: (CpuPolicy, Long, Long) -> Unit) {
    val c = Ios.colors
    InsetGroup(p.label, footer = p.governor?.let { GOVERNOR_HELP[it] }) {
        item(BadgeInset) {
            androidx.compose.foundation.layout.Column {
                ListRow("Now", value = khz(p.curFreq), icon = Icons.Rounded.Speed, iconColor = c.orange)
                p.hwMaxFreq?.let { mx -> p.curFreq?.let { Box(Modifier.padding(start = BadgeInset, end = 16.dp, bottom = 12.dp)) { Bar(it.toFloat() / mx, c.orange) } } }
            }
        }
        item { ListRow("Hardware range", value = "${khz(p.hwMinFreq)} – ${khz(p.hwMaxFreq)}") }
        p.dcvshLimit?.let { item { ListRow("Firmware (LMh) cap", value = khz(it)) } }
        item {
            PickerRow("Governor", p.availableGovernors, p.governor, enabled, { onGovernor(p, it) }, describe = { GOVERNOR_HELP[it] })
        }
        item { GroupContent { FrequencyRange(p.availableFreqs, p.minFreq, p.maxFreq, enabled, ::khz) { lo, hi -> onLimits(p, lo, hi) } } }
        if (p.timeInState.isNotEmpty()) {
            val total = p.timeInState.values.sum().coerceAtLeast(1)
            item {
                GroupContent {
                    androidx.compose.material3.Text("Time at each frequency since boot (${formatDuration(total)})",
                        style = Ios.type.footnote, color = c.secondaryLabel)
                    p.timeInState.entries.sortedBy { it.key }.forEach { (f, t) ->
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.material3.Text(khz(f), style = Ios.type.footnote, color = c.label, modifier = Modifier.padding(end = 12.dp))
                            Box(Modifier.weight(1f)) { Bar(t.toFloat() / total, c.accent) }
                            androidx.compose.material3.Text("${t * 100 / total}% · ${formatDuration(t)}", style = Ios.type.footnote, color = c.secondaryLabel, modifier = Modifier.padding(start = 12.dp))
                        }
                    }
                }
            }
        }
    }
}

/** cpufreq stats count in 10 ms units. */
internal fun formatDuration(units10ms: Long): String {
    val s = units10ms / 100
    return when {
        s >= 3600 -> "${s / 3600} h ${s % 3600 / 60} min"
        s >= 60 -> "${s / 60} min"
        else -> "$s s"
    }
}
