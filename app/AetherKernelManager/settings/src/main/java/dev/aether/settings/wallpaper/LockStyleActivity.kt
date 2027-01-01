package dev.aether.settings.wallpaper

import dev.aether.kernelmanager.ui.ios.liquid
import android.app.WallpaperManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import dev.aether.kernelmanager.root.RootShell
import dev.aether.settings.SettingsApp
import dev.aether.settings.aethersettings.AetherFonts
import dev.aether.settings.aethersettings.AetherFonts.Face
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * aetherOS' lock screen editor, HyperOS-like: a long press on the lock screen opens
 * it (SystemUI's ACTION_SET_WALLPAPER, limited to this package by aetherOS' SystemUI
 * overlay). Swipe through the wallpapers, each shown as the lock screen with its
 * clock; pick the clock font; apply to the lock screen, the home screen or both.
 * The wallpaper needs no root (WallpaperManager, SET_WALLPAPER); the clock font
 * does (AetherFonts).
 */
class LockStyleActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        val shell = (application as SettingsApp).shell
        setContent { LockStyleScreen(shell, onDone = { finish() }) }
    }
}

/** A wallpaper of the picker: one of aetherOS' (an asset) or a photo from the gallery. */
sealed interface Wall {
    val label: String
    data class Asset(val file: String, override val label: String) : Wall
    data class Photo(val uri: Uri) : Wall { override val label get() = "Tu foto" }
}

enum class Target(val label: String, val flags: Int) {
    LOCK("Bloqueo", WallpaperManager.FLAG_LOCK),
    HOME("Inicio", WallpaperManager.FLAG_SYSTEM),
    BOTH("Ambas", WallpaperManager.FLAG_LOCK or WallpaperManager.FLAG_SYSTEM),
}

private val Panel = Color(0xFF2C2C2E)

private fun clockFile(face: Face): File = File(AetherFonts.FONTS, face.regular ?: "InterVariable.ttf")

@Composable
private fun clockFamily(face: Face): FontFamily = remember(face) {
    val f = clockFile(face)
    if (f.isFile) runCatching { FontFamily(Font(f, weight = FontWeight.Bold)) }.getOrDefault(FontFamily.Default)
    else FontFamily.Default
}

@Composable
private fun LockStyleScreen(shell: RootShell, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val walls = remember {
        mutableStateListOf<Wall>().apply {
            runCatching {
                context.assets.open("wallpapers/wallpapers.txt").bufferedReader().readLines()
                    .filter { it.isNotBlank() && !it.startsWith("#") }
                    .map { it.split('\t') }
                    .forEach { f -> add(Wall.Asset(f[0], f.getOrElse(1) { f[0] })) }
            }
        }
    }
    val pager = rememberPagerState { walls.size + 1 }       // + the gallery card
    var fonts by remember { mutableStateOf<AetherFonts.State?>(null) }
    var face by remember { mutableStateOf(Face.INTER) }
    var target by remember { mutableStateOf(Target.BOTH) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val s = withContext(Dispatchers.IO) { AetherFonts.read(shell) }
        fonts = s
        (s as? AetherFonts.State.Ready)?.let { face = it.clock }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            walls.add(Wall.Photo(uri))
            scope.launch { pager.animateScrollToPage(walls.size - 1) }
        }
    }

    fun apply() {
        if (busy) return
        busy = true
        scope.launch {
            val wall = walls.getOrNull(pager.currentPage)
            val err = withContext(Dispatchers.IO) {
                val wallErr = wall?.let { runCatching { setWallpaper(context, it, target) }.exceptionOrNull() }
                val ready = fonts as? AetherFonts.State.Ready
                val fontErr = if (ready != null && face != ready.clock) {
                    AetherFonts.applyAll(shell, ready.system, face, ready.clock)
                } else null
                when {
                    wallErr != null -> "No se pudo poner el fondo: ${wallErr.message}"
                    fontErr != null -> "No se pudo cambiar la fuente del reloj: $fontErr"
                    else -> null
                }
            }
            busy = false
            if (err != null) Toast.makeText(context, err, Toast.LENGTH_LONG).show() else onDone()
        }
    }

    var editing by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf(true) }
    BackHandler(enabled = editing) { editing = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (!editing) {
            // 1. Gallery: the lock screens as cards, the next ones peeking at the sides.
            Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Cancelar", color = Color.White, fontSize = 16.sp, modifier = Modifier.clickable { onDone() })
                    Spacer(Modifier.weight(1f))
                    Text("Más opciones", color = Color.White, fontSize = 16.sp,
                        modifier = Modifier.clickable { moreOptions(context); onDone() })
                }
                val current = walls.getOrNull(pager.currentPage)
                Text((current?.label ?: "Galería").uppercase(Locale.getDefault()), color = Color(0xFFB0B0B5),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp,
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 10.dp))
                HorizontalPager(
                    state = pager,
                    contentPadding = PaddingValues(horizontal = 56.dp),
                    pageSpacing = 14.dp,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                ) { page ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val w = walls.getOrNull(page)
                        if (w == null) GalleryCard { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                        else Box(Modifier.clickable { editing = true }) { WallCard(w, face) }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(top = 14.dp), horizontalArrangement = Arrangement.Center) {
                    repeat(walls.size + 1) { i ->
                        Box(Modifier.padding(horizontal = 4.dp).size(6.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) Color.White else Color(0xFF6E6E73)))
                    }
                }
                Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Spacer(Modifier.size(50.dp))
                    Box(
                        Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))
                            .border(1.dp, Color(0x40FFFFFF), RoundedCornerShape(50))
                            .clickable(enabled = current != null) { editing = true },
                        contentAlignment = Alignment.Center,
                    ) { Text("Personalizar", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                    Box(
                        Modifier.size(50.dp).clip(CircleShape).background(Color(0x33FFFFFF))
                            .border(1.dp, Color(0x40FFFFFF), CircleShape)
                            .clickable { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Rounded.Add, "Agregar una foto", tint = Color.White) }
                }
            }
        } else {
            // 2. Editor: the lock screen full size; the clock framed, tap it for the fonts.
            val wall = walls.getOrNull(pager.currentPage)
            if (wall != null) WallCard(wall, face, full = true, onClockClick = { sheet = !sheet })
            Row(
                Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.systemBars).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassPill("Cancelar", enabled = !busy) { editing = false }
                Spacer(Modifier.weight(1f))
                GlassPill(if (busy) "…" else "Listo", bold = true, enabled = !busy) { apply() }
            }
            if (sheet) {
                Column(
                    Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.systemBars).padding(12.dp)
                        .fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0xE61C1C1E))
                        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(32.dp)).padding(vertical = 16.dp),
                ) {
                    val canFont = fonts is AetherFonts.State.Ready
                    Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Fuente del reloj", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        Icon(Icons.Rounded.Close, "Cerrar", tint = Color(0xFFB0B0B5),
                            modifier = Modifier.size(22.dp).clickable { sheet = false })
                    }
                    if (!canFont) {
                        Text(if (fonts == null) "Leyendo…" else "Cambiar la fuente necesita root (Magisk) y aetherOS.",
                            color = Color(0xFFB0B0B5), fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 4.dp))
                    }
                    LazyRow(contentPadding = PaddingValues(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 12.dp)) {
                        items(AetherFonts.CLOCK_FACES) { f ->
                            val on = f == face
                            Column(
                                Modifier.width(74.dp).clip(RoundedCornerShape(18.dp))
                                    .background(if (on) Color(0x33FFFFFF) else Color.Transparent)
                                    .border(if (on) 1.5.dp else 0.dp, if (on) Color.White else Color.Transparent, RoundedCornerShape(18.dp))
                                    .clickable(enabled = canFont && !busy) { face = f }.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text("12", fontFamily = clockFamily(f), fontWeight = FontWeight.Bold, fontSize = 30.sp,
                                    color = if (canFont) Color.White else Color(0xFF8E8E93))
                                Text(f.label, color = Color(0xFFB0B0B5), fontSize = 11.sp, maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
                            }
                        }
                    }
                    Text("Fondo en", color = Color(0xFFB0B0B5), fontSize = 13.sp, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
                    Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(50)).background(Panel).padding(3.dp)) {
                        Target.entries.forEach { t ->
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(50))
                                    .background(if (t == target) Color(0xFF636366) else Color.Transparent)
                                    .clickable(enabled = !busy) { target = t }.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text(t.label, color = Color.White, fontSize = 14.sp) }
                        }
                    }
                }
            }
            if (busy) CircularProgressIndicator(Modifier.align(Alignment.Center).size(36.dp), color = Color.White, strokeWidth = 3.dp)
        }
    }
}

@Composable
private fun GlassPill(text: String, bold: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.liquid(RoundedCornerShape(50), dark = true).clip(RoundedCornerShape(50)).background(Color(0x40FFFFFF)).border(1.dp, Color(0x4DFFFFFF), RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 9.dp),
    ) { Text(text, color = Color.White, fontSize = 15.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal) }
}

/** One wallpaper as the lock screen: the picture, the date, the big stacked clock. */
@Composable
private fun WallCard(wall: Wall, face: Face, full: Boolean = false, onClockClick: (() -> Unit)? = null) {
    val context = LocalContext.current
    val shot by produceState<Preview?>(null, wall) {
        value = withContext(Dispatchers.IO) { runCatching { preview(context, wall) }.getOrNull() }
    }
    // Like the lock screen itself: a dark clock over a light wallpaper.
    val ink = if (shot?.light == true) Color(0xFF1C1C1E) else Color.White
    val now by produceState(Date()) {
        while (true) { value = Date(); delay(15_000) }
    }
    val family = clockFamily(face)
    val locale = Locale.getDefault()
    val date = remember(now) {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale).format(now)
            .replaceFirstChar { it.titlecase(locale) }
    }
    val is24 = DateFormat.is24HourFormat(context)
    val hours = remember(now, is24) { SimpleDateFormat(if (is24) "HH" else "hh", locale).format(now) }
    val minutes = remember(now) { SimpleDateFormat("mm", locale).format(now) }
    BoxWithConstraints(
        if (full) Modifier.fillMaxSize().background(Panel)
        else Modifier.aspectRatio(1080f / 2400f).clip(RoundedCornerShape(30.dp)).background(Panel)
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(30.dp)),
    ) {
        shot?.let { Image(it.image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        val density = LocalDensity.current
        // The phone's clock, 230 dp on a 411 dp wide screen, scaled to the card.
        val clockSize = with(density) { (maxWidth * 0.56f).toSp() }
        val dateSize = with(density) { (maxWidth * 0.045f).toSp() }
        Column(Modifier.fillMaxWidth().padding(top = maxHeight * 0.09f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(date, color = ink, fontSize = dateSize, fontWeight = FontWeight.Medium)
            val style = TextStyle(fontFamily = family, fontWeight = FontWeight.Bold, fontSize = clockSize,
                lineHeight = 0.98.em, color = ink, textAlign = TextAlign.Center)
            Column(
                (if (onClockClick != null) Modifier.padding(top = 6.dp).clip(RoundedCornerShape(24.dp))
                    .border(1.5.dp, ink.copy(alpha = 0.6f), RoundedCornerShape(24.dp)).clickable(onClick = onClockClick)
                    .padding(horizontal = 18.dp) else Modifier),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(hours, style = style)
                Text(minutes, style = style)
            }
        }
    }
}

@Composable
private fun GalleryCard(onClick: () -> Unit) {
    Box(
        Modifier.aspectRatio(1080f / 2400f).clip(RoundedCornerShape(30.dp)).background(Panel).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Rounded.AddPhotoAlternate, null, tint = Color.White, modifier = Modifier.size(40.dp))
            Spacer(Modifier.height(10.dp))
            Text("Elegir de la galería", color = Color.White, fontSize = 15.sp)
            Spacer(Modifier.width(1.dp))
        }
    }
}

private class Preview(val image: ImageBitmap, val light: Boolean)

/** A small copy for the card, and whether the clock's part of it (the top) is light. */
private fun preview(context: android.content.Context, wall: Wall): Preview {
    val source = when (wall) {
        is Wall.Asset -> ImageDecoder.createSource(context.assets, "wallpapers/${wall.file}")
        is Wall.Photo -> ImageDecoder.createSource(context.contentResolver, wall.uri)
    }
    val bitmap = ImageDecoder.decodeBitmap(source) { d, info, _ ->
        val scale = maxOf(1, minOf(info.size.width / 540, info.size.height / 1200))
        d.setTargetSampleSize(scale)
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    }
    return Preview(bitmap.asImageBitmap(), topIsLight(bitmap))
}

/** Mean luminance of the top 45 % (date and clock) above 0.7, the threshold of Android's WallpaperColors for dark text. */
internal fun topIsLight(b: Bitmap): Boolean {
    val small = Bitmap.createScaledBitmap(b, 9, 20, true)
    var sum = 0.0; var n = 0
    for (y in 0 until 9) for (x in 0 until 9) {
        val c = small.getPixel(x, y)
        sum += (0.2126 * (c shr 16 and 255) + 0.7152 * (c shr 8 and 255) + 0.0722 * (c and 255)) / 255; n++
    }
    return sum / n > 0.7
}

/** Sets the wallpaper: aetherOS' as they are (made for the screen), a photo cropped to the screen. */
private fun setWallpaper(context: android.content.Context, wall: Wall, target: Target) {
    val wm = WallpaperManager.getInstance(context)
    when (wall) {
        is Wall.Asset -> context.assets.open("wallpapers/${wall.file}").use { wm.setStream(it, null, true, target.flags) }
        is Wall.Photo -> {
            val bounds = (context.getSystemService(WindowManager::class.java)).maximumWindowMetrics.bounds
            val sw = bounds.width(); val sh = bounds.height()
            val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, wall.uri)) { d, info, _ ->
                // No more than twice the screen: enough for the parallax, not a 50 MP bitmap.
                val f = maxOf(1, minOf(info.size.width / (sw * 2).coerceAtLeast(1), info.size.height / (sh * 2).coerceAtLeast(1)))
                d.setTargetSampleSize(f)
                d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            val cropped = centreCrop(full, sw.toFloat() / sh)
            wm.setBitmap(cropped, null, true, target.flags)
        }
    }
}

internal fun centreCrop(b: Bitmap, aspect: Float): Bitmap {
    val w = b.width; val h = b.height
    return if (w.toFloat() / h > aspect) {
        val nw = (h * aspect).toInt().coerceIn(1, w)
        Bitmap.createBitmap(b, (w - nw) / 2, 0, nw, h)
    } else {
        val nh = (w / aspect).toInt().coerceIn(1, h)
        Bitmap.createBitmap(b, 0, (h - nh) / 2, w, nh)
    }
}

/** Android's own Wallpaper & style (shortcuts, colours, clock size): LineageOS' ThemePicker. */
private fun moreOptions(context: android.content.Context) {
    val i = Intent(Intent.ACTION_SET_WALLPAPER).setPackage("com.android.wallpaper").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(i) }
        .onFailure { Toast.makeText(context, "Fondo y estilo no está en este sistema", Toast.LENGTH_SHORT).show() }
}
