package dev.aether.kernelmanager.auto

import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.kernel.WriteOutcome

/**
 * Game mode: Do not disturb (priority only), no heads-up pop-ups, refresh rate
 * allowed up to 120 Hz, and the Gaming kernel profile (which, like every
 * profile, never touches thermal limits). Off puts back what was there before.
 */
object GameMode {
    /** null on success, else why not. */
    fun set(app: AetherApp, on: Boolean): String? {
        val st = app.auto
        if (on == st.gameMode) return null
        val sh = app.shell
        return if (on) {
            val keys = listOf(Actions.PEAK, Actions.ZEN, Actions.HEADS_UP)
            val r = sh.run(Actions.readScript(listOf(Actions.PEAK), listOf(Actions.ZEN, Actions.HEADS_UP)))
            if (r.exitCode != 0) return r.output.ifBlank { "root access is required" }
            st.gameSaved = Actions.parseValues(r.output, keys)
            val w = sh.run(Actions.gameOnScript())
            if (w.exitCode != 0) return w.output.ifBlank { "error ${w.exitCode}" }
            st.gameMode = true
            app.controller.applyProfile(Profile.GAMING, remember = false)
                .firstOrNull { it is WriteOutcome.Rejected || it is WriteOutcome.Failed }
                ?.let { "game mode is on, but the Gaming profile was not applied: $it" }
        } else {
            val w = sh.run(Actions.gameOffScript(st.gameSaved))
            st.gameMode = false
            st.gameSaved = emptyMap()
            (app.store.activeProfile ?: Profile.BALANCED).let { app.controller.applyProfile(it, remember = false) }
            if (w.exitCode != 0) w.output.ifBlank { "error ${w.exitCode}" } else null
        }
    }
}
