package dev.aether.kernelmanager.ui.screens

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.R
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.ui.ios.Bar
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.GroupContent
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.Ring
import dev.aether.kernelmanager.ui.ios.bytes
import dev.aether.kernelmanager.ui.ios.celsius
import dev.aether.kernelmanager.ui.ios.glass
import dev.aether.kernelmanager.ui.ios.LocalHaze
import androidx.compose.runtime.CompositionLocalProvider
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import dev.aether.kernelmanager.ui.ios.hz
import dev.aether.kernelmanager.ui.ios.khz
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState

@Composable
fun DashboardScreen(state: UiState, scroll: ScrollState) {
    val c = Ios.colors
    val s = state.snapshot
    val aether = s?.identity?.aether
    Page("Aether", scroll, subtitle = aether?.let { "Kernel ${it.version} · Rio de Janeiro" } ?: "Kernel manager · Rio de Janeiro") {
        Hero(state)
        WriteGate(state)

        // Activity-style rings: CPU (busiest cluster's clock), GPU load, battery.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            val cpu = s?.cpu?.mapNotNull { p -> p.curFreq?.let { f -> (p.hwMaxFreq ?: p.availableFreqs.lastOrNull())?.let { f.toFloat() / it } } }?.maxOrNull()
            RingTile("CPU", celsius(s?.cpuTempC), cpu ?: 0f, c.orange, Modifier.weight(1f))
            RingTile("GPU", s?.gpu?.busyPercent?.let { "$it% busy" } ?: hz(s?.gpu?.curFreq), (s?.gpu?.busyPercent ?: 0) / 100f, c.teal, Modifier.weight(1f))
            RingTile("Battery", state.battery?.levelPercent?.let { "$it%" } ?: "—", (state.battery?.levelPercent ?: 0) / 100f, c.green, Modifier.weight(1f))
        }

        InsetGroup("Processor", footer = "Live clocks. Thermal and LMh limits stay in control at all times.") {
            if (s == null || s.cpu.isEmpty()) item { ListRow("CPU frequency interface not readable", subtitle = if (state.root != RootState.GRANTED) "Root is needed on this ROM" else null) }
            s?.cpu?.forEach { p ->
                item(BadgeInset) {
                    Column {
                        ListRow(p.label, value = khz(p.curFreq), subtitle = p.governor, icon = Icons.Rounded.Speed, iconColor = c.orange)
                        val max = p.hwMaxFreq ?: p.availableFreqs.lastOrNull()
                        if (max != null && p.curFreq != null) Box(Modifier.padding(start = BadgeInset, end = 16.dp, bottom = 12.dp)) {
                            Bar(p.curFreq.toFloat() / max, c.orange)
                        }
                    }
                }
            }
        }

        InsetGroup("Status") {
            item(BadgeInset) { ListRow("Root", value = when (state.root) {
                RootState.GRANTED -> "Granted"; RootState.DENIED -> "Denied"
                RootState.NOT_INSTALLED -> "Not installed"; RootState.UNKNOWN -> "Checking…"
            }, icon = Icons.Rounded.Shield, iconColor = if (state.root == RootState.GRANTED) c.green else c.gray) }
            item(BadgeInset) { ListRow("Profile", value = state.activeProfile?.title ?: "Stock / manual", icon = Icons.Rounded.Tune, iconColor = c.indigo) }
            s?.gpu?.takeIf { it.ocAvailable }?.let { g ->
                item(BadgeInset) { ListRow("GPU overclock", value = if (g.ocEnabled) "On · ${hz(g.ocHz)}" else "Off",
                    icon = Icons.Rounded.DeveloperBoard, iconColor = if (g.ocEnabled) c.pink else c.gray) }
            }
            s?.memory?.meminfoKb?.let { m ->
                val total = m["MemTotal"]; val avail = m["MemAvailable"]
                if (total != null && avail != null) item(BadgeInset) {
                    ListRow("Memory", value = "${bytes((total - avail) * 1024)} of ${bytes(total * 1024)}", icon = Icons.Rounded.Memory, iconColor = c.purple)
                }
            }
        }

        InsetGroup("Battery") {
            val b = state.battery
            item(BadgeInset) { ListRow("Level", value = b?.levelPercent?.let { "$it% · ${b.status}" }, icon = Icons.Rounded.BatteryChargingFull, iconColor = c.green) }
            item { ListRow("Temperature", value = celsius(b?.tempC)) }
            item { ListRow("Voltage", value = b?.voltageMv?.let { "$it mV" } ?: "—") }
            item { ListRow("Current", value = b?.currentMa?.let { "$it mA" } ?: "—") }
            item { ListRow("Health", value = b?.health ?: "—") }
        }

        InsetGroup("Device") {
            item(BadgeInset) { ListRow("Model", value = "${Build.MANUFACTURER} ${Build.MODEL}", icon = Icons.Rounded.PhoneAndroid, iconColor = c.gray) }
            item { ListRow("Board", value = Build.DEVICE) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) item { ListRow("SoC", value = "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}") }
            item { ListRow("Bootloader", value = Build.BOOTLOADER) }
            item { ListRow("Android", value = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})") }
            aether?.let { a -> item { ListRow("Kernel built for", value = romFamilyLabel(a.base)) } }
        }
        StatsSection(state)
    }
}

@Composable
private fun Hero(state: UiState) {
    val s = state.snapshot
    val aether = s?.identity?.aether
    val shape = RoundedCornerShape(30.dp)
    val local = rememberHazeState()
    Box(Modifier.fillMaxWidth().height(240.dp).clip(shape)) {
        Image(painterResource(R.drawable.hero_rio), null, contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize().hazeSource(local))
        CompositionLocalProvider(LocalHaze provides local) { Column(
            Modifier.align(Alignment.BottomStart).padding(12.dp).fillMaxWidth()
                .glass(RoundedCornerShape(22.dp), tint = Color(0xFF101418)).padding(16.dp),
        ) {
            Text(aether?.name ?: "Kernel", style = Ios.type.title3, color = Color.White)
            Text(s?.identity?.release ?: System.getProperty("os.version").orEmpty(), style = Ios.type.footnote,
                color = Color.White.copy(alpha = 0.85f), maxLines = 1)
            Text(
                when {
                    aether != null -> "Aether interface v${aether.api ?: "?"}" + (aether.base?.let { " · ${romFamilyShort(it)}" } ?: "")
                    s == null -> "Reading kernel…"
                    else -> "Standard kernel interfaces"
                },
                style = Ios.type.footnote, fontWeight = FontWeight.SemiBold, color = Color.White,
            )
        } }
    }
}

@Composable
private fun RingTile(label: String, value: String, fraction: Float, color: Color, modifier: Modifier) {
    val c = Ios.colors
    Column(
        modifier.clip(RoundedCornerShape(26.dp)).background(c.group).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Ring(fraction, color, Modifier.size(64.dp), stroke = 9.dp)
        Text(label, style = Ios.type.subheadline, fontWeight = FontWeight.SemiBold, color = c.label)
        Text(value, style = Ios.type.caption, color = c.secondaryLabel, maxLines = 1)
    }
}
