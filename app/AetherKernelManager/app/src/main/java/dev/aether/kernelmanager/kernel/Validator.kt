package dev.aether.kernelmanager.kernel

/**
 * The only gate between the UI and a kernel write. A request passes only
 * if its path is a node that was discovered in the current snapshot and
 * its value is one the kernel itself advertised for that node. Thermal,
 * voltage and any other node are never writable from the app.
 */
object Validator {
    private val SAFE_TOKEN = Regex("[A-Za-z0-9_.\\-]{1,64}")

    /** Returns null when the request is allowed, else the reason. */
    fun check(req: WriteRequest, s: KernelSnapshot): String? {
        if (!SAFE_TOKEN.matches(req.value)) return "value contains unsupported characters"

        s.cpu.forEach { p ->
            when (req.path) {
                p.governorPath ->
                    return if (req.value in p.availableGovernors) null
                    else "governor '${req.value}' is not built into this kernel for ${p.label}"
                p.minPath, p.maxPath -> return checkCpuFreq(req.value, p)
            }
        }
        s.gpu?.let { g ->
            if (req.path == g.maxPwrLevelPath) {
                return if (!g.ocAvailable) "this kernel or chip has no GPU overclock level"
                else if (req.value == "0" || req.value == "1") null
                else "GPU overclock switch accepts only 0 (on) or 1 (off)"
            }
            when (req.path) {
                g.governorPath ->
                    return if (req.value in g.availableGovernors) null
                    else "GPU governor '${req.value}' is not available"
                g.minPath, g.maxPath -> {
                    val f = req.value.toLongOrNull() ?: return "not a frequency"
                    return if (f in g.availableFreqs) null else "GPU frequency $f Hz is not in the GPU table"
                }
            }
        }
        s.queues.forEach { q ->
            if (req.path == q.path) {
                return if (req.value in q.schedulers) null else "I/O scheduler '${req.value}' is not available on ${q.device}"
            }
        }
        if (req.path == KernelSnapshot.SWAPPINESS_PATH && s.memory.swappiness != null) {
            val n = req.value.toIntOrNull() ?: return "swappiness must be a number"
            return if (n in 0..KernelSnapshot.SWAPPINESS_MAX) null else "swappiness must be 0–${KernelSnapshot.SWAPPINESS_MAX}"
        }
        return "this node is not managed by Aether Kernel Manager"
    }

    private fun checkCpuFreq(value: String, p: CpuPolicy): String? {
        val f = value.toLongOrNull() ?: return "not a frequency"
        if (p.availableFreqs.isNotEmpty() && f !in p.availableFreqs) return "$f kHz is not in the ${p.label} frequency table"
        p.hwMaxFreq?.let { if (f > it) return "$f kHz is above the hardware maximum ($it kHz)" }
        p.hwMinFreq?.let { if (f < it) return "$f kHz is below the hardware minimum ($it kHz)" }
        if (p.availableFreqs.isEmpty() && (p.hwMinFreq == null || p.hwMaxFreq == null)) return "frequency table not readable"
        return null
    }

    /** Pairwise rule the kernel also enforces; checked up front for a clear message. */
    fun checkRange(min: Long, max: Long): String? =
        if (min <= max) null else "minimum must not be above maximum"
}
