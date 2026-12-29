package dev.aether.kernelmanager.kernel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fake sysfs: a map of files plus directory listings, recording writes. */
private class FakeNodes(val files: MutableMap<String, String>, val dirs: Map<String, List<String>>) : NodeAccess {
    val writes = mutableListOf<Pair<String, String>>()
    override val canWrite = true
    override fun readMany(paths: Collection<String>) = paths.associateWith { files[it] }
    override fun list(dir: String) = dirs[dir].orEmpty()
    override fun write(path: String, value: String): String? {
        writes += path to value
        // Mimic the kernel: the scheduler node keeps its list and brackets the active entry.
        files[path] = if (path.endsWith("/queue/scheduler"))
            files[path]!!.replace("[", "").replace("]", "").split(" ").joinToString(" ") { if (it == value) "[$it]" else it }
        else value
        return null
    }
    override fun runRoot(command: String): String? = null
}

class KernelLogicTest {

    // Shapes taken from SM8250: three cpufreq-hw policies, kgsl devfreq in Hz.
    private val little = listOf(300000L, 403200, 518400, 614400, 691200, 787200, 883200, 979200, 1075200, 1171200, 1248000, 1344000, 1420800, 1516800, 1612800, 1708800, 1804800)
    private val big = listOf(710400L, 825600, 940800, 1056000, 1171200, 1286400, 1382400, 1478400, 1574400, 1670400, 1766400, 1862400, 1958400, 2054400, 2150400, 2246400, 2342400, 2419200)
    private val prime = listOf(844800L, 960000, 1075200, 1190400, 1305600, 1401600, 1516800, 1632000, 1747200, 1862400, 1977600, 2073600, 2169600, 2265600, 2361600, 2457600, 2553600, 2649600, 2745600, 2841600)
    private val gpu = listOf(587000000L, 525000000, 490000000, 441600000, 400000000, 305000000)

    private fun fake(): FakeNodes {
        val f = mutableMapOf<String, String>()
        val c = KernelProbe.CPUFREQ
        listOf(Triple(0, "0-3", little), Triple(4, "4-6", big), Triple(7, "7", prime)).forEach { (id, cpus, t) ->
            val d = "$c/policy$id"
            f["$d/related_cpus"] = cpus.replace("-", " ").let { if (cpus.contains('-')) cpus.split('-').let { (a, b) -> (a.toInt()..b.toInt()).joinToString(" ") } else cpus }
            f["$d/scaling_available_frequencies"] = t.joinToString(" ") + " "
            f["$d/scaling_available_governors"] = "conservative powersave userspace ondemand performance schedutil"
            f["$d/scaling_governor"] = "schedutil"
            f["$d/scaling_min_freq"] = t.first().toString()
            f["$d/scaling_max_freq"] = t.last().toString()
            f["$d/scaling_cur_freq"] = t[t.size / 2].toString()
            f["$d/cpuinfo_min_freq"] = t.first().toString()
            f["$d/cpuinfo_max_freq"] = t.last().toString()
        }
        val dv = "${KernelProbe.KGSL}/devfreq"
        f["$dv/available_frequencies"] = gpu.joinToString(" ")
        f["$dv/available_governors"] = "msm-adreno-tz performance powersave userspace simple_ondemand"
        f["$dv/governor"] = "msm-adreno-tz"
        f["$dv/min_freq"] = "305000000"; f["$dv/max_freq"] = "587000000"; f["$dv/cur_freq"] = "305000000"
        f["${KernelProbe.KGSL}/gpu_model"] = "Adreno650v2"
        f["/sys/block/sda/queue/scheduler"] = "[mq-deadline] kyber bfq none"
        f[KernelSnapshot.SWAPPINESS_PATH] = "130"
        f[KernelProbe.BOOT_ID] = "boot-1"
        f["/sys/class/thermal/thermal_zone1/type"] = "cpu-1-0-usr"
        f["/sys/class/thermal/thermal_zone1/temp"] = "41300"
        f["/sys/class/thermal/thermal_zone1/trip_point_0_type"] = "passive"
        f["/sys/class/thermal/thermal_zone1/trip_point_0_temp"] = "95000"
        f["${KernelProbe.AETHER}/version"] = "27.0"
        f["${KernelProbe.AETHER}/name"] = "Aether Kernel 27.0 – Rio de Janeiro"
        f["${KernelProbe.AETHER}/features"] = "iosched_bfq=1\noverclock=0"
        f["${KernelProbe.AETHER}/api"] = "2"
        f["${KernelProbe.AETHER}/base"] = "un1ca"
        val dirs = mapOf(
            c to listOf("policy0", "policy4", "policy7"),
            KernelProbe.KGSL to listOf("devfreq", "gpu_model"),
            "${KernelProbe.KGSL}/devfreq" to listOf("governor", "min_freq"),
            "/sys/block" to listOf("loop0", "sda", "zram0", "dm-0"),
            KernelProbe.THERMAL to listOf("thermal_zone1", "cooling_device0"),
        )
        return FakeNodes(f, dirs)
    }

    @Test fun probeDiscoversClustersGpuAndQueues() {
        val s = KernelProbe(fake(), "4.19.113-Aether-27.0").snapshot()
        assertEquals(listOf("Little · CPU0–3", "Big · CPU4–6", "Prime · CPU7"), s.cpu.map { it.label })
        assertEquals(2841600L, s.cpu[2].hwMaxFreq)
        assertEquals(gpu.sorted(), s.gpu!!.availableFreqs)
        assertEquals(listOf("sda"), s.queues.map { it.device })
        assertEquals("mq-deadline", s.queues[0].active)
        assertEquals(41.3, s.cpuTempC!!, 0.001)
        assertEquals(true, s.identity.aether!!.features["iosched_bfq"])
        assertEquals(false, s.identity.aether!!.features["overclock"])
        assertEquals("un1ca", s.identity.aether!!.base)
        assertEquals(2, s.identity.aether!!.api)
    }

    @Test fun validatorRejectsInventedFrequenciesAndForeignNodes() {
        val s = KernelProbe(fake(), "r").snapshot()
        val p = s.cpu[2]
        assertNull(Validator.check(WriteRequest(p.maxPath, "2841600", ""), s))
        assertNotNull(Validator.check(WriteRequest(p.maxPath, "3091200", ""), s)) // not in table: no overclock
        assertNotNull(Validator.check(WriteRequest(p.governorPath, "interactive", ""), s)) // not built in
        assertNotNull(Validator.check(WriteRequest("/sys/class/thermal/thermal_zone1/trip_point_0_temp", "120000", ""), s))
        assertNotNull(Validator.check(WriteRequest(p.maxPath, "1; reboot", ""), s))
        assertNotNull(Validator.check(WriteRequest(s.gpu!!.maxPath!!, "670000000", ""), s)) // other speed bin
        assertNotNull(Validator.check(WriteRequest(KernelSnapshot.SWAPPINESS_PATH, "201", ""), s))
        assertNull(Validator.check(WriteRequest("/sys/block/sda/queue/scheduler", "bfq", ""), s))
    }

    @Test fun profilesStayInsideTablesAndNeverExceedStock() {
        val s = KernelProbe(fake(), "r").snapshot()
        val defaults = Planner.currentValues(s)
        for (profile in listOf(Profile.BATTERY, Profile.PERFORMANCE, Profile.GAMING)) {
            val plan = Planner.plan(profile, s, defaults, emptyMap())
            assertTrue(plan.isNotEmpty())
            plan.forEach { r -> assertNull("$profile ${r.path}=${r.value}", Validator.check(r, s)) }
            s.cpu.forEach { p ->
                val max = plan.last { it.path == p.maxPath }.value.toLong()
                val min = plan.last { it.path == p.minPath }.value.toLong()
                assertTrue(max <= p.hwMaxFreq!!)
                assertTrue(min <= max)
            }
        }
        val battery = Planner.plan(Profile.BATTERY, s, defaults, emptyMap())
        assertTrue(battery.last { it.path == s.cpu[2].maxPath }.value.toLong() < prime.last())
    }

    @Test fun limitOrderingAvoidsMinAboveMax() {
        val s = KernelProbe(fake(), "r").snapshot()
        val p = s.cpu[1]
        val w = Planner.cpuLimits(p, 1574400, 1958400)
        assertEquals(listOf(p.minPath to "710400", p.maxPath to "1958400", p.minPath to "1574400"), w.map { it.path to it.value })
    }

    @Test fun applyAndRestoreRoundTrip() {
        val nodes = fake()
        val probe = KernelProbe(nodes, "r")
        val s0 = probe.snapshot()
        val stock = Planner.currentValues(s0)
        Planner.plan(Profile.BATTERY, s0, stock, emptyMap()).forEach { nodes.write(it.path, it.value) }
        assertTrue(probe.snapshot().cpu[2].maxFreq!! < prime.last())
        Planner.restore(probe.snapshot(), stock).forEach { nodes.write(it.path, it.value) }
        assertEquals(stock, Planner.currentValues(probe.snapshot()))
    }

    @Test fun batchParserHandlesMissingAndMultiline() {
        val out = mutableMapOf<String, String?>()
        val m = DeviceNodeAccess.MARK
        DeviceNodeAccess.parseBatch("${m}1/a\n42\n\n${m}0/b\n${m}1/c\n1 2\n3 4\n\n", out)
        assertEquals("42", out["/a"]); assertNull(out["/b"]); assertEquals("1 2\n3 4", out["/c"])
    }

    @Test fun parsers() {
        assertEquals(listOf(0, 1, 2, 3, 7), KernelProbe.parseCpuList("0-3 7"))
        assertEquals("kyber", KernelProbe.parseScheduler("sda", "mq-deadline [kyber] none").active)
        assertEquals("bfq", KernelController.normalise("mq-deadline kyber [bfq] none"))
        assertEquals(1171200L, Planner.atMost(big, 0.50))
        assertEquals(true, KernelController.isSupportedModel("SM-G780G"))
        assertEquals(false, KernelController.isSupportedModel("SM-G780F"))
    }

    @Test fun identityLabels() {
        val llvm = "Linux version 4.19.325-cip136-st20-Aether-27.0 (aether@rio-de-janeiro) " +
            "(Ubuntu clang version 20.1.2 (0ubuntu1~24.04.3), Ubuntu LLD 20.1.2) #1 SMP PREEMPT Tue Dec 29 00:00:00 UTC 2026"
        assertEquals("Ubuntu clang version 20.1.2 (0ubuntu1~24.04.3), Ubuntu LLD 20.1.2",
            dev.aether.kernelmanager.ui.screens.compilerOf(llvm))
        val gnu = "Linux version 4.19.113-Aether-27.0 (aether@rio-de-janeiro) (Ubuntu clang version 14.0.6) #1 SMP PREEMPT Tue Dec 29 00:00:00 UTC 2026"
        assertEquals("Ubuntu clang version 14.0.6", dev.aether.kernelmanager.ui.screens.compilerOf(gnu))
        assertEquals("UN1CA One UI 8 (Android 16)", dev.aether.kernelmanager.ui.screens.romFamilyLabel("un1ca"))
        assertEquals("not reported by this kernel", dev.aether.kernelmanager.ui.screens.romFamilyLabel(null))
    }
}
