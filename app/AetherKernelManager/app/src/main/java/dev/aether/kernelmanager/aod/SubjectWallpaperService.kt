package dev.aether.kernelmanager.aod

import android.animation.ValueAnimator
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.service.wallpaper.WallpaperService
import android.view.SurfaceHolder
import android.view.animation.PathInterpolator

/**
 * Wallpaper that shows the chosen photo and, during Always-on Display, only its
 * subject, dimmed, on black. SystemUI keeps it on screen during AOD because it
 * declares supportsAmbientMode (res/xml/aod_wallpaper.xml) and aetherOS sets
 * config_dozeSupportsAodWallpaper; the clock and notifications stay SystemUI's.
 */
class SubjectWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = SubjectEngine()

    private inner class SubjectEngine : Engine(), SharedPreferences.OnSharedPreferenceChangeListener {
        private val handler = Handler(Looper.getMainLooper())
        private val prefs = applicationContext.getSharedPreferences(AodStore.PREFS, Context.MODE_PRIVATE)
        private var photo: Bitmap? = null
        private var subject: Bitmap? = null
        private var ambient = 0f              // 0 = normal, 1 = AOD
        private var animator: ValueAnimator? = null
        private var shift = 0                 // burn-in protection step
        private val photoPaint = Paint(Paint.FILTER_BITMAP_FLAG)
        // AOD: the subject at 55 % brightness, slightly desaturated (OLED, burn-in, eyes at night).
        private val subjectPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply {
                setSaturation(0.75f)
                postConcat(ColorMatrix().apply { setScale(0.55f, 0.55f, 0.55f, 1f) })
            })
        }
        private val burnIn = object : Runnable {
            override fun run() {
                shift = (shift + 1) % 8
                draw()
                handler.postDelayed(this, 60_000)
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setOffsetNotificationsEnabled(false)
            load()
            prefs.registerOnSharedPreferenceChangeListener(this)
        }

        override fun onDestroy() {
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            handler.removeCallbacksAndMessages(null)
            animator?.cancel()
            super.onDestroy()
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences?, key: String?) {
            if (key == AodStore.KEY_VERSION) { load(); draw() }
        }

        private fun load() {
            photo = AodStore.photo(applicationContext)
            subject = AodStore.subject(applicationContext)
        }

        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = draw()
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = draw()
        override fun onVisibilityChanged(visible: Boolean) { if (visible) draw() }

        /**
         * WallpaperService.Engine#onAmbientModeChanged: a @SystemApi, so not in the
         * public SDK this app compiles against, but public in the framework; same
         * name and signature, so the framework's call lands here (proguard keeps it).
         * Called only for wallpapers that declare supportsAmbientMode.
         */
        @Suppress("unused")
        fun onAmbientModeChanged(inAmbientMode: Boolean, animationDuration: Long) {
            animator?.cancel()
            handler.removeCallbacks(burnIn)
            val target = if (inAmbientMode) 1f else 0f
            if (inAmbientMode) handler.postDelayed(burnIn, 60_000) else shift = 0
            if (animationDuration <= 0) { ambient = target; draw(); return }
            animator = ValueAnimator.ofFloat(ambient, target).apply {
                duration = animationDuration
                interpolator = PathInterpolator(0.2f, 0f, 0f, 1f)
                addUpdateListener { ambient = it.animatedValue as Float; draw() }
                start()
            }
        }

        /** Centre-crop [b] into the surface; during AOD moved by a few px over time. */
        private fun dest(b: Bitmap, w: Int, h: Int): RectF {
            val s = maxOf(w.toFloat() / b.width, h.toFloat() / b.height)
            val dw = b.width * s
            val dh = b.height * s
            val dx = (if (shift % 2 == 0) 1 else -1) * (shift / 2) * 2f * ambient
            val dy = (if (shift % 4 < 2) 1 else -1) * (shift / 2) * 2f * ambient
            return RectF((w - dw) / 2 + dx, (h - dh) / 2 + dy, (w + dw) / 2 + dx, (h + dh) / 2 + dy)
        }

        private fun draw() {
            val holder = surfaceHolder
            val frame = holder.surfaceFrame
            if (frame.isEmpty) return
            val canvas = try { holder.lockHardwareCanvas() } catch (e: Exception) { null } ?: return
            try {
                canvas.drawColor(Color.BLACK)
                val p = photo
                val s = subject
                if (p == null || s == null) return
                val r = dest(p, frame.width(), frame.height())
                if (ambient < 1f) {
                    photoPaint.alpha = ((1f - ambient) * 255).toInt()
                    canvas.drawBitmap(p, null, r, photoPaint)
                }
                if (ambient > 0f) {
                    subjectPaint.alpha = (ambient * 255).toInt()
                    canvas.drawBitmap(s, null, r, subjectPaint)
                }
            } finally {
                holder.unlockCanvasAndPost(canvas)
            }
        }
    }
}
