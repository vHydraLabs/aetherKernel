package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.auto.TempSample
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.stats.Stats
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.GroupContent
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.celsius
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Battery health, temperature history and wake locks (Stats, AutoStore). */
@Composable
fun StatsSection(state: UiState) {
    val c = Ios.colors
    val context = LocalContext.current
    val app = context.applicationContext as AetherApp
    var health by remember { mutableStateOf<Stats.BatteryHealth?>(null) }
    var wake by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    val temps = remember { app.auto.temps }

    LaunchedEffect(state.root) {
        if (state.root != RootState.GRANTED) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            health = Stats.parseBattery(app.shell.run(Stats.batteryScript()).output)
            val pm = context.packageManager
            wake = Stats.parseWakeLocks(app.shell.run("dumpsys power", 5_000).output).map { w ->
                val who = w.uid?.let { uid ->
                    pm.getPackagesForUid(uid)?.firstOrNull()?.let { p ->
                        runCatching { pm.getApplicationLabel(pm.getApplicationInfo(p, 0)).toString() }.getOrDefault(p)
                    } ?: if (uid < 10000) "System" else "uid $uid"
                } ?: "System"
                who to w.tag
            }
        }
    }

    InsetGroup("Battery health", footer = "Capacity: what the battery holds now compared with when new, as the fuel " +
        "gauge estimates it; it gets more precise after full charges. Charge cycles are counted only by Samsung's system.") {
        item(BadgeInset) {
            ListRow("Capacity", value = health?.capacityPercent?.let { "$it %" } ?: "—", icon = Icons.Rounded.BatteryStd, iconColor = c.green)
        }
        health?.cycles?.let { n -> item { ListRow("Charge cycles", value = "$n") } }
    }

    InsetGroup("Temperature", footer = "One sample a minute while the screen is on, with the app watcher on (Apps). Last four hours of use.") {
        if (temps.size < 2) {
            item(BadgeInset) { ListRow("No history yet", icon = Icons.Rounded.Thermostat, iconColor = c.orange) }
        } else {
            item {
                GroupContent {
                    TempChart(temps, c.orange, c.green)
                    Row {
                        Text("CPU  ", style = Ios.type.footnote, color = c.orange)
                        Text("Battery  ", style = Ios.type.footnote, color = c.green)
                        val cpuMax = temps.mapNotNull { it.cpuC }.maxOrNull()
                        val batMax = temps.mapNotNull { it.batteryC }.maxOrNull()
                        Text("max ${celsius(cpuMax)} · ${celsius(batMax)}", style = Ios.type.footnote, color = c.secondaryLabel)
                    }
                }
            }
        }
    }

    InsetGroup("Keeping the phone awake", footer = "Wake locks held right now. A wake lock stops the phone from sleeping " +
        "while it is held; one that stays for long with the screen off costs battery.") {
        if (wake.isEmpty()) item(BadgeInset) { ListRow(if (state.root == RootState.GRANTED) "None right now" else "Needs root", icon = Icons.Rounded.Bedtime, iconColor = c.indigo) }
        wake.take(12).forEach { (who, tag) -> item(BadgeInset) { ListRow(who, subtitle = tag, icon = Icons.Rounded.Bedtime, iconColor = c.indigo) } }
    }
}

@Composable
private fun TempChart(temps: List<TempSample>, cpuColor: Color, batColor: Color) {
    val grid = Ios.colors.separator
    Canvas(Modifier.fillMaxWidth().height(120.dp)) {
        val all = temps.flatMap { listOfNotNull(it.cpuC, it.batteryC) }
        if (all.isEmpty()) return@Canvas
        val lo = (all.min() - 2).coerceAtMost(25.0)
        val hi = (all.max() + 2).coerceAtLeast(lo + 10)
        val t0 = temps.first().at.toFloat()
        val span = (temps.last().at - temps.first().at).coerceAtLeast(1).toFloat()
        for (i in 0..3) {
            val y = size.height * i / 3
            drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        fun line(sel: (TempSample) -> Double?, color: Color) {
            val path = Path()
            var started = false
            temps.forEach { s ->
                val v = sel(s) ?: return@forEach
                val x = (s.at - t0) / span * size.width
                val y = (size.height * (1 - (v - lo) / (hi - lo))).toFloat()
                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
            }
            drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
        }
        line({ it.batteryC }, batColor)
        line({ it.cpuC }, cpuColor)
    }
}
