package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.ui.components.ChoiceChips
import dev.aether.kernelmanager.ui.components.FrequencyRange
import dev.aether.kernelmanager.ui.components.InfoRow
import dev.aether.kernelmanager.ui.components.Meter
import dev.aether.kernelmanager.ui.components.Notice
import dev.aether.kernelmanager.ui.components.SectionCard
import dev.aether.kernelmanager.ui.components.WriteGate
import dev.aether.kernelmanager.ui.components.celsius
import dev.aether.kernelmanager.ui.components.hz
import dev.aether.kernelmanager.viewmodel.UiState

private val GPU_GOV_HELP = mapOf(
    "msm-adreno-tz" to "Qualcomm's Adreno governor (stock). Recommended.",
    "performance" to "Holds the maximum allowed GPU frequency. More heat and drain.",
    "powersave" to "Holds the minimum allowed GPU frequency.",
    "simple_ondemand" to "Generic load-based devfreq governor.",
    "userspace" to "Frequency is set from userspace; nothing here sets it.",
)

@Composable
fun GpuScreen(state: UiState, onGovernor: (String) -> Unit, onLimits: (Long, Long) -> Unit) {
    val g = state.snapshot?.gpu
    val enabled = state.canWrite && !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WriteGate(state)
        if (g == null) {
            Notice("The Adreno (kgsl) interface is not readable.")
            return@Column
        }
        SectionCard(g.model ?: "Adreno GPU", icon = Icons.Outlined.ViewInAr) {
            InfoRow("Current", hz(g.curFreq))
            g.busyPercent?.let { InfoRow("Load", "$it%"); Meter(it / 100f) }
            InfoRow("Temperature", celsius(g.tempC))
            InfoRow("Limits", "${hz(g.minFreq)} – ${hz(g.maxFreq)}")
            InfoRow("Frequency table", g.availableFreqs.joinToString(" · ") { (it / 1_000_000).toString() }.ifEmpty { null }?.let { "$it MHz" })
            g.thermalPwrLevel?.let { InfoRow("Thermal power level", if (it == 0) "0 (no thermal cap)" else "$it (capped by thermal)") }
        }
        if (g.devfreqDir == null) {
            Notice("GPU devfreq controls are not exposed by this kernel.")
            return@Column
        }
        SectionCard("Governor", icon = Icons.Outlined.Videocam) {
            ChoiceChips(g.availableGovernors, g.governor, enabled) { onGovernor(it) }
            g.governor?.let { gv -> GPU_GOV_HELP[gv]?.let { Text(it, style = MaterialTheme.typography.bodySmall) } }
            HorizontalDivider()
            Text("Frequency limits", style = MaterialTheme.typography.titleSmall)
            FrequencyRange(g.availableFreqs, g.minFreq, g.maxFreq, enabled, ::hz) { lo, hi -> onLimits(lo, hi) }
            Text("The table is the one selected by this chip's speed-bin fuse. Aether does not add GPU frequencies.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
