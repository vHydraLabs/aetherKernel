package dev.aether.kernelmanager.kernel

/** One cpufreq policy (a cluster on SM8250: cpu0-3, cpu4-6, cpu7). Frequencies in kHz. */
data class CpuPolicy(
    val id: Int,
    val dir: String,
    val cpus: List<Int>,
    val label: String,
    val availableFreqs: List<Long>,
    val availableGovernors: List<String>,
    val governor: String?,
    val minFreq: Long?,
    val maxFreq: Long?,
    val curFreq: Long?,
    val hwMinFreq: Long?,
    val hwMaxFreq: Long?,
    /** Firmware thermal/LMH cap reported by qcom-cpufreq-hw, kHz, if exposed. */
    val dcvshLimit: Long?,
    /** kHz -> time in 10 ms units, from cpufreq stats (CONFIG_CPU_FREQ_STAT). */
    val timeInState: Map<Long, Long>,
) {
    val governorPath get() = "$dir/scaling_governor"
    val minPath get() = "$dir/scaling_min_freq"
    val maxPath get() = "$dir/scaling_max_freq"
}

/** Adreno GPU via kgsl and its devfreq device. Frequencies in Hz. */
data class GpuInfo(
    val kgslDir: String,
    val devfreqDir: String?,
    val model: String?,
    val availableFreqs: List<Long>,
    val availableGovernors: List<String>,
    val governor: String?,
    val minFreq: Long?,
    val maxFreq: Long?,
    val curFreq: Long?,
    val busyPercent: Int?,
    val tempC: Double?,
    val thermalPwrLevel: Int?,
    /** kgsl max_pwrlevel: 0 = top of the table allowed; Aether boots at 1 when an OC level exists. */
    val maxPwrLevel: Int? = null,
    /** Aether's opt-in overclock frequency, Hz, when this kernel and this chip's bin have it. */
    val ocHz: Long? = null,
) {
    val governorPath get() = devfreqDir?.let { "$it/governor" }
    val minPath get() = devfreqDir?.let { "$it/min_freq" }
    val maxPath get() = devfreqDir?.let { "$it/max_freq" }
    val maxPwrLevelPath get() = "$kgslDir/max_pwrlevel"
    val ocAvailable get() = ocHz != null && maxPwrLevel != null
    val ocEnabled get() = ocAvailable && maxPwrLevel == 0
    /** The table this chip's speed bin defines, without Aether's OC level. */
    val stockFreqs get() = availableFreqs.filter { it != ocHz }
}

data class BlockQueue(val device: String, val schedulers: List<String>, val active: String?) {
    val path get() = "/sys/block/$device/queue/scheduler"
}

data class TripPoint(val type: String, val tempMilliC: Long)

data class ThermalZone(val id: Int, val type: String, val tempMilliC: Long?, val trips: List<TripPoint>) {
    val tempC get() = tempMilliC?.let { it / 1000.0 }
}

data class ZramInfo(
    val device: String,
    val algorithms: List<String>,
    val activeAlgorithm: String?,
    val diskSizeBytes: Long?,
    /** mm_stat: orig_data_size compr_data_size mem_used_total ... */
    val origBytes: Long?,
    val comprBytes: Long?,
    val memUsedBytes: Long?,
)

data class MemoryState(
    val meminfoKb: Map<String, Long>,
    val swappiness: Int?,
    val zram: ZramInfo?,
)

data class AetherInfo(
    val name: String,
    val version: String,
    val codename: String,
    val api: Int?,
    /** ROM family the kernel was built for (API 2+), e.g. "un1ca"; null on API 1. */
    val base: String?,
    val build: Map<String, String>,
    val features: Map<String, Boolean>,
)

data class KernelIdentity(
    val release: String,
    val procVersion: String?,
    val aether: AetherInfo?,
)

/** Everything the UI shows, read in one pass. Null / empty = not present or not readable. */
data class KernelSnapshot(
    val identity: KernelIdentity,
    val bootId: String?,
    val cpu: List<CpuPolicy>,
    val gpu: GpuInfo?,
    val queues: List<BlockQueue>,
    val thermal: List<ThermalZone>,
    val memory: MemoryState,
    val readableWithoutRoot: Boolean,
) {
    /** Hottest CPU sensor; kona names them cpu-<cluster>-<core>-usr / cpuss-<n>-usr. */
    val cpuTempC: Double?
        get() = thermal.filter { it.type.startsWith("cpu") && it.tempMilliC != null }
            .maxOfOrNull { it.tempC!! }

    companion object {
        const val SWAPPINESS_PATH = "/proc/sys/vm/swappiness"
        /** kernel/sysctl.c in this tree: max_swappiness = 200 (CONFIG_INCREASE_MAXIMUM_SWAPPINESS). */
        const val SWAPPINESS_MAX = 200
    }
}

data class WriteRequest(val path: String, val value: String, val label: String)

sealed interface WriteOutcome {
    val request: WriteRequest
    data class Applied(override val request: WriteRequest) : WriteOutcome
    /** The kernel accepted the write but reads back something else (e.g. a thermal cap). */
    data class Adjusted(override val request: WriteRequest, val actual: String) : WriteOutcome
    data class Rejected(override val request: WriteRequest, val reason: String) : WriteOutcome
    data class Failed(override val request: WriteRequest, val error: String) : WriteOutcome
}
