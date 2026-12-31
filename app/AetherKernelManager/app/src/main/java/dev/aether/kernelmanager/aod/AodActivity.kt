package dev.aether.kernelmanager.aod

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.ButtonStyle
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PillButton
import dev.aether.kernelmanager.ui.ios.Spinner
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Choose the photo for the AOD subject wallpaper, see the cut-out, set it. */
class AodActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AetherTheme { AodScreen() } }
    }
}

@Composable
private fun AodScreen() {
    val c = Ios.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Bitmap?>(null) }
    var subject by remember { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var version by remember { mutableIntStateOf(0) }

    LaunchedEffect(version) {
        withContext(Dispatchers.IO) {
            val p = AodStore.photo(context)
            val s = AodStore.subject(context)
            photo = p; subject = s
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true; error = null
        scope.launch {
            val e = withContext(Dispatchers.Default) {
                runCatching { AodStore.process(context, uri) }.exceptionOrNull()
            }
            error = e?.let { "No se pudo procesar la foto: ${it.message ?: it.javaClass.simpleName}" }
            busy = false
            version++
        }
    }

    Page("AOD con sujeto", rememberScrollState(),
        subtitle = "En la pantalla siempre encendida se ve solo el sujeto de tu foto") {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Preview("Pantalla de bloqueo", photo, dim = false, Modifier.weight(1f))
            Preview("AOD", subject, dim = true, Modifier.weight(1f))
        }
        if (busy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Spinner()
            Text("Recortando el sujeto en el teléfono…", style = Ios.type.subheadline, color = c.secondaryLabel)
        }
        error?.let { Banner(it, Icons.Rounded.Info, c.red) }
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PillButton("Elegir foto", enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            })
            PillButton("Usar como fondo", enabled = !busy && subject != null, style = ButtonStyle.Tinted,
                modifier = Modifier.fillMaxWidth(), onClick = {
                    context.startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
                        WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        ComponentName(context, SubjectWallpaperService::class.java)))
                })
            PillButton("Activar pantalla siempre encendida", style = ButtonStyle.Glass,
                modifier = Modifier.fillMaxWidth(), onClick = {
                    context.startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
                })
        }
        Banner("El recorte se hace en el teléfono, sin internet. Para verlo, el fondo tiene que estar puesto " +
            "en la pantalla de bloqueo y la pantalla siempre encendida activada (Ajustes > Pantalla > " +
            "Pantalla de bloqueo).", Icons.Rounded.Info)
    }
}

@Composable
private fun Preview(label: String, image: Bitmap?, dim: Boolean, modifier: Modifier) {
    val c = Ios.colors
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(9f / 19.5f).clip(RoundedCornerShape(22.dp)).background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (image != null) Image(
                image.asImageBitmap(), label, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().aspectRatio(9f / 19.5f),
                colorFilter = if (dim) ColorFilter.colorMatrix(ColorMatrix().apply {
                    setToSaturation(0.75f)
                    timesAssign(ColorMatrix().apply { setToScale(0.55f, 0.55f, 0.55f, 1f) })
                }) else null,
            ) else Text("Sin foto", style = Ios.type.footnote, color = Color.White.copy(alpha = 0.6f))
        }
        Text(label, style = Ios.type.footnote, color = c.secondaryLabel)
    }
}
