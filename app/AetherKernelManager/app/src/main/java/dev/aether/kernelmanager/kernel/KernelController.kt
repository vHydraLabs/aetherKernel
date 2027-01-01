package dev.aether.kernelmanager.kernel

import android.os.Build

/** Applies validated writes, reading each back so the UI reports what the kernel really did. */
class KernelController(
    private val access: NodeAccess,
    private val probe: KernelProbe,
    private val store: SettingsStore,
) {
    /** Writes are allowed only on the device the kernel and app were made for. */
    val deviceSupported: Boolean get() = isSupportedModel(Build.MODEL)

    fun snapshot(): KernelSnapshot = probe.snapshot().also { store.recordDefaultsIfFresh(it) }

    fun apply(requests: List<WriteRequest>): List<WriteOutcome> {
        if (requests.isEmpty()) return emptyList()
        if (!deviceSupported) return requests.map { WriteOutcome.Rejected(it, "writes are disabled: this device is ${Build.MODEL}, not SM-G780G") }
        if (!access.canWrite) return requests.map { WriteOutcome.Rejected(it, "root access is required") }

        val s = probe.snapshot()
        store.recordDefaultsIfFresh(s)
        // Validate the whole plan first: a half-applied plan is worse than none.
        requests.forEach { r -> Validator.check(r, s)?.let { reason -> return requests.map { q -> if (q == r) WriteOutcome.Rejected(q, reason) else WriteOutcome.Rejected(q, "not applied: another setting in this change was rejected") } } }

        store.markApplied(s.bootId)
        val results = requests.map { r ->
            val err = access.write(r.path, r.value)
            if (err != null) return@map WriteOutcome.Failed(r, err)
            val back = access.read(r.path)?.let { normalise(it) }
            if (back == null || back == r.value) WriteOutcome.Applied(r) else WriteOutcome.Adjusted(r, back)
        }
        // Temporary steps (min dropped to floor before raising max) are not reported.
        return results.filterNot { it.request.label.endsWith("(temporary)") && it is WriteOutcome.Applied }
    }

    /** [remember] = false: a per-app or game mode switch, which does not change the profile chosen in the app. */
    fun applyProfile(profile: Profile, remember: Boolean = true): List<WriteOutcome> {
        val s = probe.snapshot()
        store.recordDefaultsIfFresh(s)
        val plan = Planner.plan(profile, s, store.defaults, store.custom)
        if (plan.isEmpty()) return emptyList()
        return apply(plan).also { out ->
            if (remember && out.none { it is WriteOutcome.Rejected || it is WriteOutcome.Failed }) store.activeProfile = profile
        }
    }

    fun restoreDefaults(): List<WriteOutcome> {
        val s = probe.snapshot()
        val out = apply(Planner.restore(s, store.defaults))
        if (out.none { it is WriteOutcome.Rejected || it is WriteOutcome.Failed }) store.activeProfile = Profile.BALANCED
        return out
    }

    fun saveCurrentAsCustom() { store.custom = Planner.currentValues(probe.snapshot()) }

    companion object {
        fun isSupportedModel(model: String?) = model == "SM-G780G"

        /** I/O scheduler reads back as "a [b] c"; compare only the active one. */
        fun normalise(v: String): String = Regex("\\[([^\\]]+)]").find(v)?.groupValues?.get(1) ?: v.trim()
    }
}
