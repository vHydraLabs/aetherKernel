package dev.aether.settings

import dev.aether.settings.look.Look
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LookTest {
    @Test fun parseAll() {
        val s = Look.parse("BLURPROP=1\nBLUROFF=null\nAMOLED=[x]dev.aetheros.overlay.amoledShade\nTHEME=null\n")
        assertTrue(s.blurSupported); assertTrue(s.blur); assertEquals(true, s.amoledShade)
        assertEquals(Look.Accent.WALLPAPER, s.accent)
    }
    @Test fun blurOffAndOverlayOff() {
        val s = Look.parse("BLURPROP=1\nBLUROFF=1\nAMOLED=[]dev.aetheros.overlay.amoledShade\nTHEME=\n")
        assertFalse(s.blur); assertEquals(false, s.amoledShade)
    }
    @Test fun noOverlayNoBlur() {
        val s = Look.parse("BLURPROP=\nBLUROFF=0\nAMOLED=\nTHEME=null\n")
        assertFalse(s.blurSupported); assertNull(s.amoledShade)
    }
    @Test fun presetsRoundTrip() {
        for (a in Look.Accent.entries) assertEquals(a, Look.accentOf(Look.themeJson(a, 1L)))
    }
    @Test fun otherColourIsNull() {
        assertNull(Look.accentOf("{\"android.theme.customization.color_source\":\"preset\",\"android.theme.customization.system_palette\":\"FF00FF\"}"))
        assertEquals(Look.Accent.RIO_BLUE, Look.accentOf("{\"android.theme.customization.color_source\":\"preset\",\"android.theme.customization.system_palette\":\"FF1E6FD9\",\"android.theme.customization.theme_style\":\"TONAL_SPOT\"}"))
    }
    @Test fun wallpaperJson() {
        val j = Look.themeJson(Look.Accent.WALLPAPER, 5L)
        assertTrue(j.contains("home_wallpaper")); assertFalse(j.contains("system_palette"))
    }
}
