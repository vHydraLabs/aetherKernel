package com.android.systemui.aetheros;

import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.DrawableWrapper;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;
import android.view.View;

/**
 * aetherOS liquid glass for SystemUI.
 *
 * <p>{@link #SHADER}: AGSL (Android's runtime shaders, GPU). Inside a rounded rectangle,
 * content near the edge is sampled from further in, as a thick glass edge bends
 * light (refraction, strongest at the rim, none past the bezel), and the rim gets a
 * specular highlight, light from the top left. Android cannot sample what another
 * window draws (the shade's blur is SurfaceFlinger's), so it refracts what this
 * code has: the media player's artwork, the lock screen wallpaper under the Now Bar.
 *
 * <ul>
 *   <li>{@link #artwork}: the media player's background art, blurred 28 dp, then
 *       refracted at the card's edge (RenderEffect chain on MediaViewHolder.albumView).
 *   <li>{@link #rim}: a thin glass rim on notification cards, drawn after their
 *       background (NotificationBackgroundView.onDraw).
 * </ul>
 * Every entry point catches everything: on an error the view looks as before.
 */
public final class Glass {
    private static final String TAG = "aetherOS";

    /** Uniforms: size (px), radius (corner, px), bezel (px), depth (px), highlight (0..1). */
    public static final String SHADER =
            "uniform shader content;\n"
            + "uniform float2 size;\n"
            + "uniform float radius;\n"
            + "uniform float bezel;\n"
            + "uniform float depth;\n"
            + "uniform float highlight;\n"
            + "float sd(float2 p, float2 b, float r) {\n"
            + "  float2 q = abs(p) - b + r;\n"
            + "  return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;\n"
            + "}\n"
            + "half4 main(float2 fc) {\n"
            + "  float2 c = size * 0.5;\n"
            + "  float2 p = fc - c;\n"
            + "  float r = min(radius, min(c.x, c.y));\n"
            + "  float inside = -sd(p, c, r);\n"
            + "  float2 g = float2(sd(p + float2(1.0, 0.0), c, r) - sd(p - float2(1.0, 0.0), c, r),\n"
            + "                    sd(p + float2(0.0, 1.0), c, r) - sd(p - float2(0.0, 1.0), c, r));\n"
            + "  float gl = length(g);\n"
            + "  float2 n = gl > 0.0001 ? g / gl : float2(0.0, 0.0);\n"
            + "  float t = clamp(1.0 - inside / max(bezel, 1.0), 0.0, 1.0);\n"
            + "  float lens = 1.0 - sqrt(max(1.0 - t * t, 0.0));\n"
            + "  float2 q = clamp(fc - n * depth * lens, float2(0.5), size - 0.5);\n"
            + "  float4 col = float4(content.eval(q));\n"
            + "  float key = pow(clamp(dot(n, float2(-0.6, -0.8)), 0.0, 1.0), 1.5);\n"
            + "  float fill = 0.35 * pow(clamp(dot(n, float2(0.6, 0.8)), 0.0, 1.0), 1.5);\n"
            + "  float line = 1.0 - smoothstep(0.0, 2.5, inside);\n"
            + "  float glow = highlight * (line * 0.6 + lens * 0.22) * (key + fill);\n"
            + "  float a = max(col.a, glow);\n"
            + "  return half4(min(col.rgb + float3(glow), float3(a)), a);\n"
            + "}\n";

    private Glass() {
    }

    static float density() {
        return Resources.getSystem().getDisplayMetrics().density;
    }

    /** A refraction shader for a w x h rounded rectangle (corner radius r, px). */
    public static RuntimeShader shader(float w, float h, float r, float bezel, float depth, float highlight) {
        RuntimeShader s = new RuntimeShader(SHADER);
        s.setFloatUniform("size", w, h);
        s.setFloatUniform("radius", r);
        s.setFloatUniform("bezel", bezel);
        s.setFloatUniform("depth", depth);
        s.setFloatUniform("highlight", highlight);
        return s;
    }

    // --- media player ---------------------------------------------------------------

    private static final java.util.Set<View> HOOKED =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<View, Boolean>());

    /** Called each time the player binds its artwork. */
    public static void artwork(final View view) {
        try {
            if (view == null) return;
            if (HOOKED.add(view)) {
                view.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    @Override
                    public void onLayoutChange(View v, int l, int t, int r, int b,
                            int ol, int ot, int or, int ob) {
                        if (r - l != or - ol || b - t != ob - ot) applyArtwork(v);
                    }
                });
            }
            applyArtwork(view);
        } catch (Throwable t) {
            Log.w(TAG, "glass artwork", t);
        }
    }

    static void applyArtwork(View view) {
        try {
            float d = density();
            RenderEffect blur = RenderEffect.createBlurEffect(28 * d, 28 * d, Shader.TileMode.CLAMP);
            int w = view.getWidth(), h = view.getHeight();
            if (w <= 0 || h <= 0) {
                view.setRenderEffect(blur);
                return;
            }
            int id = view.getResources().getIdentifier("qs_media_album_radius", "dimen",
                    view.getContext().getPackageName());
            float radius = id != 0 ? view.getResources().getDimension(id) : 28 * d;
            RuntimeShader s = shader(w, h, radius, 22 * d, 14 * d, 0.9f);
            view.setRenderEffect(RenderEffect.createChainEffect(
                    RenderEffect.createRuntimeShaderEffect(s, "content"), blur));
        } catch (Throwable t) {
            Log.w(TAG, "glass artwork effect", t);
        }
    }

    // --- notification cards ---------------------------------------------------------

    private static final Paint RIM = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path PATH = new Path();
    private static final RectF RECT = new RectF();
    private static int rimHeight = -1;

    /** After a notification card's background: a thin white rim, brighter at the top. */
    public static void rim(Canvas canvas, Drawable background) {
        try {
            if (canvas == null || background == null) return;
            Rect b = background.getBounds();
            if (b.width() <= 0 || b.height() <= 0) return;
            float[] radii = radii(background);
            if (radii == null) return;
            float d = density();
            if (rimHeight != b.height()) {
                rimHeight = b.height();
                RIM.setStyle(Paint.Style.STROKE);
                RIM.setStrokeWidth(Math.max(1f, 0.8f * d));
                RIM.setShader(new LinearGradient(0, b.top, 0, b.bottom,
                        new int[] {0x73FFFFFF, 0x14FFFFFF, 0x0AFFFFFF, 0x26FFFFFF},
                        new float[] {0f, 0.35f, 0.75f, 1f}, Shader.TileMode.CLAMP));
            }
            float inset = RIM.getStrokeWidth() / 2f;
            RECT.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            float[] rr = new float[8];
            for (int i = 0; i < 8; i++) rr[i] = Math.max(0f, radii[i] - inset);
            PATH.reset();
            PATH.addRoundRect(RECT, rr, Path.Direction.CW);
            canvas.drawPath(PATH, RIM);
        } catch (Throwable t) {
            Log.w(TAG, "glass rim", t);
        }
    }

    /** The corner radii of the card's shape, from its GradientDrawable. */
    static float[] radii(Drawable d) {
        if (d instanceof GradientDrawable) {
            GradientDrawable g = (GradientDrawable) d;
            float[] r = g.getCornerRadii();
            if (r != null && r.length == 8) return r;
            float c = g.getCornerRadius();
            return new float[] {c, c, c, c, c, c, c, c};
        }
        if (d instanceof LayerDrawable) {
            LayerDrawable l = (LayerDrawable) d;
            for (int i = 0; i < l.getNumberOfLayers(); i++) {
                float[] r = radii(l.getDrawable(i));
                if (r != null) return r;
            }
        }
        if (d instanceof DrawableWrapper) return radii(((DrawableWrapper) d).getDrawable());
        return null;
    }
}
