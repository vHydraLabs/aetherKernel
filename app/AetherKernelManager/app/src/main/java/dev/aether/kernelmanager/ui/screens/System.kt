package dev.aether.kernelmanager.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.KernelSnapshot
import dev.aether.kernelmanager.root.RootState
import dev.aether.kernelmanager.ui.ios.BadgeInset
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.Bar
import dev.aether.kernelmanager.ui.ios.ButtonStyle
import dev.aether.kernelmanager.ui.ios.GroupContent
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.IosSlider
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Motion
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PickerRow
import dev.aether.kernelmanager.ui.ios.PillButton
import dev.aether.kernelmanager.ui.ios.SearchField
import dev.aether.kernelmanager.ui.ios.SegmentedControl
import dev.aether.kernelmanager.ui.ios.Spinner
import dev.aether.kernelmanager.ui.ios.bytes
import dev.aether.kernelmanager.ui.ios.celsius
import dev.aether.kernelmanager.ui.ios.glass
import dev.aether.kernelmanager.ui.theme.Ios
import dev.aether.kernelmanager.viewmodel.UiState
import kotlin.math.roundToInt

@Composable
fun SystemScreen(
    state: UiState,
    scroll: ScrollState,
    onIoScheduler: (String) -> Unit,
    onSwappiness: (Int) -> Unit,
    onLoadConfig: () -> Unit,
    onGlassTint: (Float) -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Page("System", scroll) {
        InsetGroup {
            item(inset = 58.dp) {
                ListRow(
                    context.getString(dev.aether.kernelmanager.R.string.udfps_title),
                    icon = Icons.Rounded.Fingerprint,
                    chevron = true,
                    onClick = {
                        context.startActivity(android.content.Intent(context,
                            dev.aether.kernelmanager.udfps.FingerprintStyleActivity::class.java))
                    },
                )
            }
            item(inset = 58.dp) {
                ListRow(
                    "aetherSettings",
                    icon = Icons.Rounded.TextFields,
                    chevron = true,
                    onClick = {
                        context.startActivity(android.content.Intent(context,
                            dev.aether.kernelmanager.aethersettings.AetherSettingsActivity::class.java))
                    },
                )
            }
            item(inset = 58.dp) {
                ListRow(
                    context.getString(dev.aether.kernelmanager.R.string.aod_title),
                    icon = Icons.Rounded.Wallpaper,
                    chevron = true,
                    onClick = {
                        context.startActivity(android.content.Intent(context,
                            dev.aether.kernelmanager.aod.AodActivity::class.java))
                    },
                )
            }
        }
        SegmentedControl(listOf("Memory", "Thermal", "Kernel"), tab, { tab = it })
        AnimatedContent(tab, transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(90)) }, label = "sys") { t ->
            Column(verticalArrangement = Arrangement.spacedBy(28.dp)) {
                when (t) {
                    0 -> MemoryTab(state, onIoScheduler, onSwappiness)
                    1 -> ThermalTab(state)
                    else -> { KernelTab(state, onLoadConfig); Appearance(state.glassTint, onGlassTint) }
                }
            }
        }
    }
}

@Composable
private fun MemoryTab(state: UiState, onIoScheduler: (String) -> Unit, onSwappiness: (Int) -> Unit) {
    val c = Ios.colors
    val m = state.snapshot?.memory
    val enabled = state.canWrite && !state.busy
    WriteGate(state)
    val k = m?.meminfoKb.orEmpty()
    InsetGroup("RAM", footer = if (k.isEmpty()) "/proc/meminfo is not readable." else null) {
        val total = k["MemTotal"]; val avail = k["MemAvailable"]
        if (total != null && avail != null) item(BadgeInset) {
            Column {
                ListRow("In use", value = "${bytes((total - avail) * 1024)} of ${bytes(total * 1024)}", icon = Icons.Rounded.Memory, iconColor = c.purple)
                Box(Modifier.padding(start = BadgeInset, end = 16.dp, bottom = 12.dp)) { Bar((total - avail).toFloat() / total, c.purple) }
            }
        }
        item { ListRow("Available", value = bytes(k["MemAvailable"]?.times(1024))) }
        item { ListRow("Cached", value = bytes(k["Cached"]?.times(1024))) }
        val st = k["SwapTotal"]; val sf = k["SwapFree"]
        if (st != null && sf != null) item { ListRow("Swap used", value = "${bytes((st - sf) * 1024)} of ${bytes(st * 1024)}") }
    }
    m?.zram?.let { z ->
        InsetGroup("zram (${z.device})", footer = "The compressor is set by Android before zram starts and cannot be changed while it is in use, so it is shown read-only.") {
            item(BadgeInset) { ListRow("Size", value = bytes(z.diskSizeBytes), icon = Icons.Rounded.Compress, iconColor = c.teal) }
            item { ListRow("Compressor", value = z.activeAlgorithm ?: "—") }
            item { ListRow("Built in", value = z.algorithms.joinToString(", ").ifEmpty { "—" }) }
            item { ListRow("Stored", value = bytes(z.origBytes)) }
            item { ListRow("Compressed to", value = bytes(z.comprBytes)) }
            if ((z.origBytes ?: 0) > 0 && (z.comprBytes ?: 0) > 0)
                item { ListRow("Ratio", value = String.format(java.util.Locale.US, "%.2f×", z.origBytes!!.toDouble() / z.comprBytes!!)) }
        }
    }
    m?.swappiness?.let { sw ->
        InsetGroup("Swappiness", footer = "Higher values move idle app memory to zram sooner. The kernel enforces 0–200.") {
            item {
                GroupContent {
                    var v by remember(sw) { mutableStateOf(sw.toFloat()) }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${v.roundToInt()}", style = Ios.type.title2, color = c.label)
                        Text(if (v.roundToInt() == sw) "  current" else "  was $sw", style = Ios.type.footnote, color = c.secondaryLabel, modifier = Modifier.weight(1f))
                        PillButton("Apply", { onSwappiness(v.roundToInt()) }, enabled = enabled && v.roundToInt() != sw, style = ButtonStyle.Tinted, small = true)
                    }
                    IosSlider(v, { v = it }, 0f..KernelSnapshot.SWAPPINESS_MAX.toFloat(), enabled)
                }
            }
        }
    }
    val queues = state.snapshot?.queues.orEmpty()
    if (queues.isNotEmpty()) InsetGroup("I/O scheduler", footer = "Applied to every storage device listed. bfq is added by Aether Kernel; the others are stock.") {
        val common = queues.map { it.schedulers.toSet() }.reduce { a, b -> a intersect b }.toList()
        val actives = queues.mapNotNull { it.active }.toSet()
        item(BadgeInset) {
            PickerRow("Scheduler", queues.first().schedulers.filter { it in common }, actives.singleOrNull() ?: "mixed", enabled, onIoScheduler,
                icon = Icons.Rounded.Storage, iconColor = c.gray)
        }
        queues.forEach { q -> item { ListRow(q.device, value = q.active ?: "—") } }
    }
}

@Composable
private fun ThermalTab(state: UiState) {
    val c = Ios.colors
    val zones = state.snapshot?.thermal.orEmpty()
    Banner("Thermal management is read-only. Aether keeps every stock thermal zone, trip point and the " +
        "Qualcomm LMh hardware limiter unchanged.", Icons.Rounded.Thermostat, c.red)
    if (zones.isEmpty()) {
        Banner("Thermal zones are not readable${if (!state.canWrite) " without root" else ""}.", Icons.Rounded.Info, c.gray); return
    }
    InsetGroup("Key sensors") {
        item(BadgeInset) { ListRow("Hottest CPU sensor", value = celsius(state.snapshot?.cpuTempC), icon = Icons.Rounded.Thermostat, iconColor = c.orange) }
        item(BadgeInset) { ListRow("GPU", value = celsius(state.snapshot?.gpu?.tempC), icon = Icons.Rounded.Thermostat, iconColor = c.teal) }
        item(BadgeInset) { ListRow("Battery", value = celsius(state.battery?.tempC), icon = Icons.Rounded.Thermostat, iconColor = c.green) }
    }
    InsetGroup("All zones") {
        zones.filter { it.tempMilliC != null }.forEach { z ->
            val passive = z.trips.filter { it.type == "passive" || it.type == "hot" || it.type == "critical" }
            item {
                ListRow(z.type, value = celsius(z.tempC),
                    subtitle = passive.takeIf { it.isNotEmpty() }?.joinToString(prefix = "Limits: ") { "${it.type} ${celsius(it.tempMilliC / 1000.0)}" })
            }
        }
    }
}

@Composable
private fun KernelTab(state: UiState, onLoadConfig: () -> Unit) {
    val c = Ios.colors
    val id = state.snapshot?.identity
    val a = id?.aether
    LaunchedEffect(state.canWrite) { if (state.root == RootState.GRANTED) onLoadConfig() }
    InsetGroup(a?.name ?: "Kernel") {
        item(BadgeInset) { ListRow("Release", value = id?.release ?: "—", icon = Icons.Rounded.DeveloperBoard, iconColor = c.accent) }
        item { ListRow("Aether version", value = a?.let { "${it.version} (${it.codename})" } ?: "not detected") }
        a?.let { item { ListRow("Built for", value = romFamilyLabel(it.base)) } }
        item { ListRow("Build", value = id?.procVersion?.let { v -> Regex("#\\S+ .*").find(v)?.value } ?: "—") }
        item { ListRow("Compiler", value = id?.procVersion?.let(::compilerOf) ?: "—") }
        item { ListRow("Builder", value = id?.procVersion?.let { v -> Regex("\\(([^()@ ]+@[^()]+)\\)").find(v)?.groupValues?.get(1) } ?: "—") }
        item { ListRow("Device model", value = android.os.Build.MODEL) }
        id?.procVersion?.let { pv ->
            item { GroupContent { Text(pv, style = Ios.type.caption, fontFamily = FontFamily.Monospace, color = c.secondaryLabel) } }
        }
    }
    a?.features?.let { f ->
        InsetGroup("Compiled-in features") {
            f.forEach { (k, on) -> item { ListRow(k, value = if (on) "Yes" else "No") } }
        }
    }
    InsetGroup("Kernel configuration") {
        val cfg = state.kernelConfig
        when {
            cfg != null -> {
                item(BadgeInset) { ListRow("Options", value = cfg.size.toString(), icon = Icons.Rounded.Code, iconColor = c.gray) }
                item {
                    var q by rememberSaveable { mutableStateOf("") }
                    GroupContent {
                        SearchField(q, { q = it }, "Search CONFIG_…")
                        val hits = if (q.length < 2) KEY_CONFIGS.mapNotNull { k -> cfg[k]?.let { k to it } }
                                   else cfg.entries.filter { it.key.contains(q.uppercase()) }.take(60).map { it.key to it.value }
                        hits.forEach { (k, v) ->
                            Row {
                                Text(k.removePrefix("CONFIG_"), style = Ios.type.footnote, fontFamily = FontFamily.Monospace, color = c.label, modifier = Modifier.weight(1f))
                                Text(v, style = Ios.type.footnote, fontFamily = FontFamily.Monospace, color = c.secondaryLabel)
                            }
                        }
                    }
                }
            }
            state.configLoading -> item { ListRow("Reading /proc/config.gz…", trailing = { Spinner() }) }
            state.root != RootState.GRANTED -> item { ListRow("Root is needed to read /proc/config.gz.") }
            else -> item { ListRow("/proc/config.gz is not available.") }
        }
    }
}

/** iOS 27-style glass control: clear on the left, tinted on the right, with a live preview. */
@Composable
private fun Appearance(tint: Float, onTint: (Float) -> Unit) {
    val c = Ios.colors
    InsetGroup("Appearance", footer = "Changes how see-through the tab bar, top bar and pop-ups are. Clear shows more of the content behind them; " +
        "Tinted is easier to read.") {
        item {
            GroupContent {
                var v by remember(tint) { mutableStateOf(tint) }
                val local = dev.chrisbanes.haze.rememberHazeState()
                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(dev.aether.kernelmanager.R.drawable.hero_rio), null,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.matchParentSize().hazeSource(local))
                    androidx.compose.runtime.CompositionLocalProvider(
                        dev.aether.kernelmanager.ui.ios.LocalGlassTint provides v,
                        dev.aether.kernelmanager.ui.ios.LocalHaze provides local,
                    ) {
                        Row(
                            Modifier.glass(androidx.compose.foundation.shape.CircleShape, elevation = 6.dp).padding(horizontal = 18.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.material3.Icon(Icons.Rounded.WaterDrop, null, tint = c.accent, modifier = Modifier.size(20.dp))
                            Text("Glass preview", style = Ios.type.subheadline, fontWeight = FontWeight.SemiBold, color = c.label)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Clear", style = Ios.type.footnote, color = c.secondaryLabel)
                    Box(Modifier.weight(1f).padding(horizontal = 8.dp)) { IosSlider(v, { v = it }, 0f..1f, true, onFinished = { onTint(v) }) }
                    Text("Tinted", style = Ios.type.footnote, color = c.secondaryLabel)
                }
            }
        }
    }
}

private val KEY_CONFIGS = listOf(
    "CONFIG_LOCALVERSION", "CONFIG_AETHER_INFO", "CONFIG_ARCH_KONA", "CONFIG_SEC_R8Q_PROJECT", "CONFIG_HZ",
    "CONFIG_PREEMPT", "CONFIG_SCHED_WALT", "CONFIG_CPU_FREQ_DEFAULT_GOV_PERFORMANCE", "CONFIG_CPU_FREQ_GOV_SCHEDUTIL",
    "CONFIG_CPU_FREQ_STAT", "CONFIG_ARM_QCOM_CPUFREQ_HW", "CONFIG_IOSCHED_BFQ", "CONFIG_MQ_IOSCHED_KYBER",
    "CONFIG_ZRAM", "CONFIG_CRYPTO_LZ4", "CONFIG_THERMAL", "CONFIG_QTI_THERMAL_LIMITS_DCVS",
    "CONFIG_UH_RKP", "CONFIG_CFP_JOPP", "CONFIG_CFP_ROPP", "CONFIG_SECURITY_SELINUX",
)

/** Short ROM family name for compact places. */
internal fun romFamilyShort(base: String): String = when (base) {
    "samsung-stock" -> "One UI 5.1"
    "un1ca" -> "UN1CA"
    "lineage-23.2" -> "LineageOS 23"
    "lineage-24.0" -> "LineageOS 24"
    else -> base
}

/** Human-readable name of /sys/kernel/aether/base. */
internal fun romFamilyLabel(base: String?): String = when (base) {
    "samsung-stock" -> "Samsung One UI 5.1 (stock firmware)"
    "un1ca" -> "UN1CA One UI 8 (Android 16)"
    "lineage-23.2" -> "LineageOS 23.x / AOSP (Android 16)"
    "lineage-24.0" -> "LineageOS 24.x / AOSP (Android 17)"
    null -> "not reported by this kernel"
    else -> base
}

/**
 * The compiler part of /proc/version: "Linux version R (user@host) (COMPILER) #1 ...".
 * COMPILER may itself contain parentheses, e.g. "Ubuntu clang version 20.1.2 (0ubuntu1~24.04.3), Ubuntu LLD 20.1.2".
 */
internal fun compilerOf(procVersion: String): String? =
    Regex("@[^()\\s]+\\) \\((.*)\\) #").find(procVersion)?.groupValues?.get(1)
