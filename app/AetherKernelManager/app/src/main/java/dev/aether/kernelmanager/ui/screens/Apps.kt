package dev.aether.kernelmanager.ui.screens

import android.content.Intent
import androidx.compose.foundation.ScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.auto.Actions
import dev.aether.kernelmanager.auto.AppRule
import dev.aether.kernelmanager.auto.AppWatcherService
import dev.aether.kernelmanager.auto.GameMode
import dev.aether.kernelmanager.auto.Refresh
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.IosSwitch
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PickerRow
import dev.aether.kernelmanager.ui.ios.SearchField
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LaunchableApp(val pkg: String, val label: String)

private const val NORMAL = "Normal"

/** Apps: the app watcher, game mode, the FPS meter, and a profile and refresh rate per app. */
@Composable
fun AppsScreen(state: UiState, scroll: ScrollState) {
    val c = Ios.colors
    val context = LocalContext.current
    val app = context.applicationContext as AetherApp
    val scope = rememberCoroutineScope()
    var watcher by remember { mutableStateOf(AppWatcherService.instance != null) }
    var game by remember { mutableStateOf(app.auto.gameMode) }
    var fps by remember { mutableStateOf(app.auto.fpsMeter) }
    var rules by remember { mutableStateOf(app.auto.rules) }
    var apps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .map { LaunchableApp(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
                .filter { it.pkg != context.packageName }.distinctBy { it.pkg }.sortedBy { it.label.lowercase() }
        }
    }
    // The service connects a moment after it is turned on.
    LaunchedEffect(tick) { repeat(6) { watcher = AppWatcherService.instance != null; delay(500) } }

    fun run(block: () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = withContext(Dispatchers.IO) { block() }
            game = app.auto.gameMode
            busy = false
            tick++
        }
    }

    Page("Apps", scroll, subtitle = "Per-app profiles and game mode") {
        WriteGate(state)
        InsetGroup(
            "Automatic",
            footer = "The app watcher tells this app which app is on screen (it cannot read what is on it), to apply " +
                "each app's profile and refresh rate, show the FPS meter and keep a temperature history. Apps without " +
                "a rule use the profile chosen in Profiles.",
        ) {
            item(BadgeInset) {
                ListRow("App watcher", icon = Icons.Rounded.Visibility, iconColor = c.accent, trailing = {
                    IosSwitch(watcher, { on ->
                        run {
                            val r = app.shell.run(Actions.accessibilityScript(on))
                            if (r.exitCode == 0) null else r.output.ifBlank { "root access is required" }
                        }
                    }, state.canWrite && !busy)
                })
            }
        }
        InsetGroup(
            "Game mode",
            footer = "Do not disturb (priority only), no pop-up notifications, up to 120 Hz and the Gaming profile. " +
                "Thermal protection stays on. Off puts everything back. Also in Quick Settings.",
        ) {
            item(BadgeInset) {
                ListRow("Game mode", icon = Icons.Rounded.SportsEsports, iconColor = c.orange, trailing = {
                    IosSwitch(game, { on -> run { GameMode.set(app, on) } }, state.canWrite && !busy)
                })
            }
            item(BadgeInset) {
                ListRow("FPS meter", subtitle = if (!watcher) "Needs the app watcher" else null,
                    icon = Icons.Rounded.ShowChart, iconColor = c.green, trailing = {
                        IosSwitch(fps, { on ->
                            fps = on; app.auto.fpsMeter = on; AppWatcherService.instance?.setFps(on)
                        }, watcher)
                    })
            }
        }
        if (!watcher && rules.isNotEmpty()) Banner("Per-app rules apply only while the app watcher is on.", Icons.Rounded.Info, c.orange)

        SearchField(query, { query = it }, "Search apps")
        InsetGroup("Per app", footer = "Profile: the kernel profile while the app is on screen. Refresh rate: 60 Hz saves " +
            "battery in reading and video apps, 120 Hz keeps games and scrolling smooth.") {
            apps.filter { query.isBlank() || it.label.contains(query, ignoreCase = true) }.forEach { a ->
                val rule = rules[a.pkg] ?: AppRule()
                item(BadgeInset) {
                    ListRow(a.label, icon = Icons.Rounded.Apps, iconColor = if (rule.isEmpty) c.gray else c.accent,
                        value = if (rule.isEmpty) null else listOfNotNull(rule.profile?.title, rule.refresh.hz?.let { "$it Hz" }).joinToString(" · "),
                        chevron = open != a.pkg, onClick = { open = if (open == a.pkg) null else a.pkg })
                }
                if (open == a.pkg) {
                    fun save(r: AppRule) { app.auto.setRule(a.pkg, r); rules = app.auto.rules }
                    item(BadgeInset) {
                        PickerRow("Profile", listOf(NORMAL) + Profile.entries.filter { it != Profile.CUSTOM || state.hasCustom }.map { it.title },
                            rule.profile?.title ?: NORMAL, true, { t -> save(rule.copy(profile = Profile.entries.firstOrNull { it.title == t })) })
                    }
                    item(BadgeInset) {
                        PickerRow("Refresh rate", Refresh.entries.map { if (it == Refresh.DEFAULT) NORMAL else it.title },
                            if (rule.refresh == Refresh.DEFAULT) NORMAL else rule.refresh.title, true,
                            { t -> save(rule.copy(refresh = Refresh.entries.firstOrNull { it.title == t } ?: Refresh.DEFAULT)) })
                    }
                }
            }
        }
        error?.let { Banner(it, Icons.Rounded.Info, c.red) }
    }
}
