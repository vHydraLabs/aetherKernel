package dev.aether.kernelmanager.udfps

import dev.aether.kernelmanager.root.RootShell

/**
 * aetherOS' fingerprint icon styles: non-static overlays of SystemUI that
 * aetheros/udfps/gen_udfps.py builds into /product/overlay. One at most is on
 * (they share an overlay category); none on shows LineageOS' icon.
 */
object FingerprintStyles {
    data class Style(val pkg: String?, val label: String)

    const val CATEGORY = "dev.aetheros.overlay.category.udfps"
    private const val PREFIX = "dev.aetheros.overlay.udfps."

    val ALL = listOf(
        Style(null, "LineageOS"),
        Style(PREFIX + "swirl", "Remolino"),
        Style(PREFIX + "bubble", "Burbuja"),
        Style(PREFIX + "stardust", "Polvo de estrellas"),
        Style(PREFIX + "halo", "Halo"),
    )

    sealed interface State {
        data class Ready(val current: Style) : State
        data object NoRoot : State
        data object NotInstalled : State
    }

    /** Reads `cmd overlay list` for SystemUI: "[x] pkg" is on, "[ ] pkg" off. */
    fun read(shell: RootShell): State {
        val r = shell.run("cmd overlay list --user 0 com.android.systemui")
        if (r.exitCode == -1) return State.NoRoot
        if (!r.ok) return State.NotInstalled
        val lines = r.output.lines().map { it.trim() }
        val ours = ALL.mapNotNull { s -> s.pkg?.let { p -> s to lines.firstOrNull { it.endsWith(" $p") } } }
        if (ours.any { it.second == null }) return State.NotInstalled
        val on = ours.firstOrNull { it.second!!.startsWith("[x]") }?.first
        return State.Ready(on ?: ALL.first())
    }

    /**
     * Turns [style] on (and the others off), then restarts SystemUI, which
     * reads the icon only when it starts. Returns an error text or null.
     */
    fun apply(shell: RootShell, style: Style): String? {
        val pkgs = ALL.mapNotNull { it.pkg }
        require(style.pkg == null || style.pkg in pkgs)
        val cmd = if (style.pkg != null) {
            "cmd overlay enable-exclusive --user 0 --category ${RootShell.quote(style.pkg)}"
        } else {
            pkgs.joinToString(" && ") { "cmd overlay disable --user 0 ${RootShell.quote(it)}" }
        }
        val r = shell.run(cmd)
        if (!r.ok) return r.output.ifBlank { "cmd overlay failed (${r.exitCode})" }
        shell.run("killall com.android.systemui || pkill -f '^com.android.systemui$'")
        return null
    }
}
