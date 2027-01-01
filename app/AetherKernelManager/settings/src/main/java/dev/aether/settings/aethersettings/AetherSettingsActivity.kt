package dev.aether.settings.aethersettings

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.aether.settings.SettingsApp
import dev.aether.kernelmanager.root.RootShell
import dev.aether.kernelmanager.ui.ios.Banner
import dev.aether.kernelmanager.ui.ios.ButtonStyle
import dev.aether.kernelmanager.ui.ios.InsetGroup
import dev.aether.kernelmanager.ui.ios.ListRow
import dev.aether.kernelmanager.ui.ios.Page
import dev.aether.kernelmanager.ui.ios.PillButton
import dev.aether.kernelmanager.ui.ios.Spinner
import dev.aether.kernelmanager.ui.theme.AetherTheme
import dev.aether.kernelmanager.ui.theme.Ios
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import dev.aether.settings.aethersettings.AetherFonts.Face
import dev.aether.settings.battery.ChargeLimit
import dev.aether.settings.net.PrivateDns
import dev.aether.settings.look.Look

/** "aetherSettings": an entry on the Settings home page (and in the app's System tab). */
class AetherSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val shell = (application as SettingsApp).shell
        setContent { AetherTheme { AetherSettingsScreen(shell) } }
    }
}

/** The face itself, from /product/fonts, to label each option; the app font when not on aetherOS. */
@Composable
private fun faceFamily(face: Face): FontFamily? = remember(face) {
    face.regular?.let { f -> runCatching { FontFamily(Font(File(AetherFonts.FONTS, f))) }.getOrNull() }
}

@Composable
private fun AetherSettingsScreen(shell: RootShell) {
    val c = Ios.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<AetherFonts.State?>(null) }
    var booted by remember { mutableStateOf<AetherFonts.State.Ready?>(null) }   // as read at start
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        val s = withContext(Dispatchers.IO) { AetherFonts.read(shell) }
        state = s
        booted = s as? AetherFonts.State.Ready
    }

    fun choose(system: Face, clock: Face) {
        if (busy) return
        busy = true
        scope.launch {
            val before = (state as? AetherFonts.State.Ready)?.clock ?: clock
            error = withContext(Dispatchers.IO) { AetherFonts.applyAll(shell, system, clock, before) }
            state = withContext(Dispatchers.IO) { AetherFonts.read(shell) }
            busy = false
        }
    }

    Page("aetherSettings", rememberScrollState(), subtitle = "Personalización de aetherOS") {
        when (val s = state) {
            null -> Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { Spinner() }
            AetherFonts.State.NoRoot ->
                Banner("Cambiar las fuentes necesita acceso root (Magisk o KernelSU).", Icons.Rounded.Info, c.orange)
            AetherFonts.State.NotAetherOS ->
                Banner("Las fuentes no están en esta versión del sistema: hace falta aetherOS 27 o más nuevo.",
                    Icons.Rounded.Info, c.orange)
            is AetherFonts.State.Ready -> {
                FaceGroup("Fuente del reloj", "El reloj grande de la pantalla de bloqueo y de la pantalla siempre encendida. Cambia al instante.",
                    AetherFonts.CLOCK_FACES, s.clock, busy) { choose(s.system, it) }
                FaceGroup("Fuente del sistema", "Menús, Ajustes y el texto de las apps que usan la fuente del sistema.",
                    AetherFonts.SYSTEM_FACES, s.system, busy) { choose(it, s.clock) }
                if (booted != null && s.system != booted?.system) {
                    Banner("La fuente del sistema cambia al reiniciar el teléfono.", Icons.Rounded.Info)
                    PillButton("Reiniciar ahora", style = ButtonStyle.Tinted, modifier = Modifier.fillMaxWidth(),
                        onClick = { scope.launch(Dispatchers.IO) { AetherFonts.reboot(shell) } })
                }
                error?.let { Banner("No se pudo guardar: $it", Icons.Rounded.Info, c.red) }
            }
        }
        LookSection(shell)
        ChargeLimitSection(shell)
        PrivateDnsSection(shell)
        HiddenAppsSection(shell)
    }
}

@Composable
private fun FaceGroup(header: String, footer: String, faces: List<Face>, current: Face, busy: Boolean, onPick: (Face) -> Unit) {
    val c = Ios.colors
    InsetGroup(header = header, footer = footer) {
        faces.forEach { face ->
            item(inset = 20.dp) {
                ListRow(
                    face.label + if (face == Face.INTER) " (predeterminada)" else "",
                    enabled = !busy,
                    onClick = { if (face != current) onPick(face) },
                    trailing = {
                        Box(Modifier.size(22.dp)) {
                            if (face == current) Icon(Icons.Rounded.Check, null, tint = c.accent)
                        }
                    },
                )
            }
        }
    }
    // Sample of each face, drawn in that face.
    faces.filter { it != Face.INTER }.forEach { face ->
        faceFamily(face)?.let { fam ->
            Text("${face.label}: 12:45 · Ajustes", fontFamily = fam, fontSize = 20.sp, color = c.secondaryLabel)
        }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val c = Ios.colors
    ListRow(label, enabled = enabled, onClick = onClick, trailing = {
        Box(Modifier.size(22.dp)) { if (checked) Icon(Icons.Rounded.Check, null, tint = c.accent) }
    })
}

/** Apariencia: blur, AMOLED shade, accent colour (Look). */
@Composable
private fun LookSection(shell: RootShell) {
    val c = Ios.colors
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<Look.State?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { state = withContext(Dispatchers.IO) { Look.read(shell) }; loaded = true }

    fun change(block: () -> String?) {
        if (busy) return
        busy = true
        scope.launch {
            error = withContext(Dispatchers.IO) { block() }
            state = withContext(Dispatchers.IO) { Look.read(shell) }
            busy = false
        }
    }

    val s = state
    if (s == null) {
        if (loaded) Banner("Cambiar la apariencia desde acá necesita acceso root (Magisk o KernelSU).", Icons.Rounded.Info, c.orange)
        return
    }
    InsetGroup(
        header = "Apariencia",
        footer = "Desenfoque: detrás de la cortina, Recientes y los diálogos. Usa algo más de batería; con el ahorro de " +
            "batería se apaga solo. Cortina AMOLED: en modo oscuro, la cortina es negra y opaca en vez de vidrio.",
    ) {
        if (s.blurSupported) item(inset = 20.dp) {
            CheckRow("Desenfoque", checked = s.blur, enabled = !busy) { change { Look.setBlur(shell, !s.blur) } }
        }
        s.amoledShade?.let { on ->
            item(inset = 20.dp) {
                CheckRow("Cortina AMOLED (modo oscuro)", checked = on, enabled = !busy) { change { Look.setAmoledShade(shell, !on) } }
            }
        }
    }
    InsetGroup(
        header = "Color de acento",
        footer = "El color de los botones, interruptores y la cortina. Automático lo toma del fondo de pantalla." +
            (if (s.accent == null) " Ahora: un color elegido en Fondo y estilo." else ""),
    ) {
        Look.Accent.entries.forEach { a ->
            item(inset = 20.dp) {
                CheckRow(a.label, checked = a == s.accent, enabled = !busy) {
                    if (a != s.accent) change { Look.setAccent(shell, a) }
                }
            }
        }
    }
    error?.let { Banner("No se pudo cambiar: $it", Icons.Rounded.Info, c.red) }
}

/** Límite de carga: the battery driver's batt_full_capacity, again at every boot. */
@Composable
private fun ChargeLimitSection(shell: RootShell) {
    val c = Ios.colors
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<ChargeLimit.State?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { state = withContext(Dispatchers.IO) { ChargeLimit.read(shell) } }

    when (val s = state) {
        null -> {}
        ChargeLimit.State.NoRoot ->
            Banner("El límite de carga necesita acceso root (Magisk o KernelSU).", Icons.Rounded.Info, c.orange)
        ChargeLimit.State.NotSupported ->
            Banner("Este kernel no tiene el control de carga de la batería (batt_full_capacity).", Icons.Rounded.Info, c.orange)
        is ChargeLimit.State.Ready -> InsetGroup(
            header = "Límite de carga",
            footer = "Deja de cargar al llegar al límite y vuelve a cargar al bajar un 2 %. Con el cargador puesto, " +
                "el teléfono funciona con la energía del cargador. Si la batería ya está por encima, baja sola hasta " +
                "el límite. Cargar menos de 100 % hace que la batería envejezca más despacio. Se mantiene al reiniciar.",
        ) {
            ChargeLimit.CHOICES.forEach { v ->
                item(inset = 20.dp) {
                    CheckRow(if (v == 0) "Sin límite (100 %)" else "$v %", checked = v == s.limit, enabled = !busy) {
                        if (v == s.limit && v == s.atBoot) return@CheckRow
                        busy = true
                        scope.launch {
                            error = withContext(Dispatchers.IO) { ChargeLimit.apply(shell, v) }
                            state = withContext(Dispatchers.IO) { ChargeLimit.read(shell) }
                            busy = false
                        }
                    }
                }
            }
        }
    }
    error?.let { Banner("No se pudo cambiar: $it", Icons.Rounded.Info, c.red) }
}

/** DNS privado: Android's Private DNS setting, with two well-known servers. */
@Composable
private fun PrivateDnsSection(shell: RootShell) {
    val c = Ios.colors
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<PrivateDns.State?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { state = withContext(Dispatchers.IO) { PrivateDns.read(shell) } }

    when (val s = state) {
        null -> {}
        PrivateDns.State.NoRoot ->
            Banner("Cambiar el DNS privado desde acá necesita root. También se puede cambiar en Ajustes, en la sección de red (DNS privado).",
                Icons.Rounded.Info, c.orange)
        is PrivateDns.State.Ready -> InsetGroup(
            header = "DNS privado",
            footer = "Cifra las consultas DNS (DNS sobre TLS) en Wi-Fi y datos móviles. Automático lo usa solo si la red " +
                "lo ofrece. AdGuard y Quad9 son servicios externos: ven qué sitios se consultan. Si una red no deja " +
                "llegar al servidor, no hay internet en esa red hasta volver a Automático." +
                (s.other?.let { " Ahora: $it (elegido en Ajustes)." } ?: ""),
        ) {
            PrivateDns.Choice.entries.forEach { choice ->
                item(inset = 20.dp) {
                    CheckRow(choice.label, checked = choice == s.choice, enabled = !busy) {
                        if (choice == s.choice) return@CheckRow
                        busy = true
                        scope.launch {
                            error = withContext(Dispatchers.IO) { PrivateDns.apply(shell, choice) }
                            state = withContext(Dispatchers.IO) { PrivateDns.read(shell) }
                            busy = false
                        }
                    }
                }
            }
        }
    }
    error?.let { Banner("No se pudo cambiar: $it", Icons.Rounded.Info, c.red) }
}

/** Ocultar apps: set the code; the hidden apps open from the Phone app with *code# and call. */
@Composable
private fun HiddenAppsSection(shell: RootShell) {
    val c = Ios.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var enabled by remember { mutableStateOf(dev.aether.settings.hidden.HiddenApps.enabled(context)) }
    var editing by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var justSet by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val H = dev.aether.settings.hidden.HiddenApps
    // A code set before *code# existed: take the role now, so *code# works.
    LaunchedEffect(enabled) {
        if (enabled) withContext(Dispatchers.IO) { H.setRole(context, shell, true) }
    }

    InsetGroup(
        header = "Privacidad",
        footer = "Las apps ocultas no aparecen en el inicio. Para verlas y abrirlas, marcá * + tu código + # " +
            "en la app Teléfono y tocá llamar: esa llamada no sale. Necesita root.",
    ) {
        item(inset = 20.dp) {
            ListRow("Ocultar apps", value = if (enabled) "Activado" else "Desactivado", chevron = !editing,
                enabled = !busy, onClick = { editing = !editing; error = null; code = "" })
        }
    }
    if (editing) {
        Text(if (enabled) "Nuevo código (de 4 a 10 números)" else "Elegí un código de 4 a 10 números",
            style = Ios.type.footnote, color = c.secondaryLabel)
        dev.aether.kernelmanager.ui.ios.SearchField(code, { v -> code = v.filter { it.isDigit() }.take(10) }, "Código")
        PillButton(if (enabled) "Cambiar código" else "Activar", enabled = !busy && code.length >= 4,
            modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    val c2 = code
                    error = withContext(Dispatchers.IO) { H.setCode(context, shell, c2) }
                    if (error == null) { enabled = true; editing = false; justSet = c2; code = "" }
                    busy = false
                }
            })
        if (enabled) PillButton("Desactivar y mostrar todas", style = ButtonStyle.Glass, enabled = !busy,
            modifier = Modifier.fillMaxWidth(), onClick = {
                busy = true
                scope.launch {
                    error = withContext(Dispatchers.IO) { H.disable(context, shell) }
                    if (error == null) { enabled = false; editing = false; justSet = null }
                    busy = false
                }
            })
    }
    justSet?.let {
        Banner("Listo. Para abrir las apps ocultas, marcá *$it# en Teléfono y tocá llamar. No se vuelve a mostrar: anotalo.",
            Icons.Rounded.Info)
    }
    error?.let { Banner(it, Icons.Rounded.Info, c.red) }
}
