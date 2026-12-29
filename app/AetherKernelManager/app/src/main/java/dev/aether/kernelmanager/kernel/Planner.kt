package dev.aether.kernelmanager.kernel

enum class Profile(val title: String, val summary: String) {
    BALANCED("Balanced", "Stock limits and governors recorded at boot."),
    BATTERY("Battery Saver", "Caps peak CPU and GPU clocks to cut power and heat."),
    PERFORMANCE("Performance", "Raises the minimum clock of the big cores for quicker response."),
    GAMING("Gaming", "Higher CPU and GPU floors for steadier frame times."),
    CUSTOM("Custom", "Your saved settings."),
}

/**
 * Turns intents into ordered, validated write lists. Frequencies are always
 * picked from the tables the kernel reports, never computed or invented,
 * and the maximum is never raised above the stock maximum. Governors and
 * thermal behaviour stay stock in every profile.
 */
object Planner {

    /** Sets a CPU policy's limits in an order the kernel accepts whatever the current state. */
    fun cpuLimits(p: CpuPolicy, min: Long, max: Long): List<WriteRequest> {
        val floor = p.availableFreqs.firstOrNull() ?: p.hwMinFreq ?: min
        return listOf(
            WriteRequest(p.minPath, floor.toString(), "${p.label} minimum (temporary)"),
            WriteRequest(p.maxPath, max.toString(), "${p.label} maximum"),
            WriteRequest(p.minPath, min.toString(), "${p.label} minimum"),
        ).distinctConsecutive()
    }

    fun gpuLimits(g: GpuInfo, min: Long, max: Long): List<WriteRequest> {
        val minPath = g.minPath ?: return emptyList()
        val maxPath = g.maxPath ?: return emptyList()
        val floor = g.availableFreqs.firstOrNull() ?: min
        return listOf(
            WriteRequest(minPath, floor.toString(), "GPU minimum (temporary)"),
            WriteRequest(maxPath, max.toString(), "GPU maximum"),
            WriteRequest(minPath, min.toString(), "GPU minimum"),
        ).distinctConsecutive()
    }

    /**
     * Aether's opt-in GPU level. On: lift kgsl's cap, then let devfreq reach the
     * OC frequency. Off: cap kgsl at the stock top level and devfreq at stock max.
     */
    fun gpuOverclock(g: GpuInfo, on: Boolean): List<WriteRequest> {
        val oc = g.ocHz ?: return emptyList()
        val stockMax = g.stockFreqs.lastOrNull() ?: return emptyList()
        val min = g.minFreq?.takeIf { it in g.availableFreqs } ?: g.availableFreqs.first()
        return if (on) {
            listOf(WriteRequest(g.maxPwrLevelPath, "0", "GPU overclock")) + gpuLimits(g, minOf(min, oc), oc)
        } else {
            gpuLimits(g, minOf(min, stockMax), stockMax) + WriteRequest(g.maxPwrLevelPath, "1", "GPU overclock off")
        }
    }

    private fun ocOff(g: GpuInfo) =
        if (g.ocEnabled) listOf(WriteRequest(g.maxPwrLevelPath, "1", "GPU overclock off")) else emptyList()

    /** Largest table entry not above [fraction] of the table maximum. */
    fun atMost(table: List<Long>, fraction: Double): Long? {
        if (table.isEmpty()) return null
        val limit = table.last() * fraction
        return table.lastOrNull { it <= limit } ?: table.first()
    }

    /** Smallest table entry not below [fraction] of the table maximum. */
    fun atLeast(table: List<Long>, fraction: Double): Long? {
        if (table.isEmpty()) return null
        val limit = table.last() * fraction
        return table.firstOrNull { it >= limit } ?: table.last()
    }

    fun plan(profile: Profile, s: KernelSnapshot, defaults: Map<String, String>, custom: Map<String, String>): List<WriteRequest> =
        when (profile) {
            Profile.BALANCED -> restore(s, defaults)
            Profile.CUSTOM -> restore(s, custom)
            else -> derived(profile, s, defaults)
        }

    /** Restores a recorded set of values (stock defaults or the custom profile). */
    fun restore(s: KernelSnapshot, values: Map<String, String>): List<WriteRequest> {
        val out = ArrayList<WriteRequest>()
        s.cpu.forEach { p ->
            values[p.governorPath]?.let { out += WriteRequest(p.governorPath, it, "${p.label} governor") }
            val min = values[p.minPath]?.toLongOrNull()
            val max = values[p.maxPath]?.toLongOrNull()
            if (min != null && max != null && min <= max) out += cpuLimits(p, min, max)
        }
        s.gpu?.let { g ->
            // Profiles and "restore" always mean stock GPU clocks: cap the OC level first.
            out += ocOff(g)
            g.governorPath?.let { gp -> values[gp]?.let { out += WriteRequest(gp, it, "GPU governor") } }
            val min = g.minPath?.let { values[it] }?.toLongOrNull()
            val max = g.maxPath?.let { values[it] }?.toLongOrNull()
            if (min != null && max != null && min <= max) out += gpuLimits(g, min, max)
        }
        s.queues.forEach { q -> values[q.path]?.let { out += WriteRequest(q.path, it, "${q.device} I/O scheduler") } }
        values[KernelSnapshot.SWAPPINESS_PATH]?.let { out += WriteRequest(KernelSnapshot.SWAPPINESS_PATH, it, "Swappiness") }
        return out
    }

    private fun derived(profile: Profile, s: KernelSnapshot, defaults: Map<String, String>): List<WriteRequest> {
        // Start from stock so switching between profiles never accumulates changes.
        val out = ArrayList<WriteRequest>()
        s.cpu.forEach { p ->
            defaults[p.governorPath]?.let { out += WriteRequest(p.governorPath, it, "${p.label} governor") }
        }
        val n = s.cpu.size
        s.cpu.forEachIndexed { i, p ->
            val t = p.availableFreqs.ifEmpty { return@forEachIndexed }
            val stockMax = defaults[p.maxPath]?.toLongOrNull() ?: t.last()
            val table = t.filter { it <= stockMax }.ifEmpty { t }
            val isLittle = n > 1 && i == 0
            val isPrime = n > 2 && i == n - 1
            val (min, max) = when (profile) {
                Profile.BATTERY -> table.first() to when {
                    isLittle -> atMost(table, 0.85)!!
                    isPrime -> atMost(table, 0.60)!!
                    else -> atMost(table, 0.70)!!
                }
                Profile.PERFORMANCE -> (if (isLittle) table.first() else atLeast(table, 0.35)!!) to table.last()
                Profile.GAMING -> (if (isLittle) atLeast(table, 0.30)!! else atLeast(table, 0.45)!!) to table.last()
                else -> return@forEachIndexed
            }
            out += cpuLimits(p, minOf(min, max), max)
        }
        s.gpu?.let { g ->
            out += ocOff(g)
            val t = g.stockFreqs.ifEmpty { return@let }
            g.governorPath?.let { gp -> defaults[gp]?.let { out += WriteRequest(gp, it, "GPU governor") } }
            val stockMax = g.maxPath?.let { defaults[it] }?.toLongOrNull() ?: t.last()
            val table = t.filter { it <= stockMax }.ifEmpty { t }
            val (min, max) = when (profile) {
                Profile.BATTERY -> table.first() to atMost(table, 0.60)!!
                Profile.PERFORMANCE -> table.first() to table.last()
                Profile.GAMING -> atLeast(table, 0.50)!! to table.last()
                else -> return@let
            }
            out += gpuLimits(g, minOf(min, max), max)
        }
        return out
    }

    private fun List<WriteRequest>.distinctConsecutive(): List<WriteRequest> =
        filterIndexed { i, r -> i == 0 || r.path != this[i - 1].path || r.value != this[i - 1].value }

    /** Every node the app may change, with its current value: what "defaults" and "custom" record. */
    fun currentValues(s: KernelSnapshot): Map<String, String> {
        val m = LinkedHashMap<String, String>()
        s.cpu.forEach { p ->
            p.governor?.let { m[p.governorPath] = it }
            p.minFreq?.let { m[p.minPath] = it.toString() }
            p.maxFreq?.let { m[p.maxPath] = it.toString() }
        }
        s.gpu?.let { g ->
            g.governor?.let { v -> g.governorPath?.let { m[it] = v } }
            g.minFreq?.let { v -> g.minPath?.let { m[it] = v.toString() } }
            g.maxFreq?.let { v -> g.maxPath?.let { m[it] = v.toString() } }
        }
        s.queues.forEach { q -> q.active?.let { m[q.path] = it } }
        s.memory.swappiness?.let { m[KernelSnapshot.SWAPPINESS_PATH] = it.toString() }
        return m
    }
}
