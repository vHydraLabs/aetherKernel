package dev.aether.settings.hidden

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.telecom.TelecomManager
import dev.aether.kernelmanager.root.RootShell
import java.security.MessageDigest

/**
 * Hidden apps. An app is hidden with the system's own hidden state (`pm hide`,
 * as root): its icon is gone from every launcher and it does not run, its data
 * is kept. The list of hidden apps is /data/adb/aetheros/hidden-apps.list
 * (root only), which a Magisk service.d script re-applies at each boot.
 *
 * The list is opened from the Phone app: *<code># and call
 * (CodeRedirectionService, which cancels that call); only a hash of the code is stored.
 * "Open" unhides the app and starts it; a root watcher hides it again as soon
 * as the screen turns off.
 */
object HiddenApps {
    private const val PREFS = "hidden_apps"
    private const val KEY_HASH = "code_sha256"
    const val LIST = "/data/adb/aetheros/hidden-apps.list"
    const val BOOT_SCRIPT = "/data/adb/service.d/aetheros-hidden-apps.sh"
    val CODE = Regex("[0-9]{4,10}")
    private val DIALED = Regex("""\*([0-9]{4,10})#""")
    const val ROLE = "android.app.role.CALL_REDIRECTION"

    /** The code in a dialled *<code>#, or null for anything else. */
    fun dialedCode(number: String?): String? = number?.let { DIALED.matchEntire(it.trim()) }?.groupValues?.get(1)

    /** Holds (or gives up) the call redirection role, which lets CodeRedirectionService see *<code>#. */
    fun setRole(c: Context, shell: RootShell, hold: Boolean): String? {
        val r = shell.run("cmd role ${if (hold) "add-role-holder" else "remove-role-holder"} --user 0 $ROLE ${c.packageName}")
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    /** Opens the hidden apps list (from a service: as root, so no background start limit applies). */
    fun openList(shell: RootShell): String? {
        val r = shell.run("am start -n dev.aether.settings/.hidden.HiddenAppsActivity -f 0x34000000 --ez ${HiddenAppsActivity.EXTRA_UNLOCKED} true")
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    /** Codes Android or the phone already use: keep away from them. */
    private val TAKEN = setOf("4636", "225", "426", "8255", "232339", "0000", "1234")

    fun sha(code: String): String =
        MessageDigest.getInstance("SHA-256").digest(("aetheros-hidden:$code").toByteArray())
            .joinToString("") { "%02x".format(it) }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    fun enabled(c: Context) = prefs(c).getString(KEY_HASH, null) != null
    fun matches(c: Context, code: String) = prefs(c).getString(KEY_HASH, null)?.let { it == sha(code) } ?: false

    /** null when the code is fine, else why not. */
    fun checkCode(code: String): String? = when {
        !CODE.matches(code) -> "Usá de 4 a 10 números."
        code in TAKEN -> "Ese código ya lo usa el sistema o es muy fácil de adivinar."
        else -> null
    }

    fun setCode(c: Context, shell: RootShell, code: String): String? {
        checkCode(code)?.let { return it }
        val script = """#!/system/bin/sh
# aetherOS: hides again, at boot, the apps hidden in Aether Kernel Manager.
until [ "${'$'}(getprop sys.boot_completed)" = 1 ]; do sleep 2; done
[ -f $LIST ] && while read -r p; do [ -n "${'$'}p" ] && pm hide "${'$'}p"; done < $LIST
exit 0
"""
        val b64 = android.util.Base64.encodeToString(script.toByteArray(), android.util.Base64.NO_WRAP)
        val r = shell.run(
            "[ -d /data/adb ] || { echo 'no /data/adb: Magisk or KernelSU needed'; exit 1; }; " +
                "mkdir -p /data/adb/aetheros /data/adb/service.d && touch $LIST && chmod 600 $LIST && " +
                "echo $b64 | base64 -d > $BOOT_SCRIPT.tmp && chmod 755 $BOOT_SCRIPT.tmp && mv -f $BOOT_SCRIPT.tmp $BOOT_SCRIPT"
        )
        if (r.exitCode != 0) return r.output.ifBlank { "error ${r.exitCode}" }
        setRole(c, shell, true)?.let { return "no se pudo activar el código en Teléfono: $it" }
        prefs(c).edit().putString(KEY_HASH, sha(code)).apply()
        return null
    }

    /** Turns the feature off: every hidden app is shown again. */
    fun disable(c: Context, shell: RootShell): String? {
        for (p in hidden(shell)) shell.run("pm unhide ${RootShell.quote(p)}")
        val r = shell.run("rm -f $LIST $BOOT_SCRIPT")
        if (r.exitCode != 0) return r.output.ifBlank { "error ${r.exitCode}" }
        setRole(c, shell, false)
        prefs(c).edit().remove(KEY_HASH).apply()
        return null
    }

    fun hidden(shell: RootShell): List<String> {
        val r = shell.run("cat $LIST 2>/dev/null")
        if (r.exitCode == -1) return emptyList()
        return r.output.lines().map { it.trim() }.filter { PKG.matches(it) }.distinct()
    }

    private val PKG = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+")

    private fun writeList(shell: RootShell, pkgs: List<String>): Boolean {
        val body = pkgs.distinct().joinToString("\n")
        val b64 = android.util.Base64.encodeToString((body + "\n").toByteArray(), android.util.Base64.NO_WRAP)
        return shell.run("echo $b64 | base64 -d > $LIST.tmp && chmod 600 $LIST.tmp && mv -f $LIST.tmp $LIST").exitCode == 0
    }

    fun hide(shell: RootShell, pkg: String): String? {
        if (!PKG.matches(pkg)) return "nombre de app inválido"
        if (!writeList(shell, hidden(shell) + pkg)) return "no se pudo guardar la lista"
        val r = shell.run("pm hide ${RootShell.quote(pkg)}")
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    fun show(shell: RootShell, pkg: String): String? {
        if (!writeList(shell, hidden(shell) - pkg)) return "no se pudo guardar la lista"
        val r = shell.run("pm unhide ${RootShell.quote(pkg)}")
        return if (r.exitCode == 0) null else r.output.ifBlank { "error ${r.exitCode}" }
    }

    /** Unhides [pkg], starts it, and hides it again when the screen turns off. */
    fun open(c: Context, shell: RootShell, pkg: String): String? {
        val q = RootShell.quote(pkg)
        val r = shell.run("pm unhide $q")
        if (r.exitCode != 0) return r.output.ifBlank { "error ${r.exitCode}" }
        val watcher = "while [ \"\$(dumpsys power | sed -n 's/^  mWakefulness=//p')\" = Awake ]; do sleep 3; done; " +
            "grep -qx $q $LIST && pm hide $q"
        shell.run("setsid sh -c ${RootShell.quote(watcher)} </dev/null >/dev/null 2>&1 &")
        val launch = c.packageManager.getLaunchIntentForPackage(pkg)
            ?: return "la app no tiene pantalla de inicio"
        c.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return null
    }

    data class App(val pkg: String, val label: String)

    /** Apps that may be hidden: those with an icon, but not the phone, the launcher, Settings or this app. */
    fun candidates(c: Context, hidden: Collection<String>): List<App> {
        val pm = c.packageManager
        val keep = buildSet {
            add(c.packageName)
            add("com.android.settings")
            c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage?.let { add(it) }
            pm.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
                ?.activityInfo?.packageName?.let { add(it) }
        }
        val launchable = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }
        return (launchable + hidden).distinct().filter { it !in keep }.mapNotNull { pkg ->
            val info: ApplicationInfo = runCatching {
                pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            }.getOrNull() ?: return@mapNotNull null
            App(pkg, info.loadLabel(pm).toString())
        }.sortedBy { it.label.lowercase() }
    }

}
