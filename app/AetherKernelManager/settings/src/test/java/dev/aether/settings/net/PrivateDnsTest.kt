package dev.aether.settings.net

import dev.aether.settings.net.PrivateDns.Choice
import org.junit.Assert.assertEquals
import org.junit.Test

class PrivateDnsTest {
    @Test fun neverSetIsAutomatic() = assertEquals(PrivateDns.State.Ready(Choice.AUTO, null), PrivateDns.parse("null", "null"))

    @Test fun off() = assertEquals(PrivateDns.State.Ready(Choice.OFF, null), PrivateDns.parse("off", "dns.quad9.net"))

    @Test fun adguard() =
        assertEquals(PrivateDns.State.Ready(Choice.ADGUARD, null), PrivateDns.parse("hostname", "dns.adguard-dns.com"))

    @Test fun otherHost() =
        assertEquals(PrivateDns.State.Ready(null, "one.one.one.one"), PrivateDns.parse("hostname", "one.one.one.one"))

    @Test fun commands() {
        assertEquals("settings put global private_dns_mode off", PrivateDns.command(Choice.OFF))
        assertEquals("settings put global private_dns_mode opportunistic", PrivateDns.command(Choice.AUTO))
        assertEquals(
            "settings put global private_dns_specifier dns.quad9.net && settings put global private_dns_mode hostname",
            PrivateDns.command(Choice.QUAD9),
        )
    }
}
