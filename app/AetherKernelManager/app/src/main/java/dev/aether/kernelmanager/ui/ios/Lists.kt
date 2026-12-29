package dev.aether.kernelmanager.ui.ios

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.aether.kernelmanager.ui.theme.Ios

val GroupShape = RoundedCornerShape(26.dp)

class GroupScope {
    internal val items = ArrayList<Pair<Dp, @Composable () -> Unit>>()
    /** One row. [inset] is where its separator starts (wider when the row has an icon). */
    fun item(inset: Dp = 16.dp, content: @Composable () -> Unit) { items += inset to content }
}

/** iOS inset grouped section: optional header and footer, rows with inset separators. */
@Composable
fun InsetGroup(header: String? = null, footer: String? = null, modifier: Modifier = Modifier, build: GroupScope.() -> Unit) {
    val c = Ios.colors
    val rows = GroupScope().apply(build).items
    Column(modifier.fillMaxWidth()) {
        if (header != null) Text(header, style = Ios.type.headline, color = c.label,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp))
        if (rows.isNotEmpty()) Column(
            Modifier.fillMaxWidth().clip(GroupShape).background(c.group).animateContentSize(Motion.gentle()),
        ) {
            rows.forEachIndexed { i, (inset, row) ->
                row()
                if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = inset), thickness = 0.5.dp, color = c.separator)
            }
        }
        if (footer != null) Text(footer, style = Ios.type.footnote, color = c.secondaryLabel,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp))
    }
}

/** Settings-style rounded-square icon. */
@Composable
fun IconBadge(icon: ImageVector, color: Color, size: Dp = 30.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.24f)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(size * 0.64f))
    }
}

/** Badge inset for separators: 16 + 30 + 12. */
val BadgeInset = 58.dp

@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    value: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconColor: Color = Ios.colors.accent,
    titleColor: Color = Ios.colors.label,
    chevron: Boolean = false,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Ios.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    Row(
        modifier
            .fillMaxWidth()
            .background(if (pressed && onClick != null) c.groupPressed else Color.Transparent)
            .then(if (onClick != null) Modifier.clickable(source, null, enabled = enabled, onClick = onClick) else Modifier)
            .heightIn(min = 52.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) { IconBadge(icon, if (enabled) iconColor else c.gray); Spacer(Modifier.width(12.dp)) }
        Column(Modifier.weight(1f)) {
            Text(title, style = Ios.type.body, color = if (enabled) titleColor else c.tertiaryLabel)
            if (subtitle != null) Text(subtitle, style = Ios.type.footnote, color = c.secondaryLabel)
        }
        // Like iOS value cells: the value hugs the trailing edge at its own width, the title takes the rest.
        if (value != null) Text(value, style = Ios.type.body, color = c.secondaryLabel, textAlign = TextAlign.End,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp).widthIn(max = 220.dp))
        if (trailing != null) { Spacer(Modifier.width(10.dp)); trailing() }
        if (chevron) Icon(Icons.Rounded.ChevronRight, null, tint = c.tertiaryLabel, modifier = Modifier.padding(start = 4.dp).size(22.dp))
    }
}

/** Row with a value that opens an iOS-style pop-up menu of [options]. */
@Composable
fun PickerRow(
    title: String,
    options: List<String>,
    selected: String?,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    icon: ImageVector? = null,
    iconColor: Color = Ios.colors.accent,
    describe: (String) -> String? = { null },
) {
    val c = Ios.colors
    var open by remember { mutableStateOf(false) }
    Box {
        ListRow(
            title, icon = icon, iconColor = iconColor, enabled = enabled && options.isNotEmpty(),
            onClick = { open = true },
            trailing = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected ?: "—", style = Ios.type.body, color = if (enabled) c.accent else c.tertiaryLabel)
                    Icon(Icons.Rounded.UnfoldMore, null, tint = if (enabled) c.accent else c.tertiaryLabel, modifier = Modifier.size(18.dp))
                }
            },
        )
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            shape = RoundedCornerShape(22.dp), containerColor = c.elevated,
        ) {
            options.forEach { o ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(o, style = Ios.type.body, color = c.label)
                            describe(o)?.let { Text(it, style = Ios.type.footnote, color = c.secondaryLabel) }
                        }
                    },
                    leadingIcon = { Box(Modifier.size(20.dp)) { if (o == selected) Icon(Icons.Rounded.Check, null, tint = c.label) } },
                    onClick = { open = false; if (o != selected) onSelect(o) },
                )
            }
        }
    }
}

/** Free-form content inside a group, padded like a row. */
@Composable
fun GroupContent(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

/** Callout for read-only states and safety notes. */
@Composable
fun Banner(text: String, icon: ImageVector, color: Color = Ios.colors.accent) {
    val c = Ios.colors
    Row(
        Modifier.fillMaxWidth().clip(GroupShape).background(color.copy(alpha = if (c.dark) 0.18f else 0.12f)).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = color, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, style = Ios.type.subheadline, color = c.label)
    }
}

@Composable
fun SearchField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val c = Ios.colors
    Row(
        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(20.dp)).background(c.fill).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Search, null, tint = c.secondaryLabel, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f)) {
            if (value.isEmpty()) Text(placeholder, style = Ios.type.body, color = c.secondaryLabel)
            BasicTextField(value, onValueChange, singleLine = true, textStyle = Ios.type.body.copy(color = c.label),
                cursorBrush = SolidColor(c.accent), modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Big tabular number with a small caption, for dashboard tiles. */
@Composable
fun Metric(label: String, value: String, color: Color = Ios.colors.label) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = Ios.type.headline, fontWeight = FontWeight.Bold, color = color)
        Text(label, style = Ios.type.caption, color = Ios.colors.secondaryLabel)
    }
}
