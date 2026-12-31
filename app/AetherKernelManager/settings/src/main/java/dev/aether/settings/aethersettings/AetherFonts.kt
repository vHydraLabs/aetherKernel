package dev.aether.settings.aethersettings

import android.util.Base64
import dev.aether.kernelmanager.root.RootShell

/**
 * System and lock screen clock font on aetherOS.
 *
 * aetherOS' fonts_customization.xml points every LineageOS family and
 * sans-serif at /product/fonts/InterVariable(-Italic).ttf, and the two clock
 * families (google-sans-clock, google-sans-flex-clock; SystemUI's lock screen
 * and AOD clock asks for the latter by name) at AetherClock.ttf, a copy of
 * Inter. Android reads those files once, at boot. So a choice here is a root
 * boot script (post-fs-data.d, run by Magisk or KernelSU before zygote starts)
 * that bind-mounts another face, also in /product/fonts, over them;
 * it takes effect at the next reboot. Choosing Inter for both removes the script.
 * Manrope is for the system font only, Doto (dot matrix) for the clock only.
 */
object AetherFonts {
    enum class Face(val key: String, val label: String, val regular: String?, val italic: String?) {
        INTER("inter", "Inter", null, null),
        FRAUNCES("fraunces", "Fraunces", "Fraunces.ttf", "Fraunces-Italic.ttf"),
        NEWSREADER("newsreader", "Newsreader", "Newsreader.ttf", "Newsreader-Italic.ttf"),
        /** System only. No italic: italic text is shown upright. */
        MANROPE("manrope", "Manrope", "Manrope.ttf", "Manrope.ttf"),
        /** Clock only: dot matrix, its weight axis animated by the clock like Inter's. */
        DOTO("doto", "Doto", "Doto.ttf", null),
    }

    val SYSTEM_FACES = listOf(Face.INTER, Face.FRAUNCES, Face.NEWSREADER, Face.MANROPE)
    val CLOCK_FACES = listOf(Face.INTER, Face.FRAUNCES, Face.NEWSREADER, Face.DOTO)

    const val FONTS = "/product/fonts"
    const val SCRIPT = "/data/adb/post-fs-data.d/aetheros-fonts.sh"
    private const val CLOCK = "AetherClock.ttf"
    private const val MARK = "# aetheros-fonts"

    sealed interface State {
        data object NoRoot : State
        data object NotAetherOS : State
        data class Ready(val system: Face, val clock: Face) : State
    }

    fun read(shell: RootShell): State {
        val files = Face.entries.mapNotNull { it.regular }.distinct().joinToString(" ") { "$FONTS/$it" }
        val r = shell.run("ls $FONTS/$CLOCK $files >/dev/null && echo AETHER; cat $SCRIPT 2>/dev/null")
        if (r.exitCode == -1) return State.NoRoot
        if (!r.output.lineSequence().any { it.trim() == "AETHER" }) return State.NotAetherOS
        val line = r.output.lineSequence().firstOrNull { it.startsWith(MARK) } ?: return State.Ready(Face.INTER, Face.INTER)
        val kv = line.removePrefix(MARK).trim().split(' ').mapNotNull {
            it.split('=').takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] }
        }.toMap()
        fun face(k: String, allowed: List<Face>) = allowed.firstOrNull { it.key == kv[k] } ?: Face.INTER
        return State.Ready(face("system", SYSTEM_FACES), face("clock", CLOCK_FACES))
    }

    fun script(system: Face, clock: Face): String = buildString {
        require(system in SYSTEM_FACES && clock in CLOCK_FACES)
        append("#!/system/bin/sh\n")
        append("$MARK system=${system.key} clock=${clock.key}\n")
        append("# aetherOS fonts, written by aetherSettings.\n")
        append("# To go back to Inter, delete this file (from TWRP too: /data/adb/post-fs-data.d/).\n")
        append("F=$FONTS\n")
        append("m() { [ -f \"\$F/\$1\" ] && [ -f \"\$F/\$2\" ] && mount -o bind \"\$F/\$1\" \"\$F/\$2\"; }\n")
        if (system != Face.INTER) {
            append("m ${system.regular} InterVariable.ttf\n")
            append("m ${system.italic} InterVariable-Italic.ttf\n")
        }
        if (clock != Face.INTER) append("m ${clock.regular} $CLOCK\n")
        append("exit 0\n")
    }

    /** Writes (or removes) the boot script. null on success, else the error. */
    fun apply(shell: RootShell, system: Face, clock: Face): String? {
        val cmd = if (system == Face.INTER && clock == Face.INTER) {
            "rm -f $SCRIPT"
        } else {
            val b64 = Base64.encodeToString(script(system, clock).toByteArray(), Base64.NO_WRAP)
            "[ -d /data/adb ] || { echo 'no /data/adb: Magisk or KernelSU needed'; exit 1; }; " +
                "mkdir -p /data/adb/post-fs-data.d && echo $b64 | base64 -d > $SCRIPT.tmp && " +
                "chmod 755 $SCRIPT.tmp && mv -f $SCRIPT.tmp $SCRIPT"
        }
        val r = shell.run(cmd)
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    fun reboot(shell: RootShell) { shell.run("svc power reboot || reboot") }
}
