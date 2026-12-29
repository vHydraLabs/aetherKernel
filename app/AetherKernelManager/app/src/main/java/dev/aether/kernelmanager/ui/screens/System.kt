package dev.aether.kernelmanager.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Thermostat
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.kernel.KernelSnapshot
import dev.aether.kernelmanager.ui.components.ChoiceChips
import dev.aether.kernelmanager.ui.components.InfoRow
import dev.aether.kernelmanager.ui.components.Meter
import dev.aether.kernelmanager.ui.components.Notice
import dev.aether.kernelmanager.ui.components.SectionCard
import dev.aether.kernelmanager.ui.components.WriteGate
import dev.aether.kernelmanager.ui.components.bytes
import dev.aether.kernelmanager.ui.components.celsius
import dev.aether.kernelmanager.viewmodel.UiState
import kotlin.math.roundToInt

@Composable
fun SystemScreen(
    state: UiState,
    onIoScheduler: (String) -> Unit,
    onSwappiness: (Int) -> Unit,
    onLoadConfig: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf("Memory", "Thermal", "Kernel")
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        PrimaryTabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { i, t -> Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) }) }
        }
        when (tab) {
            0 -> MemoryTab(state, onIoScheduler, onSwappiness)
            1 -> ThermalTab(state)
            else -> KernelTab(state, onLoadConfig)
        }
    }
}

@Composable
private fun MemoryTab(state: UiState, onIoScheduler: (String) -> Unit, onSwappiness: (Int) -> Unit) {
    val m = state.snapshot?.memory
    val enabled = state.canWrite && !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        WriteGate(state)
        SectionCard("RAM", icon = Icons.Outlined.Memory) {
            val k = m?.meminfoKb.orEmpty()
            val total = k["MemTotal"]; val avail = k["MemAvailable"]
            if (total != null && avail != null) {
                InfoRow("In use", "${bytes((total - avail) * 1024)} of ${bytes(total * 1024)}")
                Meter((total - avail).toFloat() / total)
            }
            InfoRow("Available", k["MemAvailable"]?.let { bytes(it * 1024) })
            InfoRow("Cached", k["Cached"]?.let { bytes(it * 1024) })
            InfoRow("Swap used", if (k["SwapTotal"] != null && k["SwapFree"] != null) bytes((k["SwapTotal"]!! - k["SwapFree"]!!) * 1024) + " of " + bytes(k["SwapTotal"]!! * 1024) else null)
            if (k.isEmpty()) Text("/proc/meminfo is not readable")
        }
        m?.zram?.let { z ->
            SectionCard("zram (${z.device})", icon = Icons.Outlined.Storage) {
                InfoRow("Size", bytes(z.diskSizeBytes))
                InfoRow("Compressor", z.activeAlgorithm)
                InfoRow("Compressors built in", z.algorithms.joinToString(", ").ifEmpty { null })
                InfoRow("Stored", bytes(z.origBytes))
                InfoRow("Compressed to", bytes(z.comprBytes))
                if ((z.origBytes ?: 0) > 0 && (z.comprBytes ?: 0) > 0)
                    InfoRow("Ratio", String.format(java.util.Locale.US, "%.2f×", z.origBytes!!.toDouble() / z.comprBytes!!))
                Text("The compressor is set by Android before zram starts and cannot be changed while it is in use, so it is shown read-only.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        m?.swappiness?.let { sw ->
            SectionCard("Swappiness", icon = Icons.Outlined.Memory) {
                var v by remember(sw) { mutableStateOf(sw.toFloat()) }
                InfoRow("Current", sw.toString())
                Slider(value = v, onValueChange = { v = it }, valueRange = 0f..KernelSnapshot.SWAPPINESS_MAX.toFloat(), enabled = enabled)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("New value: ${v.roundToInt()}", Modifier.weight(1f))
                    Button(onClick = { onSwappiness(v.roundToInt()) }, enabled = enabled && v.roundToInt() != sw) { Text("Apply") }
                }
                Text("Higher values move idle app memory to zram sooner. Range 0–200 is enforced by this kernel.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        val queues = state.snapshot?.queues.orEmpty()
        if (queues.isNotEmpty()) SectionCard("I/O scheduler", icon = Icons.Outlined.Storage) {
            val common = queues.map { it.schedulers.toSet() }.reduce { a, b -> a intersect b }.toList()
            val actives = queues.mapNotNull { it.active }.toSet()
            ChoiceChips(queues.first().schedulers.filter { it in common }, actives.singleOrNull(), enabled) { onIoScheduler(it) }
            queues.forEach { InfoRow(it.device, it.active) }
            Text("Applied to every storage device listed. bfq is added by Aether Kernel; the others are stock.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ThermalTab(state: UiState) {
    val zones = state.snapshot?.thermal.orEmpty()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Notice("Thermal management is read-only. Aether keeps every stock thermal zone, trip point and the " +
            "Qualcomm LMh hardware limiter unchanged.")
        if (zones.isEmpty()) { Notice("Thermal zones are not readable${if (!state.canWrite) " without root" else ""}."); return@Column }
        SectionCard("Key sensors", icon = Icons.Outlined.Thermostat) {
            InfoRow("Hottest CPU sensor", celsius(state.snapshot?.cpuTempC))
            InfoRow("GPU", celsius(state.snapshot?.gpu?.tempC))
            InfoRow("Battery", celsius(state.battery?.tempC))
        }
        SectionCard("All zones", icon = Icons.Outlined.Thermostat) {
            zones.filter { it.tempMilliC != null }.forEach { z ->
                InfoRow(z.type, celsius(z.tempC))
                val passive = z.trips.filter { it.type == "passive" || it.type == "hot" || it.type == "critical" }
                if (passive.isNotEmpty()) Text(
                    "Safe limits: " + passive.joinToString { "${it.type} ${celsius(it.tempMilliC / 1000.0)}" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun KernelTab(state: UiState, onLoadConfig: () -> Unit) {
    val id = state.snapshot?.identity
    val a = id?.aether
    LaunchedEffect(state.canWrite) { if (state.root == dev.aether.kernelmanager.root.RootState.GRANTED) onLoadConfig() }
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        SectionCard(a?.name ?: "Kernel", icon = Icons.Outlined.DeveloperBoard) {
            InfoRow("Release", id?.release)
            InfoRow("Aether version", a?.let { "${it.version} (${it.codename})" } ?: "not detected")
            a?.let { InfoRow("Built for", romFamilyLabel(it.base)) }
            InfoRow("Build", id?.procVersion?.let { v -> Regex("#\\S+ .*").find(v)?.value })
            InfoRow("Compiler", id?.procVersion?.let(::compilerOf))
            InfoRow("Builder", id?.procVersion?.let { v -> Regex("\\(([^()@ ]+@[^()]+)\\)").find(v)?.groupValues?.get(1) })
            InfoRow("Device model", android.os.Build.MODEL)
            id?.procVersion?.let {
                HorizontalDivider()
                Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
            }
        }
        a?.features?.let { f ->
            SectionCard("Compiled-in features", icon = Icons.Outlined.Code) {
                f.forEach { (k, on) -> InfoRow(k, if (on) "yes" else "no") }
            }
        }
        SectionCard("Kernel configuration", icon = Icons.Outlined.Code) {
            val cfg = state.kernelConfig
            when {
                cfg != null -> {
                    var q by rememberSaveable { mutableStateOf("") }
                    OutlinedTextField(q, { q = it }, label = { Text("Search CONFIG_…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    InfoRow("Options", cfg.size.toString())
                    val hits = if (q.length < 2) KEY_CONFIGS.mapNotNull { k -> cfg[k]?.let { k to it } }
                               else cfg.entries.filter { it.key.contains(q.uppercase()) }.take(60).map { it.key to it.value }
                    hits.forEach { (k, v) -> InfoRow(k.removePrefix("CONFIG_"), v) }
                }
                state.configLoading -> Text("Reading /proc/config.gz…")
                state.root != dev.aether.kernelmanager.root.RootState.GRANTED -> Text("Root is needed to read /proc/config.gz.")
                else -> Text("/proc/config.gz is not available.")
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
