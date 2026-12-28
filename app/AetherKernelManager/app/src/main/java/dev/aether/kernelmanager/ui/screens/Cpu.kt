package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.CpuPolicy
import dev.aether.kernelmanager.ui.components.ChoiceChips
import dev.aether.kernelmanager.ui.components.FrequencyRange
import dev.aether.kernelmanager.ui.components.InfoRow
import dev.aether.kernelmanager.ui.components.Meter
import dev.aether.kernelmanager.ui.components.Notice
import dev.aether.kernelmanager.ui.components.SectionCard
import dev.aether.kernelmanager.ui.components.WriteGate
import dev.aether.kernelmanager.ui.components.khz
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
fun CpuScreen(state: UiState, onGovernor: (CpuPolicy, String) -> Unit, onLimits: (CpuPolicy, Long, Long) -> Unit) {
    val s = state.snapshot
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WriteGate(state)
        Notice("Frequencies come from the SM8250 hardware table (cpufreq-hw). Only stock steps are offered; " +
            "thermal and LMh limits can still lower the real clock at any time.")
        if (s == null || s.cpu.isEmpty()) {
            Notice("No cpufreq policies are readable.")
            return@Column
        }
        s.cpu.forEach { p -> PolicyCard(p, state.canWrite && !state.busy, onGovernor, onLimits) }
    }
}

@Composable
private fun PolicyCard(p: CpuPolicy, enabled: Boolean, onGovernor: (CpuPolicy, String) -> Unit, onLimits: (CpuPolicy, Long, Long) -> Unit) {
    SectionCard(p.label, icon = Icons.Outlined.Speed) {
        InfoRow("Current", khz(p.curFreq))
        p.hwMaxFreq?.let { mx -> p.curFreq?.let { Meter(it.toFloat() / mx) } }
        InfoRow("Hardware range", "${khz(p.hwMinFreq)} – ${khz(p.hwMaxFreq)}")
        InfoRow("Limits", "${khz(p.minFreq)} – ${khz(p.maxFreq)}")
        p.dcvshLimit?.let { InfoRow("Firmware (LMh) cap", khz(it)) }

        HorizontalDivider()
        Text("Governor", style = MaterialTheme.typography.titleSmall)
        if (p.availableGovernors.isEmpty()) Text("Governor list not readable")
        ChoiceChips(p.availableGovernors, p.governor, enabled) { onGovernor(p, it) }
        p.governor?.let { g -> GOVERNOR_HELP[g]?.let { Text(it, style = MaterialTheme.typography.bodySmall) } }

        HorizontalDivider()
        Text("Frequency limits", style = MaterialTheme.typography.titleSmall)
        FrequencyRange(p.availableFreqs, p.minFreq, p.maxFreq, enabled, ::khz) { lo, hi -> onLimits(p, lo, hi) }

        if (p.timeInState.isNotEmpty()) {
            HorizontalDivider()
            Text("Time in state (since boot)", style = MaterialTheme.typography.titleSmall)
            val total = p.timeInState.values.sum().coerceAtLeast(1)
            p.timeInState.entries.sortedByDescending { it.value }.take(5).forEach { (f, t) ->
                InfoRow(khz(f), "${t * 100 / total}%")
            }
        }
    }
}
