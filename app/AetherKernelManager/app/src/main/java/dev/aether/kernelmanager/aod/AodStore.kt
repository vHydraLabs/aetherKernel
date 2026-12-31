package dev.aether.kernelmanager.aod

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File

/** The chosen photo and its cut-out subject, in the app's private storage. */
object AodStore {
    const val PREFS = "aod"
    const val KEY_VERSION = "version"
    private const val MAX_SIDE = 2400

    private fun photoFile(c: Context) = File(c.filesDir, "aod_photo.jpg")
    private fun subjectFile(c: Context) = File(c.filesDir, "aod_subject.png")

    fun hasPhoto(c: Context) = photoFile(c).exists() && subjectFile(c).exists()

    fun photo(c: Context): Bitmap? = photoFile(c).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
    fun subject(c: Context): Bitmap? = subjectFile(c).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Decodes [uri], cuts the subject out, saves both. Slow (about a second): call off the main thread. */
    fun process(c: Context, uri: Uri) {
        val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            val s = info.size
            val scale = minOf(1f, MAX_SIDE.toFloat() / maxOf(s.width, s.height))
            d.setTargetSize((s.width * scale).toInt(), (s.height * scale).toInt())
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }.copy(Bitmap.Config.ARGB_8888, false)
        val subject = SubjectCutout.cut(c, src)
        val tmpP = File(c.filesDir, "aod_photo.tmp")
        val tmpS = File(c.filesDir, "aod_subject.tmp")
        tmpP.outputStream().use { src.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        tmpS.outputStream().use { subject.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmpP.renameTo(photoFile(c))
        tmpS.renameTo(subjectFile(c))
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_VERSION, System.currentTimeMillis()).apply()
    }
}
