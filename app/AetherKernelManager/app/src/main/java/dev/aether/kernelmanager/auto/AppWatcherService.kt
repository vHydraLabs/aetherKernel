package dev.aether.kernelmanager.auto

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.TextView
import dev.aether.kernelmanager.AetherApp
import dev.aether.kernelmanager.kernel.Profile
import dev.aether.kernelmanager.root.RootShell
import java.util.concurrent.Executors

/**
 * The app watcher (an accessibility service, turned on from the Apps tab as root).
 * It is told only which app comes to the front (window state changes; it cannot
 * read what is on screen), and then:
 *  - applies that app's kernel profile and refresh rate, or the normal ones for
 *    apps without a rule;
 *  - every minute while the screen is on, keeps a temperature sample (CPU, battery);
 *  - when the FPS meter is on, shows the front app's frames per second (Fps) in a
 *    small label that does not take touches.
 * Game mode, when on, owns the profile: rules wait until it ends.
 */
class AppWatcherService : AccessibilityService() {
    private val app get() = application as AetherApp
    private val work = Executors.newSingleThreadExecutor { r -> Thread(r, "aether-watcher") }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var front: String? = null
    private var appliedProfile: Profile? = null
    private var appliedHz: Int? = null
    private var fpsView: TextView? = null
    @Volatile private var fpsThread: Thread? = null
    private val ignore by lazy {
        setOfNotNull(packageName, "com.android.systemui", "android",
            android.provider.Settings.Secure.getString(contentResolver, "default_input_method")?.substringBefore('/'))
    }
    private val home by lazy {
        packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }

    private val sampler = object : Runnable {
        override fun run() {
            work.execute { sampleTemps() }
            main.postDelayed(this, SAMPLE_MS)   // uptime: stops while the phone sleeps
        }
    }

    override fun onServiceConnected() {
        instance = this
        main.postDelayed(sampler, 5_000)
        if (app.auto.fpsMeter) setFps(true)
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = e.packageName?.toString() ?: return
        if (pkg in ignore || pkg == front) return
        if (pkg != home && packageManager.getLaunchIntentForPackage(pkg) == null) return   // dialogs, overlays
        front = pkg
        work.execute { applyFor(pkg) }
    }

    private fun applyFor(pkg: String) {
        if (pkg != front || !app.controller.deviceSupported) return
        val rule = app.auto.rules[pkg]
        if (!app.auto.gameMode) {
            val want = rule?.profile
            if (want != appliedProfile) {
                val target = want ?: app.store.activeProfile
                if (target != null) app.controller.applyProfile(target, remember = false)
                appliedProfile = want
            }
        }
        val hz = rule?.refresh?.hz
        if (hz != appliedHz && !app.auto.gameMode) {
            if (hz != null && appliedHz == null) {
                val keys = listOf(Actions.PEAK, Actions.MIN)
                val r = app.shell.run(Actions.readScript(keys, emptyList()))
                if (r.exitCode == 0) app.auto.refreshSaved = Actions.parseValues(r.output, keys)
            }
            if (app.shell.run(Actions.refreshScript(hz, app.auto.refreshSaved)).exitCode == 0) appliedHz = hz
        }
    }

    private fun sampleTemps() {
        val r = app.shell.run(
            "for z in /sys/class/thermal/thermal_zone*; do t=$(cat \$z/type 2>/dev/null); " +
                "case \$t in cpu*) echo \"cpu $(cat \$z/temp 2>/dev/null)\";; esac; done; " +
                "echo \"bat $(cat /sys/class/power_supply/battery/temp 2>/dev/null)\""
        )
        if (r.exitCode != 0) return
        val cpu = r.output.lines().filter { it.startsWith("cpu ") }
            .mapNotNull { it.substringAfter(' ').trim().toLongOrNull() }.filter { it in 1..150_000 }.maxOrNull()
        val bat = r.output.lines().firstOrNull { it.startsWith("bat ") }?.substringAfter(' ')?.trim()?.toIntOrNull()
        app.auto.addTemp(TempSample(System.currentTimeMillis(), cpu?.let { it / 1000.0 }, bat?.let { it / 10.0 }))
    }

    /** Shows or hides the FPS label. */
    fun setFps(on: Boolean) = main.post {
        if (on && fpsView == null) {
            val v = TextView(this).apply {
                setTextColor(0xFFFFFFFF.toInt())
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                val pad = (6 * resources.displayMetrics.density).toInt()
                setPadding(pad * 2, pad, pad * 2, pad)
                background = GradientDrawable().apply { cornerRadius = 100f; setColor(0x99000000.toInt()) }
                text = "— FPS"
            }
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.START
                x = (16 * resources.displayMetrics.density).toInt(); y = (40 * resources.displayMetrics.density).toInt()
            }
            runCatching { getSystemService(WindowManager::class.java).addView(v, lp) }.onSuccess {
                fpsView = v
                startFpsLoop()
            }
        } else if (!on) {
            fpsThread?.interrupt(); fpsThread = null
            fpsView?.let { v -> runCatching { getSystemService(WindowManager::class.java).removeView(v) } }
            fpsView = null
        }
    }

    private fun startFpsLoop() {
        fpsThread = Thread({
            var layers = emptyList<String>()
            var layersFor: String? = null
            var layersAt = 0L
            val last = HashMap<String, Long>()
            var lastAt = SystemClock.elapsedRealtimeNanos()
            while (!Thread.currentThread().isInterrupted) {
                val pkg = front
                val now = SystemClock.elapsedRealtimeNanos()
                if (pkg != null && (pkg != layersFor || now - layersAt > 5_000_000_000L)) {
                    layers = Fps.layersOf(app.shell.run("dumpsys SurfaceFlinger --list", 5_000).output, pkg)
                    layersFor = pkg; layersAt = now
                    last.keys.retainAll(layers.toSet())
                }
                var best = 0
                if (layers.isNotEmpty()) {
                    val out = app.shell.run(layers.joinToString("; ") {
                        "echo '@@'; dumpsys SurfaceFlinger --latency ${RootShell.quote(it)}"
                    }, 5_000).output
                    val elapsed = now - lastAt
                    out.split("@@").drop(1).zip(layers).forEach { (dump, layer) ->
                        val times = Fps.presentTimes(dump.trim())
                        val since = last[layer]
                        if (since != null) best = maxOf(best, Fps.rate(Fps.newFrames(times, since).first, elapsed))
                        last[layer] = times.maxOrNull() ?: since ?: 0L
                    }
                }
                lastAt = now
                val shown = if (layers.isEmpty()) "— FPS" else "$best FPS"
                main.post { fpsView?.text = shown }
                try { Thread.sleep(1_000) } catch (_: InterruptedException) { break }
            }
        }, "aether-fps").apply { isDaemon = true; start() }
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        instance = null
        main.removeCallbacks(sampler)
        setFps(false)
        work.shutdown()
        super.onDestroy()
    }

    companion object {
        private const val SAMPLE_MS = 60_000L
        @Volatile var instance: AppWatcherService? = null
            private set
    }
}
