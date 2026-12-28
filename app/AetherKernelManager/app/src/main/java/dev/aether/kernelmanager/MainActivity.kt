package dev.aether.kernelmanager

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.aether.kernelmanager.ui.screens.CpuScreen
import dev.aether.kernelmanager.ui.screens.DashboardScreen
import dev.aether.kernelmanager.ui.screens.GpuScreen
import dev.aether.kernelmanager.ui.screens.ProfilesScreen
import dev.aether.kernelmanager.ui.screens.SystemScreen
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.viewmodel.MainViewModel

private enum class Dest(val label: String, val title: String, val icon: ImageVector) {
    HOME("Home", "Aether Kernel", Icons.Outlined.Dashboard),
    CPU("CPU", "CPU", Icons.Outlined.Speed),
    GPU("GPU", "GPU", Icons.Outlined.ViewInAr),
    PROFILES("Profiles", "Profiles", Icons.Outlined.Tune),
    SYSTEM("System", "System", Icons.Outlined.Memory),
}

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AetherTheme { AetherApp(vm) } }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AetherApp(vm: MainViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    var dest by rememberSaveable { mutableStateOfDest() }
    val snackbar = androidx.compose.runtime.remember { SnackbarHostState() }

    LifecycleStartEffect(vm) {
        vm.startPolling()
        onStopOrDispose { vm.stopPolling() }
    }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() }
    }

    NavigationSuiteScaffold(
        navigationSuiteItems = {
            Dest.entries.forEach { d ->
                item(selected = dest == d, onClick = { dest = d }, icon = { Icon(d.icon, null) }, label = { Text(d.label) })
            }
        },
    ) {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(dest.title) },
                    subtitle = { Text(if (dest == Dest.HOME) "27.0 · Rio de Janeiro" else "Aether Kernel Manager") },
                    scrollBehavior = scroll,
                )
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { pad ->
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.TopCenter) {
                if (state.busy) LinearWavyProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                val motion = MaterialTheme.motionScheme
                val effects = motion.defaultEffectsSpec<Float>()
                val spatial = motion.defaultSpatialSpec<androidx.compose.ui.unit.IntOffset>()
                val fastEffects = motion.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = dest,
                    transitionSpec = {
                        (fadeIn(effects) + slideInVertically(spatial) { it / 12 }) togetherWith fadeOut(fastEffects)
                    },
                    label = "dest",
                ) { d ->
                    Box(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        // Comfortable reading width on tablets and landscape.
                        Box(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(PaddingValues(16.dp, 8.dp, 16.dp, 24.dp))) {
                            when (d) {
                                Dest.HOME -> DashboardScreen(state)
                                Dest.CPU -> CpuScreen(state, vm::setCpuGovernor, vm::setCpuLimits)
                                Dest.GPU -> GpuScreen(state, vm::setGpuGovernor, vm::setGpuLimits)
                                Dest.PROFILES -> ProfilesScreen(state, vm::applyProfile, vm::saveCustom, vm::restoreDefaults, vm::setBootProfile)
                                Dest.SYSTEM -> SystemScreen(state, vm::setIoScheduler, vm::setSwappiness, vm::loadKernelConfig)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun mutableStateOfDest() = androidx.compose.runtime.mutableStateOf(Dest.HOME)
