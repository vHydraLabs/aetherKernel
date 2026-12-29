package dev.aether.kernelmanager.ui.ios

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.aether.kernelmanager.ui.theme.Ios
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class TabItem(val title: String, val icon: ImageVector)

private val NavBarHeight = 44.dp

/**
 * App frame: pages scroll under a glass top bar (it appears once the large
 * title has scrolled away) and a floating glass tab bar that shrinks to the
 * selected tab while scrolling down and expands again on the way back up.
 */
@Composable
fun AetherShell(
    tabs: List<TabItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    busy: Boolean,
    toast: String?,
    onToastShown: () -> Unit,
    glassTint: Float,
    page: @Composable (index: Int, scroll: ScrollState) -> Unit,
) {
    val c = Ios.colors
    val haze = rememberHazeState()
    val scrolls = tabs.map { rememberScrollState() }
    var minimized by remember { mutableStateOf(false) }

    LaunchedEffect(selected) {
        minimized = false
        var last = scrolls[selected].value
        var run = 0
        snapshotFlow { scrolls[selected].value }.collect { v ->
            val d = v - last; last = v
            run = if ((d > 0) == (run > 0)) run + d else d
            if (run > 60 && v > 160) minimized = true
            if (run < -60 || v < 40) minimized = false
        }
    }

    CompositionLocalProvider(LocalHaze provides haze, LocalGlassTint provides glassTint) {
        Box(Modifier.fillMaxSize().background(c.background)) {
            AnimatedContent(
                targetState = selected,
                transitionSpec = { (fadeIn(tween(220)) + scaleIn(Motion.gentle(), initialScale = 0.985f)) togetherWith fadeOut(tween(120)) },
                modifier = Modifier.fillMaxSize().hazeSource(haze),
                label = "tab",
            ) { i -> page(i, scrolls[i]) }

            TopBar(tabs[selected].title, scrolls[selected], busy)

            TabBar(
                tabs, selected, minimized,
                onSelect = { if (it == selected) minimized = false else onSelect(it) },
                modifier = Modifier.align(Alignment.BottomStart),
            )

            Toast(toast, onToastShown, Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun TopBar(title: String, scroll: ScrollState, busy: Boolean) {
    val c = Ios.colors
    val density = LocalDensity.current
    val start = with(density) { 28.dp.toPx() }
    val span = with(density) { 22.dp.toPx() }
    val f = ((scroll.value - start) / span).coerceIn(0f, 1f)
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Box(Modifier.fillMaxWidth().height(top + NavBarHeight)) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = f }.glass(RectangleShape))
        Row(
            Modifier.fillMaxWidth().padding(top = top).height(NavBarHeight).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Spacer(Modifier.size(24.dp))
            Text(title, style = Ios.type.headline, color = c.label, textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).graphicsLayer { alpha = f })
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { if (busy) Spinner() }
        }
    }
}

/** A scrolling page with an iOS large title. */
@Composable
fun Page(title: String, scroll: ScrollState, subtitle: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Ios.colors
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(Modifier.fillMaxSize().verticalScroll(scroll), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(top = top + NavBarHeight, bottom = bottom + 112.dp)) {
            Text(title, style = Ios.type.largeTitle, color = c.label, modifier = Modifier.padding(horizontal = 20.dp))
            if (subtitle != null) Text(subtitle, style = Ios.type.subheadline, color = c.secondaryLabel,
                modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(18.dp))
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) { content() }
        }
    }
}

@Composable
private fun TabBar(tabs: List<TabItem>, selected: Int, minimized: Boolean, onSelect: (Int) -> Unit, modifier: Modifier) {
    val c = Ios.colors
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    AnimatedContent(
        targetState = minimized,
        transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) { _, _ -> Motion.bouncy() } },
        modifier = modifier.padding(start = 20.dp, end = 20.dp, bottom = bottom + 10.dp),
        label = "tabbar",
    ) { mini ->
        if (mini) {
            Box(
                Modifier.size(58.dp).glass(CircleShape, elevation = 10.dp).pressable(scaleTo = 0.9f) { onSelect(selected) },
                contentAlignment = Alignment.Center,
            ) { Icon(tabs[selected].icon, tabs[selected].title, tint = c.accent, modifier = Modifier.size(26.dp)) }
        } else {
            BoxWithConstraints(
                Modifier.fillMaxWidth().widthIn(max = 560.dp).height(64.dp).glass(CircleShape, elevation = 10.dp).padding(5.dp),
            ) {
                val w = maxWidth / tabs.size
                val x by animateDpAsState(w * selected, Motion.bouncy(), label = "pill")
                Box(Modifier.offset(x = x).width(w).fillMaxHeight().clip(CircleShape).background(c.fill))
                Row(Modifier.fillMaxSize()) {
                    tabs.forEachIndexed { i, t ->
                        val on = i == selected
                        Column(
                            Modifier.width(w).fillMaxHeight().pressable(scaleTo = 0.9f) { onSelect(i) },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(t.icon, null, tint = if (on) c.accent else c.label, modifier = Modifier.size(24.dp))
                            Text(t.title, style = Ios.type.caption2, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (on) c.accent else c.label, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Toast(message: String?, onShown: () -> Unit, modifier: Modifier) {
    var shown by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(message) {
        if (message != null) { shown = message; delay(2800); shown = null; delay(300); onShown() }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    AnimatedVisibility(
        visible = shown != null,
        enter = slideInVertically(Motion.bouncy()) { -it * 2 } + fadeIn(tween(150)),
        exit = slideOutVertically(Motion.smooth()) { -it * 2 } + fadeOut(tween(150)),
        modifier = modifier.padding(top = top + 6.dp, start = 24.dp, end = 24.dp),
    ) {
        Box(
            Modifier.widthIn(max = 520.dp).glass(RoundedCornerShape(26.dp), elevation = 12.dp).padding(horizontal = 20.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center,
        ) { Text(shown.orEmpty(), style = Ios.type.subheadline, fontWeight = FontWeight.Medium, color = Ios.colors.label, textAlign = TextAlign.Center) }
    }
}

/** Centered alert with capsule buttons that pops in like iOS alerts. */
@Composable
fun IosAlert(
    title: String,
    message: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    cancel: String = "Cancel",
) {
    val c = Ios.colors
    val scale = remember { Animatable(1.12f) }
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { scale.animateTo(1f, Motion.bouncy()) }
        alpha.animateTo(1f, tween(160))
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .width(300.dp)
                .graphicsLayer { scaleX = scale.value; scaleY = scale.value; this.alpha = alpha.value }
                .clip(RoundedCornerShape(34.dp))
                .background(c.elevated)
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = Ios.type.headline, color = c.label, textAlign = TextAlign.Center)
            Text(message, style = Ios.type.footnote, color = c.label, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(cancel, onDismiss, Modifier.weight(1f), style = ButtonStyle.Glass)
                PillButton(confirm, { onDismiss(); onConfirm() }, Modifier.weight(1f),
                    style = if (destructive) ButtonStyle.Destructive else ButtonStyle.Prominent)
            }
        }
    }
}
