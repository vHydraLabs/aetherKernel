package dev.aether.kernelmanager.aethersettings

import dev.aether.kernelmanager.aethersettings.AetherFonts.Face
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

    /** A sample for a shell run (build/aether-fonts-sample.sh), outside the JVM. */
    @Test fun writeSample() {
        File("build").mkdirs()
        File("build/aether-fonts-sample.sh").writeText(AetherFonts.script(Face.FRAUNCES, Face.NEWSREADER))
    }
}
