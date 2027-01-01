package dev.aether.kernelmanager

import dev.aether.kernelmanager.auto.Actions
import dev.aether.kernelmanager.auto.Fps
import dev.aether.kernelmanager.stats.Stats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLogicTest {
    @Test fun layersOfPackage() {
        val list = """
            RequestedLayerState{com.android.systemui/Status bar#12 parentId=3}
            RequestedLayerState{com.game.x/com.game.x.Main#201 parentId=7 z=1}
            RequestedLayerState{SurfaceView[com.game.x/com.game.x.Main](BLAST)#205 parentId=201}
            RequestedLayerState{Bounds for - com.game.x/com.game.x.Main#203 parentId=201}
            RequestedLayerState{com.other/com.other.A#300}
        """.trimIndent()
        assertEquals(listOf("SurfaceView[com.game.x/com.game.x.Main](BLAST)#205", "com.game.x/com.game.x.Main#201"),
            Fps.layersOf(list, "com.game.x"))
    }

    @Test fun framesAndRate() {
        val dump = "16666666\n100\t1000\t90\n200\t2000\t190\n300\t9223372036854775807\t290\n\n"
        val t = Fps.presentTimes(dump)
        assertEquals(listOf(1000L, 2000L), t)
        assertEquals(1 to 2000L, Fps.newFrames(t, 1500))
        assertEquals(60, Fps.rate(60, 1_000_000_000L))
        assertEquals(0, Fps.rate(5, 0))
    }

    @Test fun refreshScripts() {
        assertEquals("settings put system peak_refresh_rate 60.0; settings put system min_refresh_rate 60.0", Actions.refreshScript(60, emptyMap()))
        val back = Actions.refreshScript(null, mapOf("peak_refresh_rate" to "120.0", "min_refresh_rate" to "null"))
        assertEquals("settings put system peak_refresh_rate '120.0'; settings delete system min_refresh_rate", back)
    }

    @Test fun gameOffRestores() {
        val s = Actions.gameOffScript(mapOf("zen_mode" to "0", "heads_up_notifications_enabled" to "1", "peak_refresh_rate" to "null"))
        assertTrue(s.startsWith("cmd notification set_dnd off"))
        assertTrue(s.contains("settings delete system peak_refresh_rate"))
        assertTrue(Actions.gameOffScript(mapOf("zen_mode" to "3")).startsWith("cmd notification set_dnd alarms"))
    }

    @Test fun parseValues() {
        assertEquals(mapOf("zen_mode" to "0", "peak_refresh_rate" to "null"),
            Actions.parseValues("zen_mode=0\npeak_refresh_rate=\nother=1", listOf("zen_mode", "peak_refresh_rate")))
    }

    @Test fun accessibilityState() {
        assertTrue(Actions.accessibilityOn("a/b:" + Actions.SERVICE))
        assertFalse(Actions.accessibilityOn("null"))
        assertFalse(Actions.accessibilityOn(null))
    }

    @Test fun batteryHealth() {
        assertEquals(Stats.BatteryHealth(91, null), Stats.parseBattery("ASOC=91\nCYCLE=-1\n"))
        assertEquals(Stats.BatteryHealth(null, 312), Stats.parseBattery("ASOC=\nCYCLE=312\n"))
    }

    @Test fun wakeLocks() {
        val d = """
            Wake Locks: size=2
              PARTIAL_WAKE_LOCK              'AudioMix' ACQ=-27s11ms (uid=1041 ws=WorkSource{10123})
              PARTIAL_WAKE_LOCK              '*job*/com.x/.Sync' ACQ=-1s (uid=10200 pid=4000)

            Suspend Blockers: size=4
        """.trimIndent()
        val w = Stats.parseWakeLocks(d)
        assertEquals(2, w.size)
        assertEquals(10123, w[0].uid); assertEquals("AudioMix", w[0].tag)
        assertEquals(10200, w[1].uid)
        assertNull(Stats.parseWakeLocks("nothing").firstOrNull())
    }
}
