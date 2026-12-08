package org.ouver.app.ui.design

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.ripple
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp

private val Pill = RoundedCornerShape(percent = 50)

/** Scales a control down while it is pressed. Nothing moves when motion is reduced. */
@Composable
fun Modifier.pressScale(interaction: MutableInteractionSource, round: Boolean = false): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalMotion.current
    val scale by animateFloatAsState(motion.pressScale(pressed, round), motion.tween(MotionToken.Short), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

/** Teal for the app's own controls, amber for what the wearer says, ghost for secondary actions, danger for deleting. */
enum class ButtonKind { TEAL, AMBER, GHOST, LINE_AMBER, DANGER, LINE_DANGER }

private fun ButtonKind.fill(): Brush = when (this) {
    ButtonKind.TEAL -> Brush.verticalGradient(listOf(OuverColor.TealLight, OuverColor.Teal2))
    ButtonKind.AMBER -> Brush.verticalGradient(listOf(OuverColor.AmberLight, OuverColor.Amber2))
    ButtonKind.GHOST -> Brush.verticalGradient(listOf(OuverColor.GhostFill, OuverColor.GhostFill))
    ButtonKind.LINE_AMBER -> Brush.verticalGradient(listOf(OuverColor.Amber.copy(alpha = OuverTint.AmberFill), OuverColor.Amber.copy(alpha = OuverTint.AmberFill)))
    ButtonKind.DANGER -> Brush.verticalGradient(listOf(OuverColor.Danger, OuverColor.Danger))
    ButtonKind.LINE_DANGER -> Brush.verticalGradient(listOf(OuverColor.Danger.copy(alpha = OuverTint.AmberFill), OuverColor.Danger.copy(alpha = OuverTint.AmberFill)))
}

private fun ButtonKind.content(): Color = when (this) {
    ButtonKind.TEAL -> OuverColor.TealInk
    ButtonKind.AMBER -> OuverColor.AmberInk
    ButtonKind.GHOST -> OuverColor.Text1
    ButtonKind.LINE_AMBER -> OuverColor.Amber
    ButtonKind.DANGER -> OuverColor.Ink0
    ButtonKind.LINE_DANGER -> OuverColor.Danger
}

private fun ButtonKind.border(): Pair<Dp, Color>? = when (this) {
    ButtonKind.GHOST -> Size.Stroke to OuverColor.Line2
    ButtonKind.LINE_AMBER -> Size.StrokeBold to OuverColor.Amber.copy(alpha = OuverTint.AmberLine)
    ButtonKind.LINE_DANGER -> Size.Stroke to OuverColor.Danger.copy(alpha = OuverTint.AmberLine)
    else -> null
}

private fun ButtonKind.glow(): Color? = when (this) {
    ButtonKind.TEAL -> OuverColor.Teal
    ButtonKind.AMBER -> OuverColor.Amber2
    else -> null
}

/** A pill button: 48 dp high, label on one line, optional leading icon. */
@Composable
fun OuverButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    kind: ButtonKind = ButtonKind.TEAL,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    /** The one main action of a screen, such as "Say it": taller, with a larger label. */
    height: Dp = Size.Hit,
) {
    val interaction = remember { MutableInteractionSource() }
    val glow = kind.glow()
    // At a large system font a long label wraps (LabelText), so the button grows from its height
    // instead of cutting it; the corners keep the pill's radius, so a one-line button looks the
    // same (M13a-4b). The default font keeps the fixed height and one line.
    val large = largeFont()
    val shape = if (large) RoundedCornerShape(height / 2) else Pill
    Row(
        modifier = modifier
            .pressScale(interaction)
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .then(if (glow != null && enabled) Modifier.shadow(Size.Glow, shape, ambientColor = glow, spotColor = glow) else Modifier)
            .then(if (large) Modifier.heightIn(min = height) else Modifier.height(height))
            .clip(shape)
            .background(kind.fill())
            .then(kind.border()?.let { (w, c) -> Modifier.border(w, c, shape) } ?: Modifier)
            .clickable(interaction, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Size.ButtonPadding)
            .then(if (large) Modifier.padding(vertical = Space.S1) else Modifier),
        horizontalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = kind.content()
        val big = height > Size.Hit
        if (icon != null) Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(if (big) Size.IconLarge else Size.Icon))
        LabelText(label, if (big) OuverType.LabelLarge else OuverType.Label, color = color)
    }
}

/** A 48 dp round icon button. [soft] gives it a filled circle. */
@Composable
fun OuverIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    soft: Boolean = false,
    enabled: Boolean = true,
    tint: Color = OuverColor.Text2,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .pressScale(interaction, round = true)
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .size(Size.Hit)
            .clip(CircleShape)
            .then(if (soft) Modifier.background(OuverColor.SoftFill).border(Size.Stroke, OuverColor.Line, CircleShape) else Modifier)
            .clickable(interaction, ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(Size.IconLarge))
    }
}

/**
 * A source or mode shown by its icon alone, its colour giving the state: teal while on, in use or
 * connected, amber while off or not connected (user, M13a-5: the Captions chips on a phone in
 * portrait took three lines at a large font). Screen readers get [label] and [state]. Without
 * [onClick] it is a status mark, not a button.
 */
@Composable
fun StateIconButton(icon: ImageVector, label: String, on: Boolean, modifier: Modifier = Modifier, state: String? = null, onClick: (() -> Unit)? = null) {
    val interaction = remember { MutableInteractionSource() }
    val tone = if (on) OuverColor.Teal else OuverColor.Amber
    Box(
        modifier = modifier
            .then(if (onClick != null) Modifier.pressScale(interaction, round = true) else Modifier)
            .size(Size.Hit)
            .clip(CircleShape)
            .background(tone.copy(alpha = OuverTint.Tag))
            .border(Size.Stroke, tone.copy(alpha = OuverTint.AmberLine), CircleShape)
            .then(if (onClick != null) Modifier.clickable(interaction, ripple(), role = Role.Button, onClick = onClick) else Modifier)
            .semantics {
                contentDescription = label
                if (state != null) stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tone, modifier = Modifier.size(Size.IconLarge))
    }
}

/** The big round controls of the captions dock. */
enum class RoundKind { MAIN, SPEAK, WARN }

/** A round action with its label underneath; the label is part of the touch target. */
@Composable
fun RoundAction(
    kind: RoundKind,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val diameter = if (kind == RoundKind.MAIN) Size.RoundMain else Size.Round
    val labelColor = when (kind) {
        RoundKind.MAIN -> OuverColor.Text1
        else -> OuverColor.Amber
    }
    Column(
        modifier = modifier
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        RoundFace(kind, icon, Modifier.pressScale(interaction, round = true).size(diameter), rings = true)
        // Wraps at a large font, where «Avertissement» left «Parler» 38 dp (M13a-4b).
        LabelText(label, OuverType.LabelSmall, color = labelColor)
    }
}

/**
 * A round control without a label, named for screen readers by [label] (M13a-5: Pause, Warning and
 * Speak beside the captions). [onLongClick] is a second action, such as editing the warning; its
 * name [longLabel] is read aloud with it. At least [Size.Hit], so it is a full touch target.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RoundIcon(
    kind: RoundKind,
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    diameter: Dp = Size.Hit,
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    longLabel: String? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    RoundFace(
        kind,
        icon,
        modifier
            .pressScale(interaction, round = true)
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .size(diameter.coerceAtLeast(Size.Hit))
            .combinedClickable(
                interaction,
                ripple(bounded = false),
                enabled = enabled,
                role = Role.Button,
                onLongClickLabel = longLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .semantics { contentDescription = label },
        rings = false,
        glow = enabled,
    )
}

/**
 * The face of a round control in its [kind]'s colours. [rings] adds the main control's halo. [glow] off drops
 * the shadow: a dimmed control draws in an alpha layer that cut its glow square (M13a-5).
 */
@Composable
private fun RoundFace(kind: RoundKind, icon: ImageVector, circle: Modifier, rings: Boolean, glow: Boolean = true) {
    val body = when (kind) {
        RoundKind.MAIN -> (if (rings) {
            circle
                .background(OuverColor.Teal.copy(alpha = OuverTint.RingOuter), CircleShape)
                .padding(Size.RingInner / 2)
                .background(OuverColor.Teal.copy(alpha = OuverTint.Ring), CircleShape)
                .padding(Size.RingInner / 2)
        } else circle)
            .then(if (glow) Modifier.shadow(Size.Float, CircleShape, ambientColor = OuverColor.Teal, spotColor = OuverColor.Teal) else Modifier)
            .background(Brush.radialGradient(listOf(OuverColor.TealGlow, OuverColor.Teal2)), CircleShape)
        RoundKind.SPEAK -> circle
            .then(if (glow) Modifier.shadow(Size.Glow, CircleShape, ambientColor = OuverColor.Amber2, spotColor = OuverColor.Amber2) else Modifier)
            .background(Brush.verticalGradient(listOf(OuverColor.AmberLight, OuverColor.Amber2)), CircleShape)
        RoundKind.WARN -> circle
            .background(OuverColor.Amber.copy(alpha = OuverTint.AmberFill), CircleShape)
            .border(Size.StrokeBold, OuverColor.Amber.copy(alpha = OuverTint.AmberLine), CircleShape)
    }
    val tint = when (kind) {
        RoundKind.MAIN -> OuverColor.TealInk
        RoundKind.SPEAK -> OuverColor.AmberInk
        RoundKind.WARN -> OuverColor.Amber
    }
    Box(body, contentAlignment = Alignment.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(Size.IconLarge))
    }
}

/**
 * A status chip: 36 dp to look at, 48 dp to touch when it does something. [active] marks a mode that
 * is on (amber, like "Call me Maria" in the M04b mockup); the default is the plain teal chip.
 */
@Composable
fun OuverChip(
    label: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    trailing: String? = null,
    onClick: (() -> Unit)? = null,
    active: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    // The click sits outside the 48 dp minimum, so the touch node is 48 dp while the pill stays 36 dp;
    // the ripple is still drawn inside the pill.
    val base = if (onClick != null) {
        modifier.clickable(interaction, null, role = Role.Button, onClick = onClick).minimumInteractiveComponentSize().pressScale(interaction)
    } else modifier
    // At a large system font a label and its trailing state do not fit one line of a 360 dp phone,
    // so the state goes under the label (M13a-4b: «Not connected» was cut). Default font: one line.
    val stacked = trailing != null && largeFont()
    val shape = if (stacked) RoundedCornerShape(Radius.M) else Pill
    Row(
        modifier = base
            .heightIn(min = Size.ChipHeight)
            .clip(shape)
            .background(if (active) OuverColor.Amber.copy(alpha = OuverTint.AmberFill) else OuverColor.ChipFill)
            .border(Size.Stroke, if (active) OuverColor.Amber.copy(alpha = OuverTint.AmberLine) else OuverColor.Line2, shape)
            .then(if (onClick != null) Modifier.indication(interaction, ripple()) else Modifier)
            .padding(start = Size.ChipPaddingStart, end = Size.ChipPaddingEnd)
            .then(if (stacked) Modifier.padding(vertical = Space.S1) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        val accent = if (active) OuverColor.Amber else OuverColor.Teal
        if (icon != null) Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(Size.IconSmall))
        val labelColor = if (active) OuverColor.AmberLight else Color.Unspecified
        if (stacked) {
            Column {
                NoWrapText(label, OuverType.LabelSmall, color = labelColor)
                NoWrapText(trailing!!, OuverType.LabelSmall, color = OuverColor.Text2)
            }
        } else {
            NoWrapText(label, OuverType.LabelSmall, color = labelColor)
            if (trailing != null) NoWrapText(trailing, OuverType.LabelSmall, color = OuverColor.Text2)
        }
    }
}

/** An on/off switch with a 48 dp touch target. */
@Composable
fun OuverToggle(checked: Boolean, onCheckedChange: (Boolean) -> Unit, contentDescription: String, enabled: Boolean = true) {
    val motion = LocalMotion.current
    val knob by animateDpAsState(
        if (checked) Size.ToggleWidth - Size.ToggleKnob - Space.S1 * 2 else Space.None,
        motion.tween(MotionToken.Medium),
        label = "toggle",
    )
    val interaction = remember { MutableInteractionSource() }
    // The toggle node sits outside the 48 dp minimum, so its touch node is 48 dp tall around the
    // 52 × 32 track; the press feedback stays on the track.
    Box(
        modifier = Modifier
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .toggleable(checked, interaction, null, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
            .semantics { this.contentDescription = contentDescription }
            .minimumInteractiveComponentSize()
            .indication(interaction, LocalIndication.current),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(Size.ToggleWidth, Size.ToggleHeight)
                .clip(Pill)
                .background(if (checked) Brush.verticalGradient(listOf(OuverColor.TealLight, OuverColor.Teal2)) else Brush.verticalGradient(listOf(OuverColor.Ink4, OuverColor.Ink4)))
                .then(if (checked) Modifier else Modifier.border(Size.Stroke, OuverColor.Line2, Pill))
                .padding(Space.S1),
        ) {
            Box(
                Modifier
                    .offset(x = knob)
                    .size(Size.ToggleKnob)
                    .background(if (checked) OuverColor.White else OuverColor.Text3, CircleShape),
            )
        }
    }
}

data class SegmentOption(val label: String, val icon: ImageVector? = null)

/** A choice of 2 or 3 equal options in one pill. */
@Composable
fun OuverSegmented(options: List<SegmentOption>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    require(options.size in 2..3) { "A segmented choice holds 2 or 3 options" }
    // At a large system font no label fits half a 360 dp phone, so the segments stack, each the
    // full width, and a label still too long wraps (M13a-4b). The default font keeps the one row.
    val stacked = largeFont()
    val shape = if (stacked) RoundedCornerShape(Radius.L) else Pill
    val box = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(OuverColor.Inset)
        .border(Size.Stroke, OuverColor.Line, shape)
    val segments: @Composable (Modifier) -> Unit = { size ->
        options.forEachIndexed { index, option ->
            val on = index == selected
            val interaction = remember { MutableInteractionSource() }
            // Each segment's touch node takes the pill's full height (48 dp and more); the drawn
            // segment stays 44 dp, inset by the pill's padding as before.
            Row(
                modifier = size
                    .selectable(on, interaction, null, role = Role.Tab, onClick = { onSelect(index) })
                    .padding(vertical = Space.S1)
                    .heightIn(min = Size.Hit - Space.S1)
                    .clip(if (stacked) RoundedCornerShape(Radius.M) else Pill)
                    .background(if (on) OuverColor.Ink4 else Color.Transparent)
                    .indication(interaction, LocalIndication.current)
                    .then(if (stacked) Modifier.padding(horizontal = Space.S3, vertical = Space.S1) else Modifier),
                horizontalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                option.icon?.let { Icon(it, null, tint = if (on) OuverColor.Teal else OuverColor.Text2, modifier = Modifier.size(Size.Icon)) }
                TitleText(option.label, OuverType.NavLabel, color = if (on) OuverColor.Text1 else OuverColor.Text2)
            }
        }
    }
    if (stacked) {
        Column(box.padding(Space.S1)) { segments(Modifier.fillMaxWidth()) }
    } else {
        Row(box.padding(horizontal = Space.S1), horizontalArrangement = Arrangement.spacedBy(Space.S1)) { segments(Modifier.weight(1f)) }
    }
}

/** Columns for a group of chips or buttons, sized by count so none is left alone on a row (rule 6). */
object ChoiceGrid {
    fun columns(count: Int): Int = when {
        count <= 1 -> 1
        count == 2 -> 2
        count == 3 -> 3
        count == 4 -> 2
        else -> 3
    }

    /**
     * At most [max] columns for [count] cards, fewer where that leaves none alone on the last row
     * (M13a-5: word groups showed 4+1 on tablet-land). With two columns and an odd count one is
     * always alone; the word grid then gives it the full width.
     */
    fun columnsUpTo(count: Int, max: Int): Int {
        if (count <= max) return count.coerceAtLeast(1)
        return (max downTo 2).firstOrNull { count % it != 1 } ?: max
    }
}

/** Lays out [items] in equal columns, by default chosen by [ChoiceGrid.columns]. */
@Composable
fun <T> ChoiceRows(
    items: List<T>,
    modifier: Modifier = Modifier,
    columns: Int = ChoiceGrid.columns(items.size),
    item: @Composable (T, Modifier) -> Unit,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        items.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                row.forEach { item(it, Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * The row of actions at the end of a block. It owns its spacing (rule 7): a gap above it at least
 * the gap between blocks; pages never add their own. Labels too long for equal columns put each
 * action on its own line (M13a-3).
 */
@Composable
fun <T> ActionRow(actions: List<T>, modifier: Modifier = Modifier, action: @Composable (T, Modifier) -> Unit) {
    FitOrStack(actions, modifier.fillMaxWidth().padding(top = Space.S4), action)
}

/** A one-line text input in a pill. The caller keeps the value, so rotation keeps what was typed. */
@Composable
fun OuverTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    /** Shown as a clear button at the end while there is text; its label is read by TalkBack. */
    clearLabel: String? = null,
) {
    val shape = RoundedCornerShape(Radius.S)
    val clearable = clearLabel != null && value.isNotEmpty()
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = OuverType.Body.copy(color = OuverColor.Text1),
        cursorBrush = androidx.compose.ui.graphics.SolidColor(OuverColor.Teal),
        modifier = modifier,
        decorationBox = { inner ->
            Row(
                Modifier
                    .fillMaxWidth()
                    // At least 48 dp; it grows with a large font or a hint that wraps (M13a-4).
                    .heightIn(min = Size.Hit)
                    .clip(shape)
                    .background(OuverColor.Inset)
                    .border(Size.Stroke, OuverColor.Line2, shape)
                    .padding(start = Space.S3, end = if (clearable) Space.S1 else Space.S3, top = Space.S2, bottom = Space.S2),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S2),
            ) {
                if (icon != null) Icon(icon, null, tint = OuverColor.Text3, modifier = Modifier.size(Size.Icon))
                Box(Modifier.weight(1f)) {
                    // A hint is a sentence ("For example: Coffee, please"), so it wraps rather than run past the field.
                    if (value.isEmpty()) WrapText(placeholder, OuverType.Body, color = OuverColor.Text3)
                    inner()
                }
                if (clearable) OuverIconButton(OuverIcons.Close, clearLabel!!, { onValueChange("") })
            }
        },
    )
}

/** A pop-up list of choices, drawn on the card colour. [trailing] adds a quiet word after an item, such as "Download". */
@Composable
fun OuverMenu(expanded: Boolean, onDismiss: () -> Unit, items: List<String>, selected: Int, trailing: List<String?> = emptyList(), onPick: (Int) -> Unit) {
    androidx.compose.material3.DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = OuverColor.Ink3,
        shape = RoundedCornerShape(Radius.M),
    ) {
        items.forEachIndexed { index, label ->
            androidx.compose.material3.DropdownMenuItem(
                text = { NoWrapText(label, OuverType.Label, color = if (index == selected) OuverColor.Teal else OuverColor.Text1) },
                leadingIcon = { Icon(OuverIcons.Check, null, tint = if (index == selected) OuverColor.Teal else Color.Transparent, modifier = Modifier.size(Size.Icon)) },
                trailingIcon = trailing.getOrNull(index)?.let { word -> { NoWrapText(word, OuverType.LabelSmall, color = OuverColor.Text3) } },
                onClick = { onPick(index) },
                modifier = Modifier.height(Size.Hit),
            )
        }
    }
}

/** A thin spacer token, so screens never write raw sizes. */
@Composable
fun Gap(size: Dp) = Spacer(Modifier.size(size))

@Composable
fun HGap(size: Dp) = Spacer(Modifier.width(size))
