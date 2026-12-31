package dev.aether.kernelmanager.udfps

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.Spinner
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Opened from aetherSettings (Settings home page) and from the app's System tab. */
class FingerprintStyleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val shell = (application as AetherApp).shell
        setContent { AetherTheme { FingerprintStyleScreen(shell) } }
    }
}

@Composable
private fun FingerprintStyleScreen(shell: dev.aether.kernelmanager.root.RootShell) {
    val c = Ios.colors
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<FingerprintStyles.State?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { state = withContext(Dispatchers.IO) { FingerprintStyles.read(shell) } }

    Page("Estilo de huella", rememberScrollState(), subtitle = "Ícono del sensor en la pantalla de bloqueo") {
        when (val s = state) {
            null -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Spinner() }
            FingerprintStyles.State.NoRoot ->
                Banner("Cambiar el estilo necesita acceso root (Magisk o KernelSU).", Icons.Rounded.Info, c.orange)
            FingerprintStyles.State.NotInstalled ->
                Banner("Los estilos de huella no están en esta versión de aetherOS.", Icons.Rounded.Info, c.orange)
            is FingerprintStyles.State.Ready -> {
                InsetGroup(
                    footer = "Al cambiarlo, la interfaz del sistema se reinicia un momento. " +
                        "La luz que aparece al apoyar el dedo no cambia: el sensor la necesita para leer la huella.",
                ) {
                    FingerprintStyles.ALL.forEach { style ->
                        item(inset = 70.dp) {
                            ListRow(
                                style.label,
                                enabled = !busy,
                                onClick = {
                                    if (style == s.current || busy) return@ListRow
                                    busy = true
                                    scope.launch {
                                        val err = withContext(Dispatchers.IO) { FingerprintStyles.apply(shell, style) }
                                        error = err
                                        state = withContext(Dispatchers.IO) { FingerprintStyles.read(shell) }
                                        busy = false
                                    }
                                },
                                trailing = {
                                    Box(Modifier.size(22.dp)) {
                                        if (style == s.current) Icon(Icons.Rounded.Check, null, tint = c.accent)
                                    }
                                },
                            )
                        }
                    }
                }
                error?.let { Banner(it, Icons.Rounded.Info, c.red) }
            }
        }
    }
}
