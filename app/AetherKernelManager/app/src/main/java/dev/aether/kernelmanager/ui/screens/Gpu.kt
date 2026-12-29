package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.GpuInfo
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.Bar
import dev.aether.kernelmanager.ui.ios.GroupContent
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.IosAlert
import dev.aether.kernelmanager.ui.ios.IosSwitch
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PickerRow
import dev.aether.kernelmanager.ui.ios.celsius
import dev.aether.kernelmanager.ui.ios.hz
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState

private val GPU_GOV_HELP = mapOf(
    "msm-adreno-tz" to "Qualcomm's Adreno governor (stock). Recommended.",
    "performance" to "Holds the maximum allowed GPU frequency. More heat and drain.",
    "powersave" to "Holds the minimum allowed GPU frequency.",
    "simple_ondemand" to "Generic load-based devfreq governor.",
    "userspace" to "Frequency is set from userspace; nothing here sets it.",
)

@Composable
fun GpuScreen(state: UiState, scroll: ScrollState, onGovernor: (String) -> Unit, onLimits: (Long, Long) -> Unit, onOverclock: (Boolean) -> Unit) {
    val c = Ios.colors
    val g = state.snapshot?.gpu
    val enabled = state.canWrite && !state.busy
    Page("Graphics", scroll, subtitle = g?.model ?: "Adreno 650") {
        WriteGate(state)
        if (g == null) {
            Banner("The Adreno (kgsl) interface is not readable.", Icons.Rounded.Info, c.gray)
            return@Page
        }
        InsetGroup("Now") {
            item(BadgeInset) {
                Column {
                    ListRow("Clock", value = hz(g.curFreq), icon = Icons.Rounded.ViewInAr, iconColor = c.teal)
                    g.busyPercent?.let { Box(Modifier.padding(start = BadgeInset, end = 16.dp, bottom = 12.dp)) { Bar(it / 100f, c.teal) } }
                }
            }
            item { ListRow("Load", value = g.busyPercent?.let { "$it%" } ?: "—") }
            item { ListRow("Temperature", value = celsius(g.tempC)) }
            g.thermalPwrLevel?.let { item { ListRow("Thermal level", value = if (it == 0) "No thermal cap" else "Capped (level $it)") } }
            item { ListRow("Table", subtitle = g.availableFreqs.joinToString(" · ") { (it / 1_000_000).toString() }.ifEmpty { null }?.let { "$it MHz" }) }
        }

        if (g.ocAvailable) Overclock(g, enabled, onOverclock)

        if (g.devfreqDir == null) {
            Banner("GPU devfreq controls are not exposed by this kernel.", Icons.Rounded.Info, c.gray)
            return@Page
        }
        InsetGroup("Control", footer = g.governor?.let { GPU_GOV_HELP[it] }) {
            item { PickerRow("Governor", g.availableGovernors, g.governor, enabled, onGovernor, describe = { GPU_GOV_HELP[it] }) }
            item {
                GroupContent {
                    val table = if (g.ocEnabled) g.availableFreqs else g.stockFreqs
                    FrequencyRange(table, g.minFreq, g.maxFreq, enabled, ::hz) { lo, hi -> onLimits(lo, hi) }
                }
            }
        }
    }
}

@Composable
private fun Overclock(g: GpuInfo, enabled: Boolean, onOverclock: (Boolean) -> Unit) {
    val c = Ios.colors
    var confirm by remember { mutableStateOf(false) }
    InsetGroup(
        "Overclock",
        footer = "Experimental. Adds one ${hz(g.ocHz)} step at the RPMh TURBO voltage level above this chip's " +
            "${hz(g.stockFreqs.lastOrNull())} stock top. Thermal throttling and LMh stay in charge. It is off at every boot, " +
            "and profiles switch it off. Not every chip is stable: if games crash or the screen glitches, turn it off.",
    ) {
        item(BadgeInset) {
            ListRow(
                "${hz(g.ocHz)} GPU level", subtitle = if (g.ocEnabled) "On" else "Off · stock clocks",
                icon = Icons.Rounded.Bolt, iconColor = if (g.ocEnabled) c.pink else c.gray,
                trailing = { IosSwitch(g.ocEnabled, { on -> if (on) confirm = true else onOverclock(false) }, enabled, onColor = c.pink) },
            )
        }
    }
    if (confirm) IosAlert(
        title = "Enable GPU overclock?",
        message = "The GPU may run at ${hz(g.ocHz)}, above Qualcomm's rating for this chip. Expect more heat and drain. " +
            "It turns off by itself on reboot.",
        confirm = "Enable",
        onConfirm = { onOverclock(true) },
        onDismiss = { confirm = false },
        destructive = true,
    )
}
