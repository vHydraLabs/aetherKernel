package dev.aether.kernelmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aether.kernelmanager.ui.ios.AetherShell
import dev.aether.kernelmanager.ui.ios.TabItem
import dev.aether.kernelmanager.ui.screens.AppsScreen
import dev.aether.kernelmanager.ui.screens.CpuScreen
import dev.aether.kernelmanager.ui.screens.DashboardScreen
import dev.aether.kernelmanager.ui.screens.GpuScreen
import dev.aether.kernelmanager.ui.screens.ProfilesScreen
import dev.aether.kernelmanager.ui.screens.SystemScreen
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.viewmodel.MainViewModel

private val TABS = listOf(
    TabItem("Home", Icons.Rounded.Dashboard),
    TabItem("CPU", Icons.Rounded.Speed),
    TabItem("GPU", Icons.Rounded.ViewInAr),
    TabItem("Profiles", Icons.Rounded.Tune),
    TabItem("Apps", Icons.Rounded.Apps),
    TabItem("System", Icons.Rounded.Memory),
)

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AetherTheme { AetherApp(vm) } }
    }
}

@Composable
private fun AetherApp(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableIntStateOf(0) }

    LifecycleStartEffect(vm) {
        vm.startPolling()
        onStopOrDispose { vm.stopPolling() }
    }

    AetherShell(
        tabs = TABS, selected = tab, onSelect = { tab = it },
        busy = state.busy, toast = state.message, onToastShown = vm::dismissMessage,
        glassTint = state.glassTint,
    ) { i, scroll ->
        when (i) {
            0 -> DashboardScreen(state, scroll)
            1 -> CpuScreen(state, scroll, vm::setCpuGovernor, vm::setCpuLimits)
            2 -> GpuScreen(state, scroll, vm::setGpuGovernor, vm::setGpuLimits, vm::setGpuOverclock)
            3 -> ProfilesScreen(state, scroll, vm::applyProfile, vm::saveCustom, vm::restoreDefaults, vm::setBootProfile)
            4 -> AppsScreen(state, scroll)
            else -> SystemScreen(state, scroll, vm::setIoScheduler, vm::setSwappiness, vm::loadKernelConfig, vm::setGlassTint)
        }
    }
}
