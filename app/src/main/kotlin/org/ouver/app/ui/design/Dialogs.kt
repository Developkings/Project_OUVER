package org.ouver.app.ui.design

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import org.ouver.app.R
import androidx.compose.ui.window.DialogProperties

/**
 * A task on top of a screen (approved mockup docs/mockups/screens/m04a, frames 2, 3 and 6): a bottom
 * sheet on phones in portrait, a centred dialog at the other three sizes, where a sheet would be too
 * wide or too short. [onClose] gives the dialog its close button; the sheet closes by its own drag.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OuverDialog(
    onDismiss: () -> Unit,
    closeLabel: String,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val size = LocalSizeClass.current
    if (size == SizeClass.PHONE_PORTRAIT) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = onDismiss,
            sheetState = state,
            containerColor = OuverColor.Ink3,
            // Ink3 is the scheme's surfaceVariant, so the sheet's default content colour was the dim
            // Text2; titles and text take Text1 as they do in the dialog (M13a-2).
            contentColor = OuverColor.Text1,
            scrimColor = OuverColor.Scrim,
            shape = RoundedCornerShape(topStart = Radius.XL, topEnd = Radius.XL),
            dragHandle = { SheetHandle() },
        ) {
            KeepBarsHidden()
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = Space.S5, end = Space.S5, bottom = Space.S5)) {
                DialogBody(actions, content)
            }
        }
    } else {
        Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
            KeepBarsHidden()
            val shape = RoundedCornerShape(Radius.XL)
            // A phone in landscape is about 360 dp tall: the tablet margins and padding left the
            // body under 200 dp, so Save and Delete were out of sight (M13a-5).
            val short = size == SizeClass.PHONE_LANDSCAPE
            Column(
                Modifier.widthIn(max = Size.DialogWidth)
                    .padding(horizontal = Space.S6, vertical = if (short) Space.S2 else Space.S6)
                    .clip(shape).background(OuverColor.Ink3).border(Size.Stroke, OuverColor.Line2, shape)
                    .padding(horizontal = Space.S6, vertical = if (short) Space.S3 else Space.S6),
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) {
                    OuverIconButton(OuverIcons.Close, closeLabel, onDismiss, tint = OuverColor.Text1)
                }
                DialogBody(actions, content)
            }
        }
    }
}

/**
 * The body scrolls and the [actions] stay under it, always in sight (M13a-5: in phone-land the
 * buttons of consent, rename and the data copy review scrolled out of reach). Without actions the
 * whole body scrolls.
 */
@Composable
private fun ColumnScope.DialogBody(actions: (@Composable ColumnScope.() -> Unit)?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.weight(1f, fill = false).fillMaxWidth().fadingScroll(), content = content)
    if (actions != null) Column(Modifier.fillMaxWidth().padding(top = Space.S1), content = actions)
}

/** Whether the Full screen setting is on; MainActivity provides it, so sheets and dialogs can follow it. */
val LocalFullScreen = staticCompositionLocalOf { false }

/**
 * A sheet or dialog is a window of its own, and while it has the focus its own bar request applies, so
 * the system bars came back over a full-screen app (M13a-2b: the Trainer notice). This hides them in
 * that window too, with the same swipe-to-show behaviour as the screen ([LocalFullScreen]).
 */
@Composable
private fun KeepBarsHidden() {
    if (!LocalFullScreen.current) return
    val view = LocalView.current
    DisposableEffect(view) {
        generateSequence(view.parent) { it.parent }.filterIsInstance<DialogWindowProvider>().firstOrNull()?.window?.let { w ->
            WindowCompat.getInsetsController(w, w.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                hide(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {}
    }
}

/**
 * The sheet's drag bar. The sheet makes this area a control (drag, or a tap to close for screen
 * readers), so it is 48 dp and named; the drawn bar keeps its 40 × 4 dp.
 */
@Composable
private fun SheetHandle() {
    val label = stringResource(R.string.sheet_handle)
    Box(
        Modifier.sizeIn(minWidth = Size.Hit, minHeight = Size.Hit).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(Space.S10).height(Space.S1)
                .background(OuverColor.Text3.copy(alpha = OuverTint.Rest), CircleShape),
        )
    }
}

/** Signal strength as 1 to 3 rising bars, lit bars in teal (mockup `.sig`). */
@Composable
fun SignalBars(level: Int, modifier: Modifier = Modifier) {
    Row(modifier.height(Size.IconSmall), horizontalArrangement = Arrangement.spacedBy(Size.StrokeBold), verticalAlignment = Alignment.Bottom) {
        for (bar in 1..3) {
            val lit = bar <= level
            Box(
                Modifier.width(Size.EqBar).height(Size.IconSmall * bar / 3)
                    .background(if (lit) OuverColor.Teal else OuverColor.Off.copy(alpha = OuverTint.Rest), RoundedCornerShape(Radius.Bar)),
            )
        }
    }
}

/** "Searching" mark (mockup `.radar`): a teal dot in a ring that pulses while [active]. Still with reduced motion. */
@Composable
fun SearchPulse(active: Boolean, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val pulse = if (active && motion.loops) {
        val t = rememberInfiniteTransition(label = "search")
        val p by t.animateFloat(0.82f, 1f, infiniteRepeatable(tween(MotionToken.Pulse / 2), RepeatMode.Reverse), label = "search")
        p
    } else 1f
    val ring = if (active) OuverColor.Teal else OuverColor.Off
    Box(modifier.size(Size.DevIcon), contentAlignment = Alignment.Center) {
        Box(Modifier.size(Size.DevIcon).scale(pulse).border(Size.StrokeBold, ring, CircleShape))
        Box(Modifier.size(Size.Icon).alpha(if (active) 1f else OuverTint.Disabled).background(ring.copy(alpha = OuverTint.Halo), CircleShape).padding(Space.S1).background(ring, CircleShape))
    }
}

/** A step of a short process: done (check), current (amber clock) or still to come (dimmed). */
enum class StepState { DONE, CURRENT, LATER }

@Composable
fun StepRow(text: String, state: StepState, icon: androidx.compose.ui.graphics.vector.ImageVector = OuverIcons.Bluetooth) {
    val (glyph, tint, textColor) = when (state) {
        StepState.DONE -> Triple(OuverIcons.Check, OuverColor.Teal, OuverColor.Text1)
        StepState.CURRENT -> Triple(OuverIcons.Clock, OuverColor.Amber, OuverColor.Text1)
        StepState.LATER -> Triple(icon, OuverColor.Text3, OuverColor.Text2)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        OuverIcon(glyph, tint, size = Size.IconSmall)
        NoWrapText(text, if (state == StepState.CURRENT) OuverType.CardTitle else OuverType.BodySmall, color = textColor)
    }
}

/** The rounded icon tile of a device row (mockup `.dev-ico`); [dim] for devices that are not connected. */
@Composable
fun DeviceIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, dim: Boolean = false, accent: Color = OuverColor.Teal) {
    val shape = RoundedCornerShape(Radius.S)
    Box(
        Modifier.size(Size.DevIcon).clip(shape).background(if (dim) OuverColor.GhostFill else accent.copy(alpha = OuverTint.Tag)),
        contentAlignment = Alignment.Center,
    ) {
        OuverIcon(icon, if (dim) OuverColor.Text3 else accent)
    }
}


/** A state dot in any tone (teal on, amber trying, off grey), for status lines that need more than [StatusDot]. */
@Composable
fun ToneDot(color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(Size.Dot).background(color, CircleShape))
}
