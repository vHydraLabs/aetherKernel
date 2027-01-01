package dev.aether.settings.look

import dev.aether.kernelmanager.root.RootShell

/**
 * Apariencia: Android's own switches, set as root.
 *
 * Blur: aetherOS turns on Android's cross-window blur (ro.surface_flinger.
 * supports_background_blur=1 in product's build.prop); Settings.Global
 * disable_window_blurs is the system's own off switch (Developer options,
 * "Allow window-level blurs"). Battery saver turns blur off by itself
 * (ro.sf.blurs_are_expensive=1).
 *
 * AMOLED shade: the non-static overlay dev.aetheros.overlay.amoledShade
 * (aetheros/overlays/gen_overlays.py), turned on and off with `cmd overlay`.
 *
 * Accent colour: Settings.Secure theme_customization_overlay_packages, the JSON
 * SystemUI's ThemeOverlayController reads to build the Material You palette
 * (what the wallpaper picker writes): a preset seed colour and style, or the
 * colours of the wallpaper.
 */
object Look {
    const val AMOLED_PKG = "dev.aetheros.overlay.amoledShade"
    private const val THEME = "theme_customization_overlay_packages"

    enum class Accent(val label: String, val seed: String?, val style: String) {
        WALLPAPER("Automático (del fondo)", null, "TONAL_SPOT"),
        WHITE("Blanco", "ffffff", "MONOCHROMATIC"),
        GRAPHITE("Grafito", "5f6b73", "NEUTRAL"),
        RIO_BLUE("Azul Río", "1e6fd9", "TONAL_SPOT"),
        SEA_GREEN("Verde mar", "1f8a78", "TONAL_SPOT"),
        SAND("Arena", "c9a36a", "TONAL_SPOT"),
    }

    data class State(
        val blurSupported: Boolean,
        val blur: Boolean,
        /** null: the overlay is not on this build. */
        val amoledShade: Boolean?,
        /** null: a colour chosen elsewhere (the wallpaper picker). */
        val accent: Accent?,
    )

    fun read(shell: RootShell): State? {
        val r = shell.run(
            "echo BLURPROP=$(getprop ro.surface_flinger.supports_background_blur); " +
                "echo BLUROFF=$(settings get global disable_window_blurs); " +
                "echo AMOLED=$(cmd overlay list --user 0 | grep -F ' $AMOLED_PKG' | tr -d ' '); " +
                "echo THEME=$(settings get secure $THEME)"
        )
        if (r.exitCode == -1) return null
        return parse(r.output)
    }

    fun parse(out: String): State {
        fun v(k: String) = out.lines().firstOrNull { it.startsWith("$k=") }?.removePrefix("$k=")?.trim().orEmpty()
        val amoled = v("AMOLED").let {
            when {
                it.startsWith("[x]") -> true
                it.startsWith("[") -> false
                else -> null
            }
        }
        return State(
            blurSupported = v("BLURPROP") == "1",
            blur = v("BLUROFF") != "1",
            amoledShade = amoled,
            accent = accentOf(v("THEME")),
        )
    }

    private fun field(json: String, key: String) =
        Regex("\"" + Regex.escape(key) + "\"\\s*:\\s*\"([^\"]*)\"").find(json)?.groupValues?.get(1)

    /** Which preset [json] is, or null for a colour chosen elsewhere. */
    fun accentOf(json: String): Accent? {
        if (json.isBlank() || json == "null") return Accent.WALLPAPER
        val source = field(json, "android.theme.customization.color_source")
        val seed = field(json, "android.theme.customization.system_palette")?.lowercase()?.removePrefix("#")
        val style = field(json, "android.theme.customization.theme_style") ?: "TONAL_SPOT"
        if (source != "preset" || seed == null) return if (seed == null) Accent.WALLPAPER else null
        return Accent.entries.firstOrNull { it.seed != null && it.seed == seed.takeLast(6) && it.style == style }
    }

    fun themeJson(a: Accent, now: Long): String = buildString {
        append("{")
        if (a.seed == null) {
            append("\"android.theme.customization.color_source\":\"home_wallpaper\",")
        } else {
            append("\"android.theme.customization.color_source\":\"preset\",")
            append("\"android.theme.customization.system_palette\":\"${a.seed}\",")
            append("\"android.theme.customization.accent_color\":\"${a.seed}\",")
        }
        append("\"android.theme.customization.theme_style\":\"${a.style}\",")
        append("\"_applied_timestamp\":$now}")
    }

    private fun check(r: dev.aether.kernelmanager.root.ShellResult) =
        if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }

    fun setBlur(shell: RootShell, on: Boolean): String? =
        check(shell.run("settings put global disable_window_blurs ${if (on) 0 else 1}"))

    fun setAmoledShade(shell: RootShell, on: Boolean): String? =
        check(shell.run("cmd overlay ${if (on) "enable" else "disable"} --user 0 $AMOLED_PKG"))

    fun setAccent(shell: RootShell, a: Accent): String? =
        check(shell.run("settings put secure $THEME ${RootShell.quote(themeJson(a, System.currentTimeMillis()))}"))
}
