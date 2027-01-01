package dev.aether.kernelmanager.auto

import android.content.Context
import dev.aether.kernelmanager.kernel.Profile
import org.json.JSONArray
import org.json.JSONObject

/** Refresh rate rule for an app. */
enum class Refresh(val title: String, val hz: Int?) { DEFAULT("Default", null), HZ60("60 Hz", 60), HZ120("120 Hz", 120) }

/** What the app watcher applies to one app; null fields = the normal choice. */
data class AppRule(val profile: Profile? = null, val refresh: Refresh = Refresh.DEFAULT) {
    val isEmpty get() = profile == null && refresh == Refresh.DEFAULT
}

/** One temperature sample: time (ms), hottest CPU sensor and battery, °C. */
data class TempSample(val at: Long, val cpuC: Double?, val batteryC: Double?)

/** Per-app rules, game mode and FPS meter choices, and the temperature history. */
class AutoStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aether_auto", Context.MODE_PRIVATE)

    var rules: Map<String, AppRule>
        get() = decodeRules(prefs.getString("rules", null))
        set(v) { prefs.edit().putString("rules", encodeRules(v.filterValues { !it.isEmpty })).apply() }

    fun setRule(pkg: String, rule: AppRule) { rules = rules.toMutableMap().apply { put(pkg, rule) } }

    var gameMode: Boolean
        get() = prefs.getBoolean("game_mode", false)
        set(v) { prefs.edit().putBoolean("game_mode", v).commit() }

    /** What game mode changed, to put back when it ends: setting -> old value. */
    var gameSaved: Map<String, String>
        get() = decodeMap(prefs.getString("game_saved", null))
        set(v) { prefs.edit().putString("game_saved", JSONObject(v as Map<*, *>).toString()).commit() }

    var fpsMeter: Boolean
        get() = prefs.getBoolean("fps", false)
        set(v) { prefs.edit().putBoolean("fps", v).apply() }

    /** The user's refresh rate settings before the first per-app change: setting -> value ("null" = unset). */
    var refreshSaved: Map<String, String>
        get() = decodeMap(prefs.getString("refresh_saved", null))
        set(v) { prefs.edit().putString("refresh_saved", JSONObject(v as Map<*, *>).toString()).commit() }

    var temps: List<TempSample>
        get() = decodeTemps(prefs.getString("temps", null))
        private set(v) { prefs.edit().putString("temps", encodeTemps(v)).apply() }

    fun addTemp(s: TempSample) { temps = (temps + s).takeLast(MAX_TEMPS) }

    companion object {
        /** Four hours of use at one sample a minute. */
        const val MAX_TEMPS = 240

        fun encodeRules(m: Map<String, AppRule>): String = JSONObject().apply {
            m.forEach { (pkg, r) -> put(pkg, JSONObject().put("p", r.profile?.name ?: "").put("r", r.refresh.name)) }
        }.toString()

        fun decodeRules(s: String?): Map<String, AppRule> = runCatching {
            val o = JSONObject(s ?: return emptyMap())
            o.keys().asSequence().associateWith { k ->
                val r = o.getJSONObject(k)
                AppRule(
                    profile = r.optString("p").takeIf { it.isNotEmpty() }?.let { n -> Profile.entries.firstOrNull { it.name == n } },
                    refresh = Refresh.entries.firstOrNull { it.name == r.optString("r") } ?: Refresh.DEFAULT,
                )
            }
        }.getOrDefault(emptyMap())

        fun decodeMap(s: String?): Map<String, String> = runCatching {
            val o = JSONObject(s ?: return emptyMap())
            o.keys().asSequence().associateWith { o.getString(it) }
        }.getOrDefault(emptyMap())

        fun encodeTemps(l: List<TempSample>): String = JSONArray().apply {
            l.forEach { put(JSONArray().put(it.at).put(it.cpuC ?: -1000.0).put(it.batteryC ?: -1000.0)) }
        }.toString()

        fun decodeTemps(s: String?): List<TempSample> = runCatching {
            val a = JSONArray(s ?: return emptyList())
            (0 until a.length()).map { i ->
                val e = a.getJSONArray(i)
                fun t(j: Int) = e.getDouble(j).takeIf { it > -999 }
                TempSample(e.getLong(0), t(1), t(2))
            }
        }.getOrDefault(emptyList())
    }
}
