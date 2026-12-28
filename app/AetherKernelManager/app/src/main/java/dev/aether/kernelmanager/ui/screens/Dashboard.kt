package dev.aether.kernelmanager.ui.screens

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.ui.components.InfoRow
import dev.aether.kernelmanager.ui.components.Meter
import dev.aether.kernelmanager.ui.components.SectionCard
import dev.aether.kernelmanager.ui.components.StatTile
import dev.aether.kernelmanager.ui.components.WriteGate
import dev.aether.kernelmanager.ui.components.celsius
import dev.aether.kernelmanager.ui.components.hz
import dev.aether.kernelmanager.ui.components.khz
import dev.aether.kernelmanager.viewmodel.UiState

@Composable
fun DashboardScreen(state: UiState) {
    val s = state.snapshot
    val aether = s?.identity?.aether
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard(
            title = aether?.name ?: "Kernel",
            icon = Icons.Outlined.DeveloperBoard,
            container = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Text(s?.identity?.release ?: System.getProperty("os.version").orEmpty(),
                style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                when {
                    aether != null -> "Aether Kernel detected · interface v${aether.api ?: "?"}"
                    s == null -> "Reading kernel…"
                    else -> "Aether Kernel not detected: controls use standard kernel interfaces only"
                },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            InfoRow("Root", when (state.root) {
                RootState.GRANTED -> "Granted"; RootState.DENIED -> "Denied"
                RootState.NOT_INSTALLED -> "Not installed"; RootState.UNKNOWN -> "Checking…"
            })
            InfoRow("Active profile", state.activeProfile?.title ?: "None (manual or stock)")
        }
        WriteGate(state)

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            StatTile("CPU temp", celsius(s?.cpuTempC), Modifier.weight(1f))
            StatTile("GPU", hz(s?.gpu?.curFreq), Modifier.weight(1f), supporting = s?.gpu?.busyPercent?.let { "$it% busy" })
            StatTile("Battery", state.battery?.levelPercent?.let { "$it%" } ?: "—", Modifier.weight(1f),
                supporting = celsius(state.battery?.tempC))
        }

        SectionCard("CPU", icon = Icons.Outlined.Speed) {
            if (s == null || s.cpu.isEmpty()) Text("CPU frequency interface not readable${if (state.root != RootState.GRANTED) " without root" else ""}.")
            s?.cpu?.forEach { p ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    InfoRow(p.label, "${khz(p.curFreq)} · ${p.governor ?: "—"}")
                    val max = p.hwMaxFreq ?: p.availableFreqs.lastOrNull()
                    if (max != null && p.curFreq != null) Meter(p.curFreq.toFloat() / max)
                }
            }
        }

        SectionCard("Battery", icon = Icons.Outlined.BatteryChargingFull) {
            val b = state.battery
            InfoRow("Level", b?.levelPercent?.let { "$it%" })
            InfoRow("Status", b?.status)
            InfoRow("Temperature", celsius(b?.tempC))
            InfoRow("Voltage", b?.voltageMv?.let { "$it mV" })
            InfoRow("Current", b?.currentMa?.let { "$it mA" })
            InfoRow("Health", b?.health)
        }

        SectionCard("Device", icon = Icons.Outlined.PhoneAndroid) {
            InfoRow("Model", "${Build.MANUFACTURER} ${Build.MODEL}")
            InfoRow("Board", Build.DEVICE)
            InfoRow("Platform", Build.BOARD)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) InfoRow("SoC", "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}")
            InfoRow("Bootloader", Build.BOOTLOADER)
            InfoRow("Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        }

        s?.memory?.meminfoKb?.let { m ->
            val total = m["MemTotal"]; val avail = m["MemAvailable"]
            if (total != null && avail != null) SectionCard("Memory", icon = Icons.Outlined.Memory) {
                InfoRow("In use", "${(total - avail) / 1024} MB of ${total / 1024} MB")
                Meter((total - avail).toFloat() / total)
            }
        }
    }
}
