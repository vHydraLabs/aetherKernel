package dev.aether.kernelmanager.stats

/**
 * Battery health and what keeps the phone awake, from the kernel and Android:
 *  - fg_asoc: the fuel gauge's learned full capacity as a percentage of the design
 *    capacity (drivers/battery_v2 max77705_fuelgauge, POWER_SUPPLY_PROP_ENERGY_FULL:
 *    FULLCAPNOM * 100 / design); an estimate the gauge refines with each charge.
 *  - battery_cycle: charge cycles, but only when the system writes them (One UI does;
 *    the driver starts at -1 and LineageOS never sets it), so usually not known here.
 *  - `dumpsys power`: the wake locks held right now, with the app (uid) holding them.
 */
object Stats {
    private const val BAT = "/sys/class/power_supply/battery"

    data class BatteryHealth(val capacityPercent: Int?, val cycles: Int?)

    fun batteryScript() =
        "echo ASOC=$(cat $BAT/fg_asoc 2>/dev/null); echo CYCLE=$(cat $BAT/battery_cycle 2>/dev/null)"

    fun parseBattery(out: String): BatteryHealth {
        fun v(k: String) = out.lines().firstOrNull { it.startsWith("$k=") }?.substringAfter('=')?.trim()?.toIntOrNull()
        return BatteryHealth(v("ASOC")?.takeIf { it in 1..120 }, v("CYCLE")?.takeIf { it >= 0 })
    }

    data class WakeLock(val kind: String, val tag: String, val uid: Int?)

    private val WAKE = Regex("""^\s+(\w+_WAKE_LOCK)\s+'(.*?)'.*$""")
    private val UID = Regex("""\(uid=(\d+)""")
    private val WS = Regex("""WorkSource\{(\d+)""")

    /** Wake locks in a `dumpsys power` dump ("Wake Locks: size=N" section). */
    fun parseWakeLocks(dump: String): List<WakeLock> {
        val lines = dump.lines()
        val start = lines.indexOfFirst { it.trim().startsWith("Wake Locks: size=") }
        if (start < 0) return emptyList()
        return lines.drop(start + 1).takeWhile { it.isNotBlank() }.mapNotNull { l ->
            val m = WAKE.find(l) ?: return@mapNotNull null
            val uid = (WS.find(l) ?: UID.find(l))?.groupValues?.get(1)?.toIntOrNull()
            WakeLock(m.groupValues[1], m.groupValues[2], uid)
        }
    }
}
