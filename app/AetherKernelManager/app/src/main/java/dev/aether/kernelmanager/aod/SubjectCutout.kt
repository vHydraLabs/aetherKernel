package dev.aether.kernelmanager.aod

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import java.nio.FloatBuffer

/**
 * Cuts the main subject (a person, an animal or an object) out of a photo, on
 * the phone: U²-Netp (salient object detection; Apache 2.0, Qin et al. 2020,
 * assets/u2netp.onnx, the ONNX export distributed by rembg) through ONNX
 * Runtime, on the CPU. No network.
 */
object SubjectCutout {
    private const val SIZE = 320
    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** The subject of [photo] on a transparent background, same size as [photo]. */
    fun cut(context: Context, photo: Bitmap): Bitmap {
        val mask = mask(context, photo)
        val out = Bitmap.createBitmap(photo.width, photo.height, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawBitmap(Bitmap.createScaledBitmap(mask, photo.width, photo.height, true), 0f, 0f, null)
        c.drawBitmap(photo, 0f, 0f, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) })
        return out
    }

    /** SIZE x SIZE alpha mask: opaque on the subject. */
    private fun mask(context: Context, photo: Bitmap): Bitmap {
        val small = Bitmap.createScaledBitmap(photo, SIZE, SIZE, true)
        val px = IntArray(SIZE * SIZE)
        small.getPixels(px, 0, SIZE, 0, 0, SIZE, SIZE)
        // As the model was trained: scale by the image's maximum, then ImageNet mean/std.
        var max = 1
        for (p in px) max = maxOf(max, (p shr 16) and 255, (p shr 8) and 255, p and 255)
        val input = FloatBuffer.allocate(3 * SIZE * SIZE)
        for (ch in 0 until 3) {
            val shift = 16 - 8 * ch
            for (i in px.indices) {
                val v = ((px[i] shr shift) and 255).toFloat() / max
                input.put(ch * SIZE * SIZE + i, (v - MEAN[ch]) / STD[ch])
            }
        }
        val env = OrtEnvironment.getEnvironment()
        val model = context.assets.open("u2netp.onnx").use { it.readBytes() }
        val pred = OrtSession.SessionOptions().use { opts ->
            env.createSession(model, opts).use { session ->
                OnnxTensor.createTensor(env, input, longArrayOf(1, 3, SIZE.toLong(), SIZE.toLong())).use { t ->
                    session.run(mapOf(session.inputNames.first() to t)).use { r ->
                        // First output: the fused saliency map, 1 x 1 x SIZE x SIZE.
                        val o = r[0] as OnnxTensor
                        val buf = o.floatBuffer
                        FloatArray(buf.remaining()).also { buf.get(it) }
                    }
                }
            }
        }
        val lo = pred.min()
        val hi = pred.max()
        val span = if (hi - lo > 1e-6f) hi - lo else 1f
        val alpha = IntArray(SIZE * SIZE) { i ->
            val a = ((pred[i] - lo) / span * 255f).toInt().coerceIn(0, 255)
            (a shl 24) or 0xFFFFFF
        }
        return Bitmap.createBitmap(alpha, SIZE, SIZE, Bitmap.Config.ARGB_8888)
    }
}
