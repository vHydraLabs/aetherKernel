package dev.aether.kernelmanager.kernel

import android.content.Context
import org.json.JSONObject

/**
 * Persists the stock values (recorded before the app first writes in a
 * boot), the custom profile and the opt-in apply-at-boot choice.
 */
class SettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aether", Context.MODE_PRIVATE)

    var defaults: Map<String, String>
        get() = decode(prefs.getString(KEY_DEFAULTS, null))
        private set(v) { prefs.edit().putString(KEY_DEFAULTS, encode(v)).apply() }

    val defaultsBootId: String? get() = prefs.getString(KEY_DEFAULTS_BOOT, null)

    var custom: Map<String, String>
        get() = decode(prefs.getString(KEY_CUSTOM, null))
        set(v) { prefs.edit().putString(KEY_CUSTOM, encode(v)).apply() }

    var activeProfile: Profile?
        get() = prefs.getString(KEY_ACTIVE, null)?.let { runCatching { Profile.valueOf(it) }.getOrNull() }
        set(v) { prefs.edit().putString(KEY_ACTIVE, v?.name).apply() }

    /** Profile to apply after boot; null = never touch the kernel at boot (default). */
    var bootProfile: Profile?
        get() = prefs.getString(KEY_BOOT_PROFILE, null)?.let { runCatching { Profile.valueOf(it) }.getOrNull() }
        set(v) { prefs.edit().putString(KEY_BOOT_PROFILE, v?.name).commit() }

    /** Set before a boot-time apply and cleared after; still set at next boot = that apply did not finish. */
    var bootApplyPending: Boolean
        get() = prefs.getBoolean(KEY_BOOT_PENDING, false)
        set(v) { prefs.edit().putBoolean(KEY_BOOT_PENDING, v).commit() }

    var bootGuardTripped: Boolean
        get() = prefs.getBoolean(KEY_BOOT_GUARD, false)
        set(v) { prefs.edit().putBoolean(KEY_BOOT_GUARD, v).apply() }

    /** Look of the app's glass bars: 0 = clear, 1 = tinted (like iOS 27's Liquid Glass slider). */
    var glassTint: Float
        get() = prefs.getFloat(KEY_GLASS, 0.4f)
        set(v) { prefs.edit().putFloat(KEY_GLASS, v.coerceIn(0f, 1f)).apply() }

    private val appliedBootId: String? get() = prefs.getString(KEY_APPLIED_BOOT, null)

    fun markApplied(bootId: String?) { prefs.edit().putString(KEY_APPLIED_BOOT, bootId).commit() }

    /**
     * Records stock values once per boot, but only while the app has not yet
     * written anything in this boot, so they are the kernel's own values.
     */
    fun recordDefaultsIfFresh(s: KernelSnapshot) {
        val boot = s.bootId ?: return
        if (boot == defaultsBootId || boot == appliedBootId) return
        val values = Planner.currentValues(s)
        if (values.isEmpty()) return
        defaults = values
        prefs.edit().putString(KEY_DEFAULTS_BOOT, boot).apply()
    }

    private fun encode(m: Map<String, String>) = JSONObject(m as Map<*, *>).toString()
    private fun decode(s: String?): Map<String, String> {
        if (s.isNullOrEmpty()) return emptyMap()
        return runCatching {
            val o = JSONObject(s)
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())
    }

    private companion object {
        const val KEY_DEFAULTS = "defaults"
        const val KEY_DEFAULTS_BOOT = "defaults_boot_id"
        const val KEY_CUSTOM = "custom"
        const val KEY_ACTIVE = "active_profile"
        const val KEY_BOOT_PROFILE = "boot_profile"
        const val KEY_BOOT_PENDING = "boot_apply_pending"
        const val KEY_BOOT_GUARD = "boot_guard_tripped"
        const val KEY_APPLIED_BOOT = "applied_boot_id"
        const val KEY_GLASS = "glass_tint"
    }
}
