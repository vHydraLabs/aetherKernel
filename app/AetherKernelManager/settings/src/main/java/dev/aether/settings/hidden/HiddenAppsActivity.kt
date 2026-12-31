package dev.aether.settings.hidden

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.aether.settings.SettingsApp
import dev.aether.kernelmanager.root.RootShell
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.ButtonStyle
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PillButton
import dev.aether.kernelmanager.ui.ios.SearchField
import dev.aether.kernelmanager.ui.ios.Spinner
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The hidden apps: opened only by CodeRedirectionService, as root (not exported). Not in
 * recents, no screenshots, and closed as soon as it leaves the screen.
 */
class HiddenAppsActivity : ComponentActivity() {
    companion object { const val EXTRA_UNLOCKED = "unlocked" }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (!intent.getBooleanExtra(EXTRA_UNLOCKED, false) || !HiddenApps.enabled(this)) { finish(); return }
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        val shell = (application as SettingsApp).shell
        setContent { AetherTheme { HiddenAppsScreen(shell) } }
    }

    override fun onStop() {
        super.onStop()
        finish()
    }
}

@Composable
private fun HiddenAppsScreen(shell: RootShell) {
    val c = Ios.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var hidden by remember { mutableStateOf<List<String>?>(null) }
    var apps by remember { mutableStateOf<List<HiddenApps.App>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var reload by remember { mutableIntStateOf(0) }

    LaunchedEffect(reload) {
        withContext(Dispatchers.IO) {
            val h = HiddenApps.hidden(shell)
            apps = HiddenApps.candidates(context, h)
            hidden = h
        }
    }
    fun act(block: () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = withContext(Dispatchers.IO) { block() }
            busy = false
            reload++
        }
    }

    Page("Apps ocultas", rememberScrollState(), subtitle = "No aparecen en el inicio ni se ejecutan") {
        val h = hidden
        if (h == null) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Spinner() }
            return@Page
        }
        error?.let { Banner(it, Icons.Rounded.Info, c.red) }
        val byPkg = apps.associateBy { it.pkg }
        InsetGroup(
            header = "Ocultas",
            footer = "Al abrir una, aparece hasta que se apaga la pantalla; después se oculta otra vez. " +
                "Mientras está oculta no recibe notificaciones.",
        ) {
            if (h.isEmpty()) item { ListRow("Ninguna todavía", titleColor = c.secondaryLabel) }
            h.forEach { pkg ->
                item {
                    ListRow(byPkg[pkg]?.label ?: pkg, subtitle = pkg, enabled = !busy, trailing = {
                        androidx.compose.foundation.layout.Row(horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
                            PillButton("Abrir", small = true, enabled = !busy, onClick = {
                                act { HiddenApps.open(context, shell, pkg) }
                            })
                            PillButton("Mostrar", small = true, style = ButtonStyle.Glass, enabled = !busy, onClick = {
                                act { HiddenApps.show(shell, pkg) }
                            })
                        }
                    })
                }
            }
        }
        SearchField(query, { query = it }, "Buscar apps para ocultar")
        val others = apps.filter { it.pkg !in h && (query.isBlank() || it.label.contains(query, ignoreCase = true)) }
        InsetGroup(header = "Otras apps") {
            others.forEach { app ->
                item {
                    ListRow(app.label, enabled = !busy, trailing = {
                        PillButton("Ocultar", small = true, style = ButtonStyle.Tinted, enabled = !busy, onClick = {
                            act { HiddenApps.hide(shell, app.pkg) }
                        })
                    })
                }
            }
        }
    }
}
