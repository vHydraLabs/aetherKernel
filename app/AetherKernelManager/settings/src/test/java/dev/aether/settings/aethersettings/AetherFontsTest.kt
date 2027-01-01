package dev.aether.settings.aethersettings

import dev.aether.settings.aethersettings.AetherFonts.Face
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AetherFontsTest {
    private fun mounts(system: Face, clock: Face): List<String> =
        AetherFonts.script(system, clock).lines().filter { it.startsWith("m ") }

    @Test fun systemAndClock() {
        assertEquals(
            listOf("m Fraunces.ttf InterVariable.ttf", "m Fraunces-Italic.ttf InterVariable-Italic.ttf",
                "m Newsreader.ttf AetherClock.ttf"),
            mounts(Face.FRAUNCES, Face.NEWSREADER),
        )
    }

    @Test fun clockOnly() {
        assertEquals(listOf("m Fraunces.ttf AetherClock.ttf"), mounts(Face.INTER, Face.FRAUNCES))
    }

    @Test fun markerAndShebang() {
        val s = AetherFonts.script(Face.NEWSREADER, Face.INTER)
        assertTrue(s.startsWith("#!/system/bin/sh\n# aetheros-fonts system=newsreader clock=inter\n"))
        assertFalse(s.contains("AetherClock.ttf\n"))
    }

    @Test fun manropeSystemDotoClock() {
        assertEquals(
            listOf("m Manrope.ttf InterVariable.ttf", "m Manrope.ttf InterVariable-Italic.ttf", "m Doto.ttf AetherClock.ttf"),
            mounts(Face.MANROPE, Face.DOTO),
        )
    }

    @Test(expected = IllegalArgumentException::class) fun dotoIsNotASystemFont() { AetherFonts.script(Face.DOTO, Face.INTER) }

    @Test(expected = IllegalArgumentException::class) fun manropeIsNotAClockFont() { AetherFonts.script(Face.INTER, Face.MANROPE) }

    @Test fun clockCommandSetsTheSettingAndRestartsSystemUI() {
        val c = AetherFonts.clockCommand(Face.OUTFIT)
        assertTrue(c.startsWith("settings put secure aetheros_clock_font Outfit.ttf && "))
        assertTrue(c.contains("pidof com.android.systemui"))
    }

    @Test fun interClockDeletesTheSetting() {
        assertTrue(AetherFonts.clockCommand(Face.INTER).startsWith("settings delete secure aetheros_clock_font && "))
    }

    @Test fun newClockFacesMountOverTheClockFile() {
        assertEquals(listOf("m SpaceGrotesk.ttf AetherClock.ttf"), mounts(Face.INTER, Face.SPACE_GROTESK))
    }

    /** The values the SystemUI class accepts: [A-Za-z0-9_-]{1,64}.ttf. */
    @Test fun clockFileNamesPassSystemUIsCheck() {
        AetherFonts.CLOCK_FACES.mapNotNull { it.regular }.forEach {
            assertTrue(it, Regex("[A-Za-z0-9_-]{1,64}\\.ttf").matches(it))
        }
    }

    @Test(expected = IllegalArgumentException::class) fun manropeHasNoClockCommand() { AetherFonts.clockCommand(Face.MANROPE) }

    /** A sample for a shell run (build/aether-fonts-sample.sh), outside the JVM. */
    @Test fun writeSample() {
        File("build").mkdirs()
        File("build/aether-fonts-sample.sh").writeText(AetherFonts.script(Face.FRAUNCES, Face.NEWSREADER))
    }
}
