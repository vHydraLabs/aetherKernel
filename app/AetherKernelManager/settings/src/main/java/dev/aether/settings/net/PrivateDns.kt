package dev.aether.settings.net

import dev.aether.kernelmanager.root.RootShell

/**
 * Private DNS (DNS over TLS), Android's own setting: Settings.Global
 * private_dns_mode ("off", "opportunistic" = automatic, "hostname") and
 * private_dns_specifier. Android applies a change at once and keeps it; the
 * same setting is in Settings > Network > Private DNS. Written as root
 * (WRITE_SECURE_SETTINGS is not granted to this app).
 */
object PrivateDns {
    enum class Choice(val label: String, val mode: String, val host: String?) {
        AUTO("Automático (predeterminado)", "opportunistic", null),
        OFF("Desactivado", "off", null),
        ADGUARD("AdGuard (bloquea anuncios)", "hostname", "dns.adguard-dns.com"),
        QUAD9("Quad9 (bloquea sitios maliciosos)", "hostname", "dns.quad9.net"),
    }

    sealed interface State {
        data object NoRoot : State
        /** [other]: a host set in Settings that is not one of these. */
        data class Ready(val choice: Choice?, val other: String?) : State
    }

    fun read(shell: RootShell): State {
        val r = shell.run("settings get global private_dns_mode; settings get global private_dns_specifier")
        if (r.exitCode == -1) return State.NoRoot
        val l = r.output.lines().map { it.trim() }
        return parse(l.getOrNull(0), l.getOrNull(1))
    }

    /** `settings get` prints "null" for a setting never set: Android's default is automatic. */
    fun parse(mode: String?, host: String?): State.Ready {
        val m = mode?.takeUnless { it.isEmpty() || it == "null" } ?: "opportunistic"
        val h = host?.takeUnless { it.isEmpty() || it == "null" }
        return when (m) {
            "off" -> State.Ready(Choice.OFF, null)
            "hostname" -> Choice.entries.firstOrNull { it.host != null && it.host == h }
                ?.let { State.Ready(it, null) } ?: State.Ready(null, h)
            else -> State.Ready(Choice.AUTO, null)
        }
    }

    fun command(c: Choice): String =
        if (c.host != null) "settings put global private_dns_specifier ${c.host} && settings put global private_dns_mode hostname"
        else "settings put global private_dns_mode ${c.mode}"

    /** null on success, else the error. */
    fun apply(shell: RootShell, c: Choice): String? {
        val r = shell.run(command(c))
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }
}
