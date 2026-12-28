package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BatterySaver
import androidx.compose.material.icons.outlined.Balance
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.SportsEsports
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.ui.components.ChoiceChips
import dev.aether.kernelmanager.ui.components.Notice
import dev.aether.kernelmanager.ui.components.SectionCard
import dev.aether.kernelmanager.ui.components.WriteGate
import dev.aether.kernelmanager.viewmodel.UiState

private fun Profile.icon() = when (this) {
    Profile.BALANCED -> Icons.Outlined.Balance
    Profile.BATTERY -> Icons.Outlined.BatterySaver
    Profile.PERFORMANCE -> Icons.Outlined.Bolt
    Profile.GAMING -> Icons.Outlined.SportsEsports
    Profile.CUSTOM -> Icons.Outlined.Tune
}

@Composable
fun ProfilesScreen(
    state: UiState,
    onApply: (Profile) -> Unit,
    onSaveCustom: () -> Unit,
    onRestore: () -> Unit,
    onBootProfile: (Profile?) -> Unit,
) {
    val enabled = state.canWrite && !state.busy
    var confirmRestore by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WriteGate(state)
        Notice("Profiles only pick values from the kernel's own tables and never raise a limit above stock. " +
            "Thermal protection is never changed.")
        if (!state.hasDefaults) Notice("Stock values are recorded the first time the app reads the kernel after a boot. " +
            "Balanced is available once they are.")
        Profile.entries.forEach { p ->
            val available = when (p) { Profile.BALANCED -> state.hasDefaults; Profile.CUSTOM -> state.hasCustom; else -> state.hasDefaults }
            ProfileCard(p, active = state.activeProfile == p, enabled = enabled && available) { onApply(p) }
        }
        SectionCard("Custom profile", icon = Icons.Outlined.Tune) {
            Text("Set CPU, GPU, I/O and memory controls by hand, then save them here as your Custom profile.",
                style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = onSaveCustom, enabled = state.snapshot != null) { Text("Save current settings as Custom") }
        }
        SectionCard("Apply at boot", icon = Icons.Outlined.Bolt) {
            Text("Off by default. When on, the chosen profile is applied a few seconds after boot. If a boot-time apply " +
                "ever fails to finish, this switches itself off and the kernel stays stock.",
                style = MaterialTheme.typography.bodyMedium)
            if (state.bootGuardTripped) Notice("Apply at boot was switched off because the last boot-time apply did not finish.")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Apply at boot", Modifier.weight(1f))
                Switch(checked = state.bootProfile != null, enabled = state.canWrite,
                    onCheckedChange = { on -> onBootProfile(if (on) state.activeProfile ?: Profile.BALANCED else null) })
            }
            state.bootProfile?.let { bp ->
                ChoiceChips(Profile.entries.filter { it != Profile.CUSTOM || state.hasCustom }.map { it.title }, bp.title, state.canWrite) { t ->
                    onBootProfile(Profile.entries.first { it.title == t })
                }
            }
        }
        SectionCard("Restore defaults", icon = Icons.Outlined.RestartAlt) {
            Text("Writes back the stock values recorded at boot. Rebooting also restores stock, unless Apply at boot is on.",
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { confirmRestore = true }, enabled = enabled && state.hasDefaults) { Text("Restore stock settings") }
        }
    }
    if (confirmRestore) AlertDialog(
        onDismissRequest = { confirmRestore = false },
        title = { Text("Restore stock settings?") },
        text = { Text("CPU, GPU, I/O and swappiness go back to the values recorded at boot.") },
        confirmButton = { TextButton(onClick = { confirmRestore = false; onRestore() }) { Text("Restore") } },
        dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("Cancel") } },
    )
}

@Composable
private fun ProfileCard(p: Profile, active: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val colors = if (active) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    else CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)
    Card(onClick = onClick, enabled = enabled, shape = if (active) MaterialTheme.shapes.extraLarge else MaterialTheme.shapes.large,
        colors = colors, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(p.icon(), null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 16.dp)) {
                Text(p.title, style = MaterialTheme.typography.titleMedium)
                Text(p.summary, style = MaterialTheme.typography.bodyMedium)
            }
            if (active) Text("Active", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}
