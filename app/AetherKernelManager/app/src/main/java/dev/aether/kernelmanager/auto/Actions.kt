package dev.aether.kernelmanager.auto

import dev.aether.kernelmanager.root.RootShell

/**
 * Shell scripts (run as root) for per-app refresh rates, game mode and the
 * accessibility switch. Android's own settings only: Settings.System
 * peak_refresh_rate / min_refresh_rate (what "Smooth display" sets),
 * Settings.Global zen_mode via `cmd notification set_dnd`, and
 * heads_up_notifications_enabled.
 */
object Actions {
    const val PEAK = "peak_refresh_rate"
    const val MIN = "min_refresh_rate"
    const val ZEN = "zen_mode"
    const val HEADS_UP = "heads_up_notifications_enabled"
    const val SERVICE = "dev.aether.kernelmanager/dev.aether.kernelmanager.auto.AppWatcherService"

    /** "KEY=value" lines for [system] and [global] settings. */
    fun readScript(system: List<String>, global: List<String>): String =
        (system.map { "echo \"$it=$(settings get system $it)\"" } + global.map { "echo \"$it=$(settings get global $it)\"" })
            .joinToString("; ")

    fun parseValues(out: String, keys: List<String>): Map<String, String> =
        out.lines().mapNotNull { l ->
            val k = l.substringBefore('=', "")
            if (k in keys) k to l.substringAfter('=').trim().ifEmpty { "null" } else null
        }.toMap()

    private fun put(ns: String, key: String, v: String) =
        if (v == "null") "settings delete $ns $key" else "settings put $ns $key ${RootShell.quote(v)}"

    /** [hz]: force that rate while the app is on screen; null: the user's own values, [saved]. */
    fun refreshScript(hz: Int?, saved: Map<String, String>): String =
        if (hz != null) "settings put system $PEAK $hz.0; settings put system $MIN $hz.0"
        else listOf(PEAK, MIN).joinToString("; ") { put("system", it, saved[it] ?: "null") }

    /** Game mode on: Do not disturb (priority only), no heads-up pop-ups, up to 120 Hz. */
    fun gameOnScript(): String =
        "cmd notification set_dnd priority; settings put global $HEADS_UP 0; settings put system $PEAK 120.0"

    /** Game mode off: everything as it was before ([saved], read when it turned on). */
    fun gameOffScript(saved: Map<String, String>): String {
        val dnd = when (saved[ZEN]) {
            "1" -> "priority"; "2" -> "none"; "3" -> "alarms"; else -> "off"
        }
        return listOf(
            "cmd notification set_dnd $dnd",
            put("global", HEADS_UP, saved[HEADS_UP] ?: "1"),
            put("system", PEAK, saved[PEAK] ?: "null"),
        ).joinToString("; ")
    }

    /** Adds or removes the app watcher in Settings.Secure enabled_accessibility_services. */
    fun accessibilityScript(on: Boolean): String {
        val c = SERVICE
        return if (on) {
            "cur=$(settings get secure enabled_accessibility_services); " +
                "case \":\$cur:\" in *\":$c:\"*) ;; *) if [ -z \"\$cur\" ] || [ \"\$cur\" = null ]; then new=$c; " +
                "else new=\"\$cur:$c\"; fi; settings put secure enabled_accessibility_services \"\$new\";; esac; " +
                "settings put secure accessibility_enabled 1"
        } else {
            "cur=$(settings get secure enabled_accessibility_services); " +
                "new=$(echo \"\$cur\" | tr ':' '\\n' | grep -vxF $c | grep -v '^null\$' | paste -sd: -); " +
                "if [ -z \"\$new\" ]; then settings delete secure enabled_accessibility_services; " +
                "else settings put secure enabled_accessibility_services \"\$new\"; fi"
        }
    }

    fun accessibilityOn(enabledServices: String?): Boolean =
        enabledServices?.split(':')?.any { it.equals(SERVICE, ignoreCase = true) } == true
}
