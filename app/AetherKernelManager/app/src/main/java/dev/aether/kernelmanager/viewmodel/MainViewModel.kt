package dev.aether.kernelmanager.viewmodel

import android.app.Application
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.kernel.CpuPolicy
import dev.aether.kernelmanager.kernel.KernelSnapshot
import dev.aether.kernelmanager.kernel.Planner
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.kernel.Validator
import dev.aether.kernelmanager.kernel.WriteOutcome
import dev.aether.kernelmanager.kernel.WriteRequest
import dev.aether.kernelmanager.root.RootState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class BatteryState(
    val levelPercent: Int?,
    val tempC: Double?,
    val voltageMv: Int?,
    val status: String,
    val health: String,
    val currentMa: Int?,
    val technology: String?,
)

data class UiState(
    val root: RootState = RootState.UNKNOWN,
    val snapshot: KernelSnapshot? = null,
    val battery: BatteryState? = null,
    val deviceSupported: Boolean = false,
    val activeProfile: Profile? = null,
    val bootProfile: Profile? = null,
    val bootGuardTripped: Boolean = false,
    val hasDefaults: Boolean = false,
    val hasCustom: Boolean = false,
    val kernelConfig: Map<String, String>? = null,
    val configLoading: Boolean = false,
    val busy: Boolean = false,
    val message: String? = null,
    val glassTint: Float = 0.4f,
) {
    val canWrite get() = root == RootState.GRANTED && deviceSupported
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as AetherApp
    private val controller = app.controller
    private val store = app.store
    private val io = Mutex()

    private val _state = MutableStateFlow(UiState(deviceSupported = controller.deviceSupported, glassTint = store.glassTint))
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var polling: Job? = null

    init { requestRoot() }

    fun requestRoot() = viewModelScope.launch {
        val r = withContext(Dispatchers.IO) { app.shell.open() }
        app.probe.invalidate()
        _state.update { it.copy(root = r) }
        refresh()
    }

    /** Polls while the UI is visible; [stopPolling] is called from onStop. */
    fun startPolling() {
        if (polling?.isActive == true) return
        polling = viewModelScope.launch {
            while (isActive) { refresh(); delay(POLL_MS) }
        }
    }

    fun stopPolling() { polling?.cancel(); polling = null }

    suspend fun refresh() {
        val snap = io.withLock { withContext(Dispatchers.IO) { runCatching { controller.snapshot() }.getOrNull() } }
        _state.update {
            it.copy(
                snapshot = snap ?: it.snapshot,
                battery = readBattery(),
                activeProfile = store.activeProfile,
                bootProfile = store.bootProfile,
                bootGuardTripped = store.bootGuardTripped,
                hasDefaults = store.defaults.isNotEmpty(),
                hasCustom = store.custom.isNotEmpty(),
            )
        }
    }

    fun setGlassTint(v: Float) { store.glassTint = v; _state.update { it.copy(glassTint = v) } }

    fun dismissMessage() = _state.update { it.copy(message = null) }

    private fun launchWrite(block: () -> List<WriteOutcome>) = viewModelScope.launch {
        _state.update { it.copy(busy = true) }
        val result = io.withLock { withContext(Dispatchers.IO) { runCatching(block) } }
        val msg = result.fold({ summarise(it) }, { e -> "Error: ${e.message}" })
        _state.update { it.copy(busy = false, message = msg ?: "Nothing to change", activeProfile = store.activeProfile) }
        refresh()
    }

    fun setCpuGovernor(p: CpuPolicy, gov: String) = launchWrite {
        clearActive()
        controller.apply(listOf(WriteRequest(p.governorPath, gov, "${p.label} governor")))
    }

    fun setCpuLimits(p: CpuPolicy, min: Long, max: Long) {
        Validator.checkRange(min, max)?.let { msg -> _state.update { it.copy(message = msg) }; return }
        launchWrite { clearActive(); controller.apply(Planner.cpuLimits(p, min, max)) }
    }

    fun setGpuGovernor(gov: String) {
        val g = _state.value.snapshot?.gpu ?: return
        val path = g.governorPath ?: return
        launchWrite { clearActive(); controller.apply(listOf(WriteRequest(path, gov, "GPU governor"))) }
    }

    fun setGpuLimits(min: Long, max: Long) {
        val g = _state.value.snapshot?.gpu ?: return
        Validator.checkRange(min, max)?.let { msg -> _state.update { it.copy(message = msg) }; return }
        launchWrite { clearActive(); controller.apply(Planner.gpuLimits(g, min, max)) }
    }

    /** Aether's opt-in GPU level; resets to off at every boot (the kernel boots capped). */
    fun setGpuOverclock(on: Boolean) {
        val g = _state.value.snapshot?.gpu?.takeIf { it.ocAvailable } ?: return
        launchWrite { clearActive(); controller.apply(Planner.gpuOverclock(g, on)) }
    }

    fun setIoScheduler(name: String) {
        val qs = _state.value.snapshot?.queues.orEmpty().filter { name in it.schedulers }
        launchWrite { clearActive(); controller.apply(qs.map { WriteRequest(it.path, name, "${it.device} I/O scheduler") }) }
    }

    fun setSwappiness(v: Int) = launchWrite {
        clearActive()
        controller.apply(listOf(WriteRequest(KernelSnapshot.SWAPPINESS_PATH, v.toString(), "Swappiness")))
    }

    fun applyProfile(p: Profile) = launchWrite { controller.applyProfile(p) }

    fun restoreDefaults() = launchWrite { controller.restoreDefaults() }

    fun saveCustom() = viewModelScope.launch {
        io.withLock { withContext(Dispatchers.IO) { controller.saveCurrentAsCustom() } }
        _state.update { it.copy(message = "Current settings saved as the Custom profile") }
        refresh()
    }

    fun setBootProfile(p: Profile?) = viewModelScope.launch {
        withContext(Dispatchers.IO) { store.bootProfile = p; store.bootGuardTripped = false }
        refresh()
    }

    fun loadKernelConfig() = viewModelScope.launch {
        if (_state.value.kernelConfig != null || _state.value.configLoading) return@launch
        _state.update { it.copy(configLoading = true) }
        val cfg = io.withLock { withContext(Dispatchers.IO) { app.probe.kernelConfig() } }
        _state.update { it.copy(kernelConfig = cfg, configLoading = false) }
    }

    /** A manual change means no profile describes the current state any more. */
    private fun clearActive() { store.activeProfile = null }

    private fun summarise(out: List<WriteOutcome>): String? {
        if (out.isEmpty()) return null
        val rejected = out.filterIsInstance<WriteOutcome.Rejected>()
        val failed = out.filterIsInstance<WriteOutcome.Failed>()
        val adjusted = out.filterIsInstance<WriteOutcome.Adjusted>()
        return when {
            rejected.isNotEmpty() -> "Not applied: ${rejected.first().reason}"
            failed.isNotEmpty() -> "${failed.first().request.label}: kernel refused (${failed.first().error})"
            adjusted.isNotEmpty() -> "Applied. ${adjusted.first().request.label} is held at ${adjusted.first().actual} by the kernel (thermal or system limit)"
            else -> "Applied ${out.size} setting${if (out.size == 1) "" else "s"}"
        }
    }

    private fun readBattery(): BatteryState? {
        val ctx = getApplication<Application>()
        val i: Intent = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        val bm = ctx.getSystemService(BatteryManager::class.java)
        val currentUa = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
        return BatteryState(
            levelPercent = if (level >= 0 && scale > 0) level * 100 / scale else null,
            tempC = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }?.let { it / 10.0 },
            voltageMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1).takeIf { it > 0 },
            status = when (i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
                BatteryManager.BATTERY_STATUS_FULL -> "Full"
                BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
                else -> "Unknown"
            },
            health = when (i.getIntExtra(BatteryManager.EXTRA_HEALTH, -1)) {
                BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
                BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
                BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
                BatteryManager.BATTERY_HEALTH_DEAD -> "Dead"
                BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over voltage"
                else -> "Unknown"
            },
            // Samsung reports microamps; skip the sentinel value.
            currentMa = currentUa?.takeIf { it != Int.MIN_VALUE && it != 0 }?.let { it / 1000 },
            technology = i.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY),
        )
    }

    private companion object { const val POLL_MS = 2_000L }
}
