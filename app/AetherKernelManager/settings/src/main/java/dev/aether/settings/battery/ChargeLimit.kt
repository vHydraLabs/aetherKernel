package dev.aether.settings.battery

import android.util.Base64
import dev.aether.kernelmanager.root.RootShell

/**
 * Charge limit, with the battery driver's own control (Samsung's "Protect
 * battery"; drivers/battery_v2 in the r8q kernel, LineageOS' and aetherKernel's):
 * /sys/class/power_supply/battery/batt_full_capacity takes 0–100. At a limit
 * between 1 and 99, sec_bat_check_full_capacity() stops charging when the
 * level reaches it and charges again at 2 % below; 0 or 100 is no limit. The
 * driver starts at 0 on every boot, so a Magisk/KernelSU service.d script
 * writes the limit again after each boot.
 */
object ChargeLimit {
    const val NODE = "/sys/class/power_supply/battery/batt_full_capacity"
    const val SCRIPT = "/data/adb/service.d/aetheros-charge-limit.sh"
    private const val MARK = "# aetheros-charge-limit"
    /** 0 = no limit. */
    val CHOICES = listOf(0, 80, 85, 90)

    sealed interface State {
        data object NoRoot : State
        data object NotSupported : State
        /** [limit]: the driver's value now (0 = none); [atBoot]: the script's, 0 without one. */
        data class Ready(val limit: Int, val atBoot: Int) : State
    }

    fun read(shell: RootShell): State {
        val r = shell.run("if [ -w $NODE ]; then echo \"NODE=$(cat $NODE)\"; fi; cat $SCRIPT 2>/dev/null")
        if (r.exitCode == -1) return State.NoRoot
        return parse(r.output)
    }

    fun parse(output: String): State {
        val lines = output.lines().map { it.trim() }
        val now = lines.firstOrNull { it.startsWith("NODE=") }?.removePrefix("NODE=")?.toIntOrNull()
            ?: return State.NotSupported
        val boot = lines.firstOrNull { it.startsWith(MARK) }?.removePrefix(MARK)?.trim()?.toIntOrNull() ?: 0
        return State.Ready(normalise(now), normalise(boot))
    }

    private fun normalise(v: Int) = if (v in 1..99) v else 0

    fun script(limit: Int): String {
        require(limit in 1..99)
        return buildString {
            append("#!/system/bin/sh\n")
            append("$MARK $limit\n")
            append("# aetherOS charge limit, written by aetherSettings. Delete this file to charge to 100 %.\n")
            append("n=$NODE\n")
            append("i=0; while [ ! -w \$n ] && [ \$i -lt 60 ]; do sleep 1; i=\$((i + 1)); done\n")
            append("echo $limit > \$n\n")
            append("exit 0\n")
        }
    }

    /** Sets the limit now and at every boot (0: none). null on success, else the error. */
    fun apply(shell: RootShell, limit: Int): String? {
        require(limit in CHOICES)
        val now = "echo $limit > $NODE && [ \"\$(cat $NODE)\" = $limit ] || { echo 'the battery driver did not take the value'; exit 1; }"
        val boot = if (limit == 0) {
            "rm -f $SCRIPT"
        } else {
            val b64 = Base64.encodeToString(script(limit).toByteArray(), Base64.NO_WRAP)
            "[ -d /data/adb ] || { echo 'no /data/adb: Magisk or KernelSU needed'; exit 1; }; " +
                "mkdir -p /data/adb/service.d && echo $b64 | base64 -d > $SCRIPT.tmp && " +
                "chmod 755 $SCRIPT.tmp && mv -f $SCRIPT.tmp $SCRIPT"
        }
        val r = shell.run("$now && $boot")
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }
}
