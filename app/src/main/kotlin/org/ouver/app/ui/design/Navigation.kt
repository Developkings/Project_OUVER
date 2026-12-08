package org.ouver.app.ui.design

import androidx.annotation.StringRes
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.ouver.app.R

/** The main places of the app. Settings sits apart: top right on phones, bottom of the rail. */
enum class Destination(val icon: ImageVector, @StringRes val label: Int, val wearer: Boolean = false) {
    CAPTIONS(OuverIcons.Captions, R.string.nav_captions),
    DICTIONARY(OuverIcons.Dictionary, R.string.nav_dictionary),
    TRAINER(OuverIcons.Trainer, R.string.nav_trainer),
    DEVICES(OuverIcons.Devices, R.string.nav_devices),
    SETTINGS(OuverIcons.Settings, R.string.nav_settings);

    companion object {
        val tabs = listOf(CAPTIONS, DICTIONARY, TRAINER, DEVICES)
    }
}

private val Pill = RoundedCornerShape(percent = 50)
private val TealFill = Brush.verticalGradient(listOf(OuverColor.TealLight, OuverColor.Teal2))
private val AmberFill = Brush.verticalGradient(listOf(OuverColor.AmberLight, OuverColor.Amber2))

/**
 * Speak is the wearer's own action: amber only while it is the selected tab (user, M13a-2). Tabs
 * that are not selected are all grey, so none reads as active.
 */
private fun Destination.fill(): Brush = if (wearer) AmberFill else TealFill

private fun Destination.tint(on: Boolean): Color = when {
    on && wearer -> OuverColor.AmberInk
    on -> OuverColor.TealInk
    else -> OuverColor.Text2
}

/** Phone portrait and tablet portrait: a floating pill; the selected tab shows its name. */
@Composable
fun PillNav(selected: Destination, onSelect: (Destination) -> Unit, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    Row(
        modifier
            .widthIn(max = Size.ContentMax)
            .fillMaxWidth()
            .shadow(Size.Float, Pill, ambientColor = OuverColor.Shadow, spotColor = OuverColor.Shadow)
            .height(Size.PillNavHeight)
            .clip(Pill)
            .background(OuverColor.NavFill)
            .padding(horizontal = Space.S2),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Destination.tabs.forEach { d ->
            val on = d == selected
            val label = stringResource(d.label)
            val tint = d.tint(on)
            Row(
                Modifier
                    // The other tabs are measured first and keep their 48 dp; the named tab takes the rest.
                    .then(if (on) Modifier.weight(1f, fill = false) else Modifier)
                    .height(Size.Hit)
                    .widthIn(min = Size.Hit)
                    .clip(Pill)
                    .background(if (on) d.fill() else Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .selectable(on, role = Role.Tab, onClick = { onSelect(d) })
                    .semantics { contentDescription = label }
                    .animateContentSize(motion.tween(MotionToken.Medium))
                    // The named tab uses the smaller inset, so "Dictionary" and "Wörterbuch" fit at 360 dp.
                    .padding(horizontal = if (on) Space.S2 else Space.S3),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(d.icon, null, tint = tint, modifier = Modifier.size(Size.IconLarge))
                if (on) PillLabel(label, tint)
            }
        }
    }
}

/**
 * The selected tab's name, shown only when the whole name fits; otherwise the tab is its tinted
 * fill and icon, and the page header names the screen (user, M13a-4). The name is never cut or wrapped.
 * The gap before the name is part of it, so an icon-only tab stays centred.
 */
@Composable
private fun PillLabel(label: String, color: Color) {
    Layout({ NoWrapText(label, OuverType.NavLabel, Modifier.padding(start = Space.S2), color = color) }) { measurables, c ->
        val text = measurables.first()
        if (text.maxIntrinsicWidth(c.maxHeight) > c.maxWidth) {
            layout(0, 0) {}
        } else {
            val placed = text.measure(c.copy(minWidth = 0))
            layout(placed.width, placed.height) { placed.place(0, 0) }
        }
    }
}

/** Landscape: a side rail with the mark on top and settings at the bottom. Every tab shows its name. */
@Composable
fun NavRail(selected: Destination, onSelect: (Destination) -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    // The labelled rail grows to its widest name, up to a cap (M13a-5: at font 2.0 «Einstellungen»
    // and «Dictionary» were cut in a fixed 96 dp rail on every tablet-land screen); past the cap a
    // name wraps. Every English name fits 96 dp at font 1.0, so the rail keeps its width there.
    Column(
        modifier
            .then(
                if (compact) Modifier.width(Size.Hit + Space.S4)
                else Modifier.widthIn(min = Size.RailWidth, max = Size.RailWidthMax).width(IntrinsicSize.Max),
            )
            .fillMaxHeight()
            .shadow(Size.Float, RoundedCornerShape(Radius.XL), ambientColor = OuverColor.Shadow, spotColor = OuverColor.Shadow)
            .clip(RoundedCornerShape(Radius.XL))
            .background(OuverColor.RailFill)
            // A phone in landscape is about 290 dp tall inside its insets: the six 48 dp items fit
            // only with no gaps (M13a-2: Settings was squeezed to 12 dp).
            .padding(vertical = if (compact) Space.None else Space.S4),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) Space.None else Space.S1),
    ) {
        if (!compact) Icon(OuverIcons.Logo, null, tint = OuverColor.Teal, modifier = Modifier.size(Size.DevIcon).padding(bottom = Space.S2))
        Destination.tabs.forEach { RailItem(it, it == selected, onSelect, compact) }
        Spacer(Modifier.weight(1f))
        RailItem(Destination.SETTINGS, selected == Destination.SETTINGS, onSelect, compact)
    }
}

@Composable
private fun RailItem(d: Destination, on: Boolean, onSelect: (Destination) -> Unit, compact: Boolean) {
    val motion = LocalMotion.current
    val glow by animateFloatAsState(if (on) 1f else 0f, motion.tween(MotionToken.Medium), label = "rail")
    val tint = d.tint(on)
    val (light, deep) = if (d.wearer) OuverColor.AmberLight to OuverColor.Amber2 else OuverColor.TealLight to OuverColor.Teal2
    val label = stringResource(d.label)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Size.Hit)
            .selectable(on, interactionSource = remember { MutableInteractionSource() }, indication = null, role = Role.Tab, onClick = { onSelect(d) })
            .then(if (compact) Modifier.semantics { contentDescription = label } else Modifier)
            .padding(vertical = Space.S1),
        verticalArrangement = Arrangement.spacedBy(Space.S1, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(Size.RailIndicatorWidth, Size.RailIndicatorHeight)
                .clip(Pill)
                .background(Brush.verticalGradient(listOf(light.copy(alpha = glow), deep.copy(alpha = glow)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(d.icon, null, tint = tint, modifier = Modifier.size(Size.IconLarge))
        }
        if (!compact) LabelText(label, OuverType.RailLabel, Modifier.padding(horizontal = Space.S2), color = if (on) OuverColor.Text1 else OuverColor.Text2)
    }
}

/** A sub-page header: back arrow and title. */
@Composable
fun BackHeader(title: String, backLabel: String, onBack: () -> Unit, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().heightIn(min = Size.Hit + Space.S4), verticalAlignment = Alignment.CenterVertically) {
        OuverIconButton(OuverIcons.Back, backLabel, onBack, tint = OuverColor.Text1)
        HGap(Space.S1)
        if (trailing == null) {
            TitleText(title, OuverType.StateTitle)
        } else {
            // A page title can be a taught word of any length: it is cut, never pushed under the action.
            TruncatedText(title, OuverType.StateTitle, maxLines = 1, modifier = Modifier.weight(1f))
            trailing()
        }
    }
}
