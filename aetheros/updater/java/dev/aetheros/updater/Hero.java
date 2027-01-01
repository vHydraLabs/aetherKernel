package dev.aetheros.updater;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BitmapShader;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.PorterDuff;
import android.graphics.Shader;
import android.util.Log;

import androidx.compose.material3.ButtonColors;

/**
 * aetherOS' software update page (LineageOS' Updater, patched in
 * aetheros/updater/patches.py): the picture at the top of the page and the
 * iOS-blue buttons.
 */
public final class Hero {
    /** The picture, put in product by aetheros/build.sh. */
    static final String PICTURE = "/product/etc/aetheros/update-hero.webp";
    /** iOS 26's system blue. */
    static final int BLUE = 0xFF0088FF;

    private static Bitmap sPicture;
    private static boolean sLoaded;

    private Hero() {
    }

    private static synchronized Bitmap picture() {
        if (!sLoaded) {
            sLoaded = true;
            try {
                sPicture = BitmapFactory.decodeFile(PICTURE);
            } catch (Throwable t) {
                Log.w("aetherOS", "update picture: " + t);
            }
        }
        return sPicture;
    }

    /**
     * The card's background: the picture, scaled to cover the card, with a
     * dark fade at the bottom under the card's texts. Without the picture the
     * card keeps LineageOS' pattern.
     */
    public static Shader shader(Shader pattern, float w, float h) {
        Bitmap b = picture();
        if (b == null || !(w > 0f) || !(h > 0f)) {
            return pattern;
        }
        BitmapShader photo = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        float s = Math.max(w / b.getWidth(), h / b.getHeight());
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate((w - b.getWidth() * s) / 2f, (h - b.getHeight() * s) / 2f);
        photo.setLocalMatrix(m);
        LinearGradient fade = new LinearGradient(0f, h * 0.55f, 0f, h,
                new int[] {0x00000000, 0x40000000, 0xB3000000}, new float[] {0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);
        return new ComposeShader(photo, fade, PorterDuff.Mode.SRC_OVER);
    }

    /** A Compose Color of an sRGB ARGB value. */
    static long color(int argb) {
        return ((long) argb & 0xffffffffL) << 32;
    }

    /** Filled button: blue, white text. */
    public static ButtonColors filled() {
        return new ButtonColors(color(BLUE), color(0xFFFFFFFF), color(0x1F8E8E93), color(0x618E8E93));
    }

    /** Text and outlined buttons: blue text. */
    public static ButtonColors text() {
        return new ButtonColors(color(0x00000000), color(BLUE), color(0x00000000), color(0x618E8E93));
    }
}
