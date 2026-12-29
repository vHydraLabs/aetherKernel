package dev.aether.kernelmanager.kernel

/**
 * Discovers which nodes exist and reads them. Nothing is assumed: every
 * directory is listed first, and a missing node simply leaves its field
 * null so the UI hides the control.
 */
class KernelProbe(private val access: NodeAccess, private val kernelRelease: String) {

    private data class Layout(
        val policies: List<Pair<Int, String>>,
        val kgslDir: String?,
        val devfreqDir: String?,
        val blockDevices: List<String>,
        val zones: List<Int>,
        val zramDevice: String?,
    )

    @Volatile private var layout: Layout? = null

    fun invalidate() { layout = null }

    private fun discover(): Layout {
        layout?.let { return it }
        val policies = access.list(CPUFREQ).mapNotNull { n ->
            POLICY.matchEntire(n)?.groupValues?.get(1)?.toIntOrNull()?.let { it to "$CPUFREQ/$n" }
        }.sortedBy { it.first }

        val kgsl = KGSL.takeIf { access.list(it).isNotEmpty() }
        val devfreq = when {
            kgsl != null && access.list("$kgsl/devfreq").contains("governor") -> "$kgsl/devfreq"
            else -> access.list(DEVFREQ_CLASS).firstOrNull { it.contains("kgsl") }?.let { "$DEVFREQ_CLASS/$it" }
        }
        val blocks = access.list("/sys/block").filter { BLOCK.matches(it) }.sorted()
        val zones = access.list(THERMAL).mapNotNull { ZONE.matchEntire(it)?.groupValues?.get(1)?.toIntOrNull() }.sorted()
        val zram = access.list("/sys/block").firstOrNull { it == "zram0" }
        return Layout(policies, kgsl, devfreq, blocks, zones, zram).also { layout = it }
    }

    fun snapshot(): KernelSnapshot {
        val l = discover()
        val paths = ArrayList<String>(512)

        val cpuFiles = listOf(
            "related_cpus", "scaling_available_frequencies", "scaling_available_governors",
            "scaling_governor", "scaling_min_freq", "scaling_max_freq", "scaling_cur_freq",
            "cpuinfo_min_freq", "cpuinfo_max_freq", "stats/time_in_state",
        )
        l.policies.forEach { (_, d) -> cpuFiles.forEach { paths += "$d/$it" } }
        // qcom-cpufreq-hw publishes the firmware limit on the first CPU of each policy.
        l.policies.forEach { (id, _) -> paths += "/sys/devices/system/cpu/cpu$id/dcvsh_freq_limit" }

        l.kgslDir?.let { k -> listOf("gpu_model", "gpu_busy_percentage", "temp", "thermal_pwrlevel", "max_pwrlevel").forEach { paths += "$k/$it" } }
        l.devfreqDir?.let { d ->
            listOf("available_frequencies", "available_governors", "governor", "min_freq", "max_freq", "cur_freq")
                .forEach { paths += "$d/$it" }
        }
        l.blockDevices.forEach { paths += "/sys/block/$it/queue/scheduler" }
        l.zones.forEach { z ->
            val d = "$THERMAL/thermal_zone$z"
            paths += "$d/type"; paths += "$d/temp"
            (0 until MAX_TRIPS).forEach { t -> paths += "$d/trip_point_${t}_type"; paths += "$d/trip_point_${t}_temp" }
        }
        l.zramDevice?.let { z -> listOf("comp_algorithm", "disksize", "mm_stat").forEach { paths += "/sys/block/$z/$it" } }
        paths += listOf(
            "/proc/meminfo", KernelSnapshot.SWAPPINESS_PATH, "/proc/version", BOOT_ID,
            "$AETHER/name", "$AETHER/version", "$AETHER/codename", "$AETHER/api", "$AETHER/base", "$AETHER/build", "$AETHER/features",
        )

        val v = access.readMany(paths)

        val cpu = l.policies.mapIndexed { index, (id, d) ->
            val cpus = parseCpuList(v["$d/related_cpus"])
            CpuPolicy(
                id = id, dir = d, cpus = cpus,
                label = clusterLabel(index, l.policies.size, cpus),
                availableFreqs = parseLongs(v["$d/scaling_available_frequencies"]).sorted(),
                availableGovernors = parseWords(v["$d/scaling_available_governors"]),
                governor = v["$d/scaling_governor"]?.ifBlank { null },
                minFreq = v["$d/scaling_min_freq"]?.toLongOrNull(),
                maxFreq = v["$d/scaling_max_freq"]?.toLongOrNull(),
                curFreq = v["$d/scaling_cur_freq"]?.toLongOrNull(),
                hwMinFreq = v["$d/cpuinfo_min_freq"]?.toLongOrNull(),
                hwMaxFreq = v["$d/cpuinfo_max_freq"]?.toLongOrNull(),
                dcvshLimit = v["/sys/devices/system/cpu/cpu$id/dcvsh_freq_limit"]?.toLongOrNull(),
                timeInState = parseTimeInState(v["$d/stats/time_in_state"]),
            )
        }

        val aetherFeatures = parseKeyValues(v["$AETHER/features"])
        val gpu = l.kgslDir?.let { k ->
            val d = l.devfreqDir
            val freqs = d?.let { parseLongs(v["$it/available_frequencies"]).sorted() }.orEmpty()
            GpuInfo(
                kgslDir = k, devfreqDir = d,
                model = v["$k/gpu_model"]?.ifBlank { null },
                availableFreqs = freqs,
                availableGovernors = d?.let { parseWords(v["$it/available_governors"]) }.orEmpty(),
                governor = d?.let { v["$it/governor"]?.ifBlank { null } },
                minFreq = d?.let { v["$it/min_freq"]?.toLongOrNull() },
                maxFreq = d?.let { v["$it/max_freq"]?.toLongOrNull() },
                curFreq = d?.let { v["$it/cur_freq"]?.toLongOrNull() },
                busyPercent = v["$k/gpu_busy_percentage"]?.filter { it.isDigit() }?.toIntOrNull(),
                // kgsl "temp" is in millidegrees C on this kernel.
                tempC = v["$k/temp"]?.toLongOrNull()?.let { if (it > 1000) it / 1000.0 else it.toDouble() },
                thermalPwrLevel = v["$k/thermal_pwrlevel"]?.toIntOrNull(),
                maxPwrLevel = v["$k/max_pwrlevel"]?.trim()?.toIntOrNull(),
                // Only when the kernel says it added the level AND this chip's bin has it.
                ocHz = aetherFeatures["gpu_oc_hz"]?.toLongOrNull()
                    ?.takeIf { aetherFeatures["gpu_oc"] == "1" && it in freqs },
            )
        }

        val queues = l.blockDevices.mapNotNull { b ->
            v["/sys/block/$b/queue/scheduler"]?.let { parseScheduler(b, it) }
        }

        val zones = l.zones.mapNotNull { z ->
            val d = "$THERMAL/thermal_zone$z"
            val type = v["$d/type"] ?: return@mapNotNull null
            val trips = (0 until MAX_TRIPS).mapNotNull { t ->
                val tt = v["$d/trip_point_${t}_type"]
                val tv = v["$d/trip_point_${t}_temp"]?.toLongOrNull()
                if (tt != null && tv != null) TripPoint(tt, tv) else null
            }
            ThermalZone(z, type, v["$d/temp"]?.toLongOrNull(), trips)
        }

        val zram = l.zramDevice?.let { z ->
            val alg = v["/sys/block/$z/comp_algorithm"]
            val mm = parseLongs(v["/sys/block/$z/mm_stat"])
            ZramInfo(
                device = z,
                algorithms = parseWords(alg?.replace("[", "")?.replace("]", "")),
                activeAlgorithm = alg?.let { BRACKET.find(it)?.groupValues?.get(1) },
                diskSizeBytes = v["/sys/block/$z/disksize"]?.toLongOrNull(),
                origBytes = mm.getOrNull(0), comprBytes = mm.getOrNull(1), memUsedBytes = mm.getOrNull(2),
            )
        }

        val aether = v["$AETHER/version"]?.let { ver ->
            AetherInfo(
                name = v["$AETHER/name"].orEmpty(), version = ver,
                codename = v["$AETHER/codename"].orEmpty(),
                api = v["$AETHER/api"]?.toIntOrNull(),
                base = v["$AETHER/base"]?.takeIf { it.isNotBlank() },
                build = parseKeyValues(v["$AETHER/build"]),
                features = aetherFeatures.filterKeys { it != "gpu_oc_hz" }.mapValues { it.value == "1" },
            )
        }

        return KernelSnapshot(
            identity = KernelIdentity(kernelRelease, v["/proc/version"], aether),
            bootId = v[BOOT_ID],
            cpu = cpu, gpu = gpu, queues = queues, thermal = zones,
            memory = MemoryState(parseMeminfo(v["/proc/meminfo"]), v[KernelSnapshot.SWAPPINESS_PATH]?.toIntOrNull(), zram),
            readableWithoutRoot = !access.canWrite,
        )
    }

    /** Full kernel config from /proc/config.gz (CONFIG_IKCONFIG_PROC=y), root only. */
    fun kernelConfig(): Map<String, String>? {
        val out = access.runRoot("zcat /proc/config.gz 2>/dev/null || gzip -dc /proc/config.gz") ?: return null
        return out.lineSequence().mapNotNull { line ->
            when {
                line.startsWith("CONFIG_") -> line.substringBefore('=') to line.substringAfter('=')
                line.startsWith("# CONFIG_") && line.endsWith(" is not set") ->
                    line.removePrefix("# ").substringBefore(' ') to "n"
                else -> null
            }
        }.toMap()
    }

    companion object {
        const val CPUFREQ = "/sys/devices/system/cpu/cpufreq"
        const val KGSL = "/sys/class/kgsl/kgsl-3d0"
        const val DEVFREQ_CLASS = "/sys/class/devfreq"
        const val THERMAL = "/sys/class/thermal"
        const val AETHER = "/sys/kernel/aether"
        const val BOOT_ID = "/proc/sys/kernel/random/boot_id"
        private const val MAX_TRIPS = 4
        private val POLICY = Regex("policy(\\d+)")
        private val ZONE = Regex("thermal_zone(\\d+)")
        // UFS LUNs (sda..sdf) and the microSD slot. Not loop/dm/zram/ram.
        private val BLOCK = Regex("sd[a-z]+|mmcblk\\d+")
        private val BRACKET = Regex("\\[([^\\]]+)]")

        fun parseLongs(s: String?): List<Long> =
            s?.trim()?.split(Regex("\\s+"))?.mapNotNull { it.toLongOrNull() }.orEmpty()

        fun parseWords(s: String?): List<String> =
            s?.trim()?.split(Regex("\\s+"))?.filter { it.isNotEmpty() }.orEmpty()

        fun parseCpuList(s: String?): List<Int> = parseWords(s).flatMap { tok ->
            tok.split(',').flatMap { part ->
                val r = part.split('-')
                if (r.size == 2) (r[0].toInt()..r[1].toInt()).toList() else listOfNotNull(part.toIntOrNull())
            }
        }.sorted()

        fun parseScheduler(device: String, s: String): BlockQueue {
            val words = s.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            val active = words.firstOrNull { it.startsWith("[") }?.trim('[', ']')
            return BlockQueue(device, words.map { it.trim('[', ']') }, active)
        }

        fun parseTimeInState(s: String?): Map<Long, Long> = s?.lineSequence()?.mapNotNull { l ->
            val p = l.trim().split(Regex("\\s+"))
            if (p.size == 2) p[0].toLongOrNull()?.let { f -> p[1].toLongOrNull()?.let { f to it } } else null
        }?.toMap().orEmpty()

        fun parseKeyValues(s: String?): Map<String, String> = s?.lineSequence()?.mapNotNull { l ->
            val i = l.indexOf('=')
            if (i > 0) l.substring(0, i).trim() to l.substring(i + 1).trim() else null
        }?.toMap().orEmpty()

        fun parseMeminfo(s: String?): Map<String, Long> = s?.lineSequence()?.mapNotNull { l ->
            val k = l.substringBefore(':', "").trim()
            val n = l.substringAfter(':', "").trim().substringBefore(' ').toLongOrNull()
            if (k.isNotEmpty() && n != null) k to n else null
        }?.toMap().orEmpty()

        /** SM8250 has 4 Cortex-A55 + 3 Cortex-A77 + 1 Cortex-A77 prime; name them only when the layout matches. */
        fun clusterLabel(index: Int, count: Int, cpus: List<Int>): String {
            val range = if (cpus.isEmpty()) "" else if (cpus.size == 1) " · CPU${cpus[0]}" else " · CPU${cpus.first()}–${cpus.last()}"
            val name = if (count == 3) listOf("Little", "Big", "Prime")[index] else "Cluster ${index + 1}"
            return name + range
        }
    }
}
