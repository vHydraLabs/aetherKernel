package dev.aether.settings.hidden

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HiddenAppsCodeTest {
    @Test fun shortCode() { assertEquals("482913", HiddenApps.dialedCode("*482913#")) }
    @Test fun fourToTenDigits() {
        assertEquals("4829", HiddenApps.dialedCode("*4829#"))
        assertEquals("4829134567", HiddenApps.dialedCode("*4829134567#"))
        assertNull(HiddenApps.dialedCode("*482#"))
        assertNull(HiddenApps.dialedCode("*48291345678#"))
    }
    @Test fun otherNumbersAndCodesPass() {
        assertNull(HiddenApps.dialedCode("+5491112345678"))
        assertNull(HiddenApps.dialedCode("*#*#482913#*#*"))
        assertNull(HiddenApps.dialedCode("**482913#"))
        assertNull(HiddenApps.dialedCode("*482913"))
        assertNull(HiddenApps.dialedCode("*48a913#"))
        assertNull(HiddenApps.dialedCode(null))
    }
}
