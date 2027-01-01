package com.android.systemui.aetheros;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.graphics.RuntimeShader;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * aetherOS Now Bar: a frosted glass pill near the bottom of the lock screen for
 * what is going on right now, as Samsung's One UI 7 has:
 *
 * <ul>
 *   <li>music or a video playing (or paused): cover, title and artist, play/pause;
 *   <li>charging: battery level, as a fill across the pill.
 * </ul>
 *
 * <p>Playing media comes first, then charging, then paused media; with nothing to
 * show the pill is hidden. It sits above the lock screen's indication text (which
 * r8q puts 180 dp from the bottom, above the fingerprint sensor under the screen),
 * so it covers neither. It is hidden while the screen is off (always-on display).
 *
 * <p>Liquid glass: the pill draws the part of the lock screen wallpaper under it,
 * blurred and refracted at its edge ({@link Glass#SHADER}), read with
 * WallpaperManager (SystemUI may; decoded off the main thread, again on each
 * wallpaper change). With a live wallpaper, or if that fails, Android's window blur
 * behind the pill instead.
 *
 * <p>SystemUI's KeyguardRootView (the lock screen, a ConstraintLayout) calls
 * {@link #attach} from its constructor. The bar is a full-size, non-clickable frame
 * (touches outside the pill go through to the lock screen) with its own view id, as
 * ConstraintSet needs; it fades and hides with the lock screen. Everything runs on
 * the main thread; any error hides the bar and is logged, never thrown.
 */
public final class NowBar extends FrameLayout {
    private static final String TAG = "aetherOS";
    private static final Object MARK = new Object();

    public static void attach(ViewGroup root) {
        try {
            for (int i = 0; i < root.getChildCount(); i++) {
                if (root.getChildAt(i).getTag() == MARK) return;
            }
            NowBar bar = new NowBar(root.getContext());
            bar.setId(View.generateViewId());
            bar.setTag(MARK);
            root.addView(bar, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable t) {
            Log.w(TAG, "Now Bar not added", t);
        }
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Pill pill;
    private final List<MediaController> controllers = new ArrayList<>();
    private MediaSessionManager sessions;
    private boolean screenOn = true;
    private int plugged;
    private int level = -1;
    private boolean registered;
    private WallpaperManager wallpapers;
    private int wallpaperGen;

    private final WallpaperManager.OnColorsChangedListener wallpaperChanged =
            new WallpaperManager.OnColorsChangedListener() {
                @Override
                public void onColorsChanged(WallpaperColors colors, int which) {
                    loadWallpaper();
                }
            };

    /** The lock screen wallpaper as the screen shows it (centre crop), off the main thread. */
    private void loadWallpaper() {
        final WallpaperManager wm = wallpapers;
        if (wm == null) return;
        final int gen = ++wallpaperGen;
        final android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        final int sw = Math.min(dm.widthPixels, dm.heightPixels);
        final int sh = Math.max(dm.widthPixels, dm.heightPixels);
        new Thread(new Runnable() {
            @Override
            public void run() {
                Bitmap screen = null;
                try {
                    boolean live = wm.getWallpaperInfo(WallpaperManager.FLAG_LOCK) != null
                            || (wm.getWallpaperId(WallpaperManager.FLAG_LOCK) < 0
                                && wm.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM) != null);
                    Drawable d = live ? null : wm.getDrawable(WallpaperManager.FLAG_LOCK);
                    if (d == null && !live) d = wm.getDrawable(WallpaperManager.FLAG_SYSTEM);
                    if (d != null && d.getIntrinsicWidth() > 0 && d.getIntrinsicHeight() > 0) {
                        // Half resolution: it is blurred anyway.
                        int w = sw / 2, h = sh / 2;
                        screen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                        Canvas c = new Canvas(screen);
                        float scale = Math.max(w / (float) d.getIntrinsicWidth(),
                                h / (float) d.getIntrinsicHeight());
                        int dw = Math.round(d.getIntrinsicWidth() * scale);
                        int dh = Math.round(d.getIntrinsicHeight() * scale);
                        d.setBounds((w - dw) / 2, (h - dh) / 2, (w - dw) / 2 + dw, (h - dh) / 2 + dh);
                        d.draw(c);
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "Now Bar: wallpaper", t);
                    screen = null;
                }
                final Bitmap result = screen;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (gen == wallpaperGen) pill.setWallpaper(result);
                    }
                });
            }
        }, "aetherOS-nowbar").start();
    }

    private NowBar(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        pill = new Pill(context);
        LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, dp(56),
                android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = bottomMargin();
        addView(pill, lp);
        pill.setVisibility(GONE);
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    /** Above the indication text: its margin (SystemUI's, with r8q's overlay) + 40 dp. */
    private int bottomMargin() {
        int id = getResources().getIdentifier("keyguard_indication_margin_bottom", "dimen",
                getContext().getPackageName());
        int m = id != 0 ? getResources().getDimensionPixelSize(id) : dp(180);
        return m + dp(40);
    }

    // --- sources ------------------------------------------------------------------

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                screenOn = false;
            } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                screenOn = true;
            } else if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int l = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int s = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
                level = l < 0 || s <= 0 ? -1 : Math.round(l * 100f / s);
            }
            update();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChanged =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) {
                    setControllers(list);
                }
            };

    private final MediaController.Callback mediaChanged = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            update();
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            update();
        }

        @Override
        public void onSessionDestroyed() {
            update();
        }
    };

    private void setControllers(List<MediaController> list) {
        for (MediaController c : controllers) {
            try {
                c.unregisterCallback(mediaChanged);
            } catch (Throwable ignored) {
            }
        }
        controllers.clear();
        if (list != null) {
            for (MediaController c : list) {
                try {
                    c.registerCallback(mediaChanged, main);
                    controllers.add(c);
                } catch (Throwable t) {
                    Log.w(TAG, "Now Bar: media session", t);
                }
            }
        }
        update();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_ON);
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_BATTERY_CHANGED);
            getContext().registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED);
            registered = true;
            screenOn = getContext().getSystemService(android.os.PowerManager.class).isInteractive();
            sessions = getContext().getSystemService(MediaSessionManager.class);
            if (sessions != null) {
                sessions.addOnActiveSessionsChangedListener(sessionsChanged, null, main);
                setControllers(sessions.getActiveSessions(null));
            }
            pill.attachBlur();
            getViewTreeObserver().addOnPreDrawListener(pill);
            wallpapers = getContext().getSystemService(WallpaperManager.class);
            if (wallpapers != null) {
                wallpapers.addOnColorsChangedListener(wallpaperChanged, main);
                loadWallpaper();
            }
        } catch (Throwable t) {
            Log.w(TAG, "Now Bar: sources", t);
        }
        update();
    }

    @Override
    protected void onDetachedFromWindow() {
        try {
            getViewTreeObserver().removeOnPreDrawListener(pill);
            if (registered) getContext().unregisterReceiver(receiver);
            registered = false;
            if (sessions != null) sessions.removeOnActiveSessionsChangedListener(sessionsChanged);
            setControllers(null);
            pill.detachBlur();
            if (wallpapers != null) wallpapers.removeOnColorsChangedListener(wallpaperChanged);
            wallpaperGen++;
            pill.setWallpaper(null);
        } catch (Throwable t) {
            Log.w(TAG, "Now Bar: detach", t);
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        try {
            ((LayoutParams) pill.getLayoutParams()).bottomMargin = bottomMargin();
            pill.requestLayout();
        } catch (Throwable ignored) {
        }
        update();
    }

    /** What to show: playing media, then charging, then paused media. */
    private void update() {
        try {
            MediaController playing = null, paused = null;
            for (MediaController c : controllers) {
                PlaybackState s = c.getPlaybackState();
                MediaMetadata m = c.getMetadata();
                if (s == null || m == null || TextUtils.isEmpty(title(m))) continue;
                int st = s.getState();
                if (playing == null && (st == PlaybackState.STATE_PLAYING
                        || st == PlaybackState.STATE_BUFFERING)) {
                    playing = c;
                } else if (paused == null && st == PlaybackState.STATE_PAUSED) {
                    paused = c;
                }
            }
            boolean landscape = getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            if (!screenOn || landscape) {
                pill.show(Pill.NONE, null, level);
            } else if (playing != null) {
                pill.show(Pill.MEDIA, playing, level);
            } else if (plugged != 0 && level >= 0) {
                pill.show(Pill.CHARGING, null, level);
            } else if (paused != null) {
                pill.show(Pill.MEDIA, paused, level);
            } else {
                pill.show(Pill.NONE, null, level);
            }
        } catch (Throwable t) {
            Log.w(TAG, "Now Bar: update", t);
            pill.show(Pill.NONE, null, level);
        }
    }

    static String title(MediaMetadata m) {
        CharSequence t = m.getText(MediaMetadata.METADATA_KEY_TITLE);
        if (TextUtils.isEmpty(t)) t = m.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return t == null ? null : t.toString();
    }

    static String artist(MediaMetadata m) {
        CharSequence a = m.getText(MediaMetadata.METADATA_KEY_ARTIST);
        if (TextUtils.isEmpty(a)) a = m.getText(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        if (TextUtils.isEmpty(a)) a = m.getText(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        return a == null ? null : a.toString();
    }

    // --- the pill -----------------------------------------------------------------

    /** The glass pill: drawn by hand (no layouts), so it is cheap to update. */
    private final class Pill extends View implements ViewTreeObserver.OnPreDrawListener {
        static final int NONE = 0, MEDIA = 1, CHARGING = 2;

        private final Paint glass = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint tint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint edge = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint button = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint cover = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final TextPaint sub = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();
        private Drawable blur;
        private Bitmap wallpaper;            // the lock screen at half size
        private Bitmap backdrop;             // the part under the pill, blurred
        private final Paint liquid = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int[] loc = new int[2];
        private int backdropX = Integer.MIN_VALUE, backdropY, backdropW, backdropH;
        private int blurA = 255;
        private int kind = NONE;
        private MediaController media;
        private String line1, line2;
        private boolean playing;
        private int level = -1;
        private Bitmap art;

        Pill(Context c) {
            super(c);
            glass.setColor(0x38FFFFFF);          // white frost: no tint (aetherOS: white, no purple)
            tint.setColor(0x24FFFFFF);           // over the refracted wallpaper, lighter
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(dp(1));
            edge.setColor(0x4DFFFFFF);
            fill.setColor(0x40FFFFFF);
            glyph.setColor(0xFFFFFFFF);
            button.setColor(0x33FFFFFF);
            text.setColor(0xFFFFFFFF);
            text.setTextSize(dp(15));
            text.setFakeBoldText(false);
            text.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                    android.graphics.Typeface.NORMAL));
            sub.setColor(0xB3FFFFFF);
            sub.setTextSize(dp(13));
            setClickable(true);
            setFocusable(true);
        }

        /** Android's own window blur behind the pill (what the shade uses), if it can. */
        void attachBlur() {
            try {
                Object root = View.class.getMethod("getViewRootImpl").invoke(this);
                if (root == null) return;
                Drawable d = (Drawable) root.getClass().getMethod("createBackgroundBlurDrawable")
                        .invoke(root);
                Class<?> k = d.getClass();
                k.getMethod("setBlurRadius", int.class).invoke(d, dp(24));
                k.getMethod("setCornerRadius", float.class).invoke(d, (float) dp(28));
                k.getMethod("setColor", int.class).invoke(d, 0x00000000);
                blur = d;
                blurA = 255;
                blur.setCallback(this);
            } catch (Throwable t) {
                blur = null;
                Log.w(TAG, "Now Bar: no window blur, plain glass", t);
            }
        }

        void setWallpaper(Bitmap b) {
            wallpaper = b;
            backdrop = null;
            backdropX = Integer.MIN_VALUE;
            liquid.setShader(null);
            invalidate();
        }

        /** The wallpaper under the pill (plus a margin for the blur), box-blurred, once per place. */
        private boolean updateBackdrop() {
            if (wallpaper == null) return false;
            getLocationOnScreen(loc);
            int w = getWidth(), h = getHeight();
            if (backdrop != null && loc[0] == backdropX && loc[1] == backdropY
                    && w == backdropW && h == backdropH) return true;
            int m = dp(16);
            int x0 = Math.max(0, (loc[0] - m) / 2), y0 = Math.max(0, (loc[1] - m) / 2);
            int x1 = Math.min(wallpaper.getWidth(), (loc[0] + w + m) / 2);
            int y1 = Math.min(wallpaper.getHeight(), (loc[1] + h + m) / 2);
            if (x1 - x0 < 4 || y1 - y0 < 4) return false;
            Bitmap crop = Bitmap.createBitmap(wallpaper, x0, y0, x1 - x0, y1 - y0)
                    .copy(Bitmap.Config.ARGB_8888, true);
            boxBlur(crop, Math.max(2, dp(12) / 2));
            backdrop = crop;
            backdropX = loc[0];
            backdropY = loc[1];
            backdropW = w;
            backdropH = h;
            // Pill coordinates -> crop coordinates (the crop is at half size).
            BitmapShader bs = new BitmapShader(crop, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            Matrix mx = new Matrix();
            mx.setScale(2f, 2f);
            mx.postTranslate(x0 * 2f - loc[0], y0 * 2f - loc[1]);
            bs.setLocalMatrix(mx);
            RuntimeShader rs = Glass.shader(w, h, h / 2f, dp(16), dp(10), 1f);
            rs.setInputShader("content", bs);
            liquid.setShader(rs);
            return true;
        }

        void detachBlur() {
            if (blur != null) blur.setCallback(null);
            blur = null;
        }

        @Override
        protected boolean verifyDrawable(Drawable who) {
            return who == blur || super.verifyDrawable(who);
        }

        /**
         * The window blur ignores the alpha of the views above it: keep it in step with
         * the lock screen fading (unlock, shade) and hide it with the pill.
         */
        @Override
        public boolean onPreDraw() {
            if (blur == null) return true;
            try {
                float a = getVisibility() == VISIBLE && backdrop == null ? getAlpha() : 0f;
                ViewParent p = getParent();
                while (a > 0f && p instanceof View) {
                    View v = (View) p;
                    if (v.getVisibility() != VISIBLE) a = 0f;
                    a *= v.getAlpha();
                    p = v.getParent();
                }
                int alpha = Math.round(a * 255);
                if (alpha != blurA) {              // setAlpha invalidates: only on a change
                    blurA = alpha;
                    blur.setAlpha(alpha);
                }
            } catch (Throwable t) {
                detachBlur();
            }
            return true;
        }

        void show(int k, MediaController c, int lvl) {
            kind = k;
            media = c;
            level = lvl;
            art = null;
            line1 = line2 = null;
            if (k == MEDIA) {
                MediaMetadata m = c.getMetadata();
                line1 = title(m);
                line2 = artist(m);
                PlaybackState s = c.getPlaybackState();
                playing = s != null && (s.getState() == PlaybackState.STATE_PLAYING
                        || s.getState() == PlaybackState.STATE_BUFFERING);
                art = m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_ART);
                if (art == null) art = m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
                if (art != null && art.isRecycled()) art = null;
                setContentDescription(line2 == null ? line1 : line1 + ", " + line2);
            } else if (k == CHARGING) {
                boolean es = "es".equals(Locale.getDefault().getLanguage());
                line1 = lvl >= 100 ? (es ? "Carga completa" : "Fully charged")
                        : (es ? "Cargando" : "Charging");
                line2 = lvl + " %";
                setContentDescription(line1 + ", " + line2);
            }
            setVisibility(k == NONE ? GONE : VISIBLE);
            requestLayout();
            invalidate();
        }

        @Override
        protected void onMeasure(int wSpec, int hSpec) {
            int parent = MeasureSpec.getSize(wSpec);
            int w = Math.min(dp(340), Math.max(0, parent - dp(48)));
            if (kind == CHARGING) w = Math.min(w, dp(240));
            setMeasuredDimension(w, dp(56));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth(), h = getHeight(), rad = h / 2f;
            r.set(0, 0, w, h);
            boolean refracted = false;
            if (canvas.isHardwareAccelerated()) {        // runtime shaders: GPU only
                try {
                    refracted = updateBackdrop();
                    if (refracted) canvas.drawRoundRect(r, rad, rad, liquid);
                } catch (Throwable t) {
                    Log.w(TAG, "Now Bar: liquid glass", t);
                    wallpaper = null;
                    refracted = false;
                }
            }
            if (!refracted && blur != null && canvas.isHardwareAccelerated()) {   // a RenderNode
                blur.setBounds(0, 0, (int) w, (int) h);
                blur.draw(canvas);
            }
            canvas.drawRoundRect(r, rad, rad, refracted ? tint : glass);
            if (kind == CHARGING && level >= 0) {
                canvas.save();
                path.reset();
                path.addRoundRect(r, rad, rad, Path.Direction.CW);
                canvas.clipPath(path);
                canvas.drawRect(0, 0, w * Math.min(100, level) / 100f, h, fill);
                canvas.restore();
            }
            r.inset(dp(0.5f), dp(0.5f));
            canvas.drawRoundRect(r, rad, rad, edge);

            float pad = dp(10), x = pad;
            float d = h - 2 * pad;                          // 36 dp: cover, bolt, button
            if (kind == MEDIA) {
                drawCover(canvas, x, pad, d);
            } else if (kind == CHARGING) {
                drawBolt(canvas, x + d / 2f, h / 2f, d * 0.5f);
            }
            x += d + dp(10);
            float right = w - pad - (kind == MEDIA ? d + dp(8) : dp(6));
            float avail = Math.max(0, right - x);
            if (kind == CHARGING) {
                String s = line1 + "  ·  " + line2;
                canvas.drawText(TextUtils.ellipsize(s, text, avail, TextUtils.TruncateAt.END)
                        .toString(), x, baseline(h / 2f, text), text);
            } else if (kind == MEDIA) {
                if (TextUtils.isEmpty(line2)) {
                    canvas.drawText(TextUtils.ellipsize(line1, text, avail, TextUtils.TruncateAt.END)
                            .toString(), x, baseline(h / 2f, text), text);
                } else {
                    canvas.drawText(TextUtils.ellipsize(line1, text, avail, TextUtils.TruncateAt.END)
                            .toString(), x, baseline(h / 2f - dp(8), text), text);
                    canvas.drawText(TextUtils.ellipsize(line2, sub, avail, TextUtils.TruncateAt.END)
                            .toString(), x, baseline(h / 2f + dp(10), sub), sub);
                }
                float cx = w - pad - d / 2f, cy = h / 2f;
                canvas.drawCircle(cx, cy, d / 2f, button);
                if (playing) {
                    float bw = d * 0.11f, bh = d * 0.36f, gap = d * 0.09f;
                    r.set(cx - gap - bw, cy - bh / 2, cx - gap, cy + bh / 2);
                    canvas.drawRoundRect(r, bw / 3, bw / 3, glyph);
                    r.set(cx + gap, cy - bh / 2, cx + gap + bw, cy + bh / 2);
                    canvas.drawRoundRect(r, bw / 3, bw / 3, glyph);
                } else {
                    float s = d * 0.2f;
                    path.reset();
                    path.moveTo(cx - s * 0.7f, cy - s);
                    path.lineTo(cx + s * 1.0f, cy);
                    path.lineTo(cx - s * 0.7f, cy + s);
                    path.close();
                    canvas.drawPath(path, glyph);
                }
            }
        }

        private float baseline(float centre, Paint p) {
            Paint.FontMetrics fm = p.getFontMetrics();
            return centre - (fm.ascent + fm.descent) / 2f;
        }

        private void drawCover(Canvas c, float x, float y, float d) {
            r.set(x, y, x + d, y + d);
            if (art == null) {
                c.drawRoundRect(r, d / 4, d / 4, button);
                float cx = x + d / 2, cy = y + d / 2;   // a note: stem and head
                c.drawCircle(cx - d * 0.08f, cy + d * 0.14f, d * 0.11f, glyph);
                c.drawRect(cx + d * 0.01f, cy - d * 0.22f, cx + d * 0.05f, cy + d * 0.14f, glyph);
                return;
            }
            BitmapShader sh = new BitmapShader(art, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float scale = Math.max(d / art.getWidth(), d / art.getHeight());
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(x + (d - art.getWidth() * scale) / 2, y + (d - art.getHeight() * scale) / 2);
            sh.setLocalMatrix(m);
            cover.setShader(sh);
            c.drawRoundRect(r, d / 4, d / 4, cover);
            cover.setShader(null);
        }

        private void drawBolt(Canvas c, float cx, float cy, float s) {
            path.reset();
            path.moveTo(cx + s * 0.15f, cy - s);
            path.lineTo(cx - s * 0.55f, cy + s * 0.12f);
            path.lineTo(cx - s * 0.02f, cy + s * 0.12f);
            path.lineTo(cx - s * 0.15f, cy + s);
            path.lineTo(cx + s * 0.55f, cy - s * 0.12f);
            path.lineTo(cx + s * 0.02f, cy - s * 0.12f);
            path.close();
            c.drawPath(path, glyph);
        }

        /** Three box blurs (about a Gaussian), in place. */
        private void boxBlur(Bitmap b, int radius) {
            int w = b.getWidth(), h = b.getHeight();
            int[] px = new int[w * h], tmp = new int[w * h];
            b.getPixels(px, 0, w, 0, 0, w, h);
            for (int pass = 0; pass < 3; pass++) {
                blurLine(px, tmp, w, h, radius, true);
                blurLine(tmp, px, w, h, radius, false);
            }
            b.setPixels(px, 0, w, 0, 0, w, h);
        }

        private void blurLine(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
            int lines = horizontal ? h : w, len = horizontal ? w : h;
            int step = horizontal ? 1 : w;
            int div = 2 * r + 1;
            for (int line = 0; line < lines; line++) {
                int base = horizontal ? line * w : line;
                int sa = 0, sr = 0, sg = 0, sb = 0;
                for (int i = -r; i <= r; i++) {
                    int c = in[base + Math.min(len - 1, Math.max(0, i)) * step];
                    sa += c >>> 24; sr += (c >> 16) & 255; sg += (c >> 8) & 255; sb += c & 255;
                }
                for (int i = 0; i < len; i++) {
                    out[base + i * step] = ((sa / div) << 24) | ((sr / div) << 16) | ((sg / div) << 8) | (sb / div);
                    int cOut = in[base + Math.max(0, i - r) * step];
                    int cIn = in[base + Math.min(len - 1, i + r + 1) * step];
                    sa += (cIn >>> 24) - (cOut >>> 24);
                    sr += ((cIn >> 16) & 255) - ((cOut >> 16) & 255);
                    sg += ((cIn >> 8) & 255) - ((cOut >> 8) & 255);
                    sb += (cIn & 255) - (cOut & 255);
                }
            }
        }

        /** Play/pause: the round button on the right. The rest of the pill does nothing. */
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            if (kind != MEDIA || media == null) return false;
            float d = getHeight() - dp(20);
            boolean onButton = e.getX() >= getWidth() - dp(10) - d - dp(8);
            if (!onButton) return false;          // the lock screen gets the touch
            if (e.getActionMasked() == MotionEvent.ACTION_UP) {
                performClick();
            }
            return true;
        }

        @Override
        public boolean performClick() {
            super.performClick();
            try {
                if (media != null) {
                    if (playing) media.getTransportControls().pause();
                    else media.getTransportControls().play();
                }
            } catch (Throwable t) {
                Log.w(TAG, "Now Bar: play/pause", t);
            }
            return true;
        }
    }
}
