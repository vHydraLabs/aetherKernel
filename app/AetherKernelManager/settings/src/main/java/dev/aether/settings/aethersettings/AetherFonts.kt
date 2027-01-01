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
 * Manrope is for the system font only; Doto (dot matrix), Outfit and Space
 * Grotesk for the clock only.
 *
 * The clock also changes at once: aetherOS' SystemUI (the aetheros-systemui
 * Magisk module) takes its font from Settings.Secure "aetheros_clock_font" (a file
 * name in /product/fonts) when it starts, so a new clock font is written there
 * and SystemUI is restarted. The boot script keeps the same choice for when the
 * module is off.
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
        /** Clock only: geometric, rounded. */
        OUTFIT("outfit", "Outfit", "Outfit.ttf", null),
        /** Clock only: grotesque, a little technical. Weights 300-700. */
        SPACE_GROTESK("spacegrotesk", "Space Grotesk", "SpaceGrotesk.ttf", null),
    }

    val SYSTEM_FACES = listOf(Face.INTER, Face.FRAUNCES, Face.NEWSREADER, Face.MANROPE)
    val CLOCK_FACES = listOf(Face.INTER, Face.OUTFIT, Face.SPACE_GROTESK, Face.FRAUNCES, Face.NEWSREADER, Face.DOTO)

    /** Settings.Secure key read by aetherOS' SystemUI (aetheros/systemui/smali/.../ClockFont.smali). */
    const val CLOCK_SETTING = "aetheros_clock_font"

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
        val r = shell.run("ls $FONTS/$CLOCK $files >/dev/null && echo AETHER; " +
            "echo \"clock-setting=$(settings get secure $CLOCK_SETTING)\"; cat $SCRIPT 2>/dev/null")
        if (r.exitCode == -1) return State.NoRoot
        if (!r.output.lineSequence().any { it.trim() == "AETHER" }) return State.NotAetherOS
        val setting = r.output.lineSequence().firstOrNull { it.startsWith("clock-setting=") }
            ?.removePrefix("clock-setting=")?.trim()
        val fromSetting = CLOCK_FACES.firstOrNull { it.regular != null && it.regular == setting }
        val line = r.output.lineSequence().firstOrNull { it.startsWith(MARK) }
            ?: return State.Ready(Face.INTER, fromSetting ?: Face.INTER)
        val kv = line.removePrefix(MARK).trim().split(' ').mapNotNull {
            it.split('=').takeIf { p -> p.size == 2 }?.let { p -> p[0] to p[1] }
        }.toMap()
        fun face(k: String, allowed: List<Face>) = allowed.firstOrNull { it.key == kv[k] } ?: Face.INTER
        return State.Ready(face("system", SYSTEM_FACES), fromSetting ?: face("clock", CLOCK_FACES))
    }

    /** The shell command that sets the clock font at once: the setting, then SystemUI restarted. */
    fun clockCommand(clock: Face): String {
        require(clock in CLOCK_FACES)
        val set = clock.regular?.let { "settings put secure $CLOCK_SETTING $it" } ?: "settings delete secure $CLOCK_SETTING"
        // SystemUI is a persistent app: Android starts it again at once.
        return "$set && { p=$(pidof com.android.systemui); [ -z \"\$p\" ] || kill \$p; }"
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

    /**
     * Saves both choices (the boot script) and, if the clock changed, applies it
     * now. null on success, else the error.
     */
    fun applyAll(shell: RootShell, system: Face, clock: Face, clockBefore: Face): String? {
        apply(shell, system, clock)?.let { return it }
        if (clock == clockBefore) return null
        val r = shell.run(clockCommand(clock))
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    fun reboot(shell: RootShell) { shell.run("svc power reboot || reboot") }
}
