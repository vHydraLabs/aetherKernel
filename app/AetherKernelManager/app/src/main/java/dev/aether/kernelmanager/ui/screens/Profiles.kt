package dev.aether.kernelmanager.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Balance
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.IconBadge
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.IosAlert
import dev.aether.kernelmanager.ui.ios.IosSwitch
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Motion
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PickerRow
import dev.aether.kernelmanager.ui.ios.pressable
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.ui.theme.Palette
import dev.aether.kernelmanager.viewmodel.UiState

private fun Profile.icon() = when (this) {
    Profile.BALANCED -> Icons.Rounded.Balance
    Profile.BATTERY -> Icons.Rounded.BatterySaver
    Profile.PERFORMANCE -> Icons.Rounded.Bolt
    Profile.GAMING -> Icons.Rounded.SportsEsports
    Profile.CUSTOM -> Icons.Rounded.Tune
}

private fun Profile.color(c: Palette) = when (this) {
    Profile.BALANCED -> c.accent
    Profile.BATTERY -> c.green
    Profile.PERFORMANCE -> c.orange
    Profile.GAMING -> c.purple
    Profile.CUSTOM -> c.indigo
}

@Composable
fun ProfilesScreen(
    state: UiState,
    scroll: ScrollState,
    onApply: (Profile) -> Unit,
    onSaveCustom: () -> Unit,
    onRestore: () -> Unit,
    onBootProfile: (Profile?) -> Unit,
) {
    val c = Ios.colors
    val enabled = state.canWrite && !state.busy
    var confirmRestore by remember { mutableStateOf(false) }
    Page("Profiles", scroll) {
        WriteGate(state)
        if (!state.hasDefaults) Banner("Stock values are recorded the first time the app reads the kernel after a boot. " +
            "Profiles become available once they are.", Icons.Rounded.Info, c.accent)

        // Control Center-style tiles, two per row.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Profile.entries.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { p ->
                        val available = if (p == Profile.CUSTOM) state.hasCustom else state.hasDefaults
                        ProfileTile(p, state.activeProfile == p, enabled && available, Modifier.weight(1f)) { onApply(p) }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
            Text("Profiles only pick values from the kernel's own tables, never raise a limit above stock and always " +
                "switch the GPU overclock off. Thermal protection is never changed.",
                style = Ios.type.footnote, color = c.secondaryLabel, modifier = Modifier.padding(horizontal = 4.dp))
        }

        InsetGroup("Apply at boot", footer = "Off by default. When on, the chosen profile is applied a few seconds after boot. " +
            "If a boot-time apply ever fails to finish, this switches itself off and the kernel stays stock.") {
            item(BadgeInset) {
                ListRow("Apply at boot", icon = Icons.Rounded.PowerSettingsNew, iconColor = c.green, trailing = {
                    IosSwitch(state.bootProfile != null, { on -> onBootProfile(if (on) state.activeProfile ?: Profile.BALANCED else null) }, state.canWrite)
                })
            }
            state.bootProfile?.let { bp ->
                item {
                    val names = Profile.entries.filter { it != Profile.CUSTOM || state.hasCustom }
                    PickerRow("Profile", names.map { it.title }, bp.title, state.canWrite, { t -> onBootProfile(Profile.entries.first { it.title == t }) })
                }
            }
            if (state.bootGuardTripped) item(BadgeInset) {
                ListRow("Switched off after an unfinished boot-time apply", icon = Icons.Rounded.Warning, iconColor = c.orange)
            }
        }

        InsetGroup(footer = "Restore writes back the stock values recorded at boot. Rebooting also restores stock, unless Apply at boot is on.") {
            item(BadgeInset) {
                ListRow("Save current settings as Custom", icon = Icons.Rounded.Save, iconColor = c.indigo, titleColor = c.accent,
                    enabled = state.snapshot != null, onClick = onSaveCustom)
            }
            item(BadgeInset) {
                ListRow("Restore stock settings", icon = Icons.Rounded.RestartAlt, iconColor = c.red, titleColor = c.red,
                    enabled = enabled && state.hasDefaults, onClick = { confirmRestore = true })
            }
        }
    }
    if (confirmRestore) IosAlert(
        title = "Restore stock settings?",
        message = "CPU, GPU, I/O and swappiness go back to the values recorded at boot, and the GPU overclock is switched off.",
        confirm = "Restore", onConfirm = onRestore, onDismiss = { confirmRestore = false }, destructive = true,
    )
}

@Composable
private fun ProfileTile(p: Profile, active: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = Ios.colors
    val tint = p.color(c)
    val bg by animateColorAsState(if (active) tint else c.group, Motion.smooth(), label = "tile")
    val fg = if (active) Color.White else c.label
    val ring by animateFloatAsState(if (active) 1f else 0f, Motion.bouncy(), label = "ring")
    val shape = RoundedCornerShape(26.dp)
    Column(
        modifier
            .alpha(if (enabled || active) 1f else 0.45f)
            .pressable(enabled, scaleTo = 0.94f, onClick = onClick)
            .clip(shape)
            .background(bg)
            .border((2 * ring).dp, Color.White.copy(alpha = 0.35f * ring), shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (active) {
                Icon(p.icon(), null, tint = Color.White, modifier = Modifier.size(30.dp))
            } else IconBadge(p.icon(), tint)
            Spacer(Modifier.weight(1f))
            if (active) Icon(Icons.Rounded.CheckCircle, null, tint = Color.White, modifier = Modifier.size(22.dp))
        }
        Text(p.title, style = Ios.type.headline, color = fg)
        Text(p.summary, style = Ios.type.footnote, color = if (active) Color.White.copy(alpha = 0.85f) else c.secondaryLabel,
            minLines = 3, maxLines = 3)
        Spacer(Modifier.height(0.dp))
    }
}
