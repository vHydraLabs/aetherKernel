package dev.aether.settings.battery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ChargeLimitTest {
    @Test fun noNode() = assertEquals(ChargeLimit.State.NotSupported, ChargeLimit.parse(""))

    @Test fun noLimit() = assertEquals(ChargeLimit.State.Ready(0, 0), ChargeLimit.parse("NODE=0\n"))

    @Test fun hundredIsNoLimit() = assertEquals(ChargeLimit.State.Ready(0, 0), ChargeLimit.parse("NODE=100\n"))

    @Test fun limitAndScript() = assertEquals(
        ChargeLimit.State.Ready(80, 80),
        ChargeLimit.parse("NODE=80\n" + ChargeLimit.script(80)),
    )

    @Test fun scriptWritesTheLimit() {
        val s = ChargeLimit.script(85)
        assertTrue(s.startsWith("#!/system/bin/sh\n# aetheros-charge-limit 85\n"))
        assertTrue(s.contains("\necho 85 > \$n\n"))
    }

    @Test(expected = IllegalArgumentException::class) fun noScriptForNoLimit() { ChargeLimit.script(0) }

    /** A sample for a shell run (build/aether-charge-sample.sh), outside the JVM. */
    @Test fun writeSample() {
        File("build").mkdirs()
        File("build/aether-charge-sample.sh").writeText(ChargeLimit.script(80))
    }
}
