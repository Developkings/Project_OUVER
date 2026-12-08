package org.ouver.app.ui.design

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

/**
 * The safe area (M12d): the safe drawing area, plus the edges Android keeps for its own swipes. With
 * the bars shown this is the same as before; with them hidden (full screen) the display cutout and the
 * home and notification swipe areas stay clear, so nothing jumps when the bars swipe in for a moment.
 */
private val SafeArea: WindowInsets
    @Composable get() = WindowInsets.safeDrawing.union(WindowInsets.mandatorySystemGestures)

/**
 * Soft edges on a scrolling area (M13a-3: lists ended in a hard clip line under headers, above
 * sticky bars and at the screen edge). An edge fades only while there is more to scroll that way,
 * so the first and last items show in full.
 */
fun Modifier.edgeFade(state: ScrollableState, size: Dp = Space.S6): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val h = size.toPx().coerceAtMost(this.size.height / 2)
            if (state.canScrollBackward) {
                drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black), endY = h), size = this.size.copy(height = h), blendMode = BlendMode.DstIn)
            }
            if (state.canScrollForward) {
                val top = this.size.height - h
                drawRect(
                    Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = top, endY = this.size.height),
                    topLeft = Offset(0f, top),
                    size = this.size.copy(height = h),
                    blendMode = BlendMode.DstIn,
                )
            }
        }

/**
 * The width of a landscape side column ([Size.SideColumn] on tablets, [Size.SideColumnCompact] on
 * phones). It grows with the system font size, so a pane of labels does not cut them at a large
 * font (M13a-5: two-pane screens kept 340 dp at font 2.0 in tablet-land). The growth is capped so
 * the main pane keeps most of the width; phones grow less, as their main pane is narrow already.
 */
@Composable
@ReadOnlyComposable
fun sideColumnWidth(): Dp {
    val tablet = LocalSizeClass.current.isTablet
    val grow = LocalDensity.current.fontScale.coerceIn(1f, if (tablet) SIDE_GROW_TABLET else SIDE_GROW_PHONE)
    return (if (tablet) Size.SideColumn else Size.SideColumnCompact) * grow
}

private const val SIDE_GROW_TABLET = 1.5f
private const val SIDE_GROW_PHONE = 1.3f

/** A vertical scroll with [edgeFade]: the one scrolling column of the app's pages. */
@Composable
fun Modifier.fadingScroll(state: ScrollState = rememberScrollState()): Modifier = edgeFade(state).verticalScroll(state)

/**
 * The frame around every main page, declared per size class (rule 3): portrait pages get the
 * floating pill at the bottom and keep [Space.NavClearance] free under their content; landscape
 * pages get the rail on the left (icon-only on phones, where height is short). The frame owns the
 * safe-area insets, so pages never add their own.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun AppFrame(selected: Destination, onSelect: (Destination) -> Unit, content: @Composable () -> Unit) {
    val sizeClass = LocalSizeClass.current
    // The page sits in a different branch with the rail than with the pill bar, so a plain content()
    // call was a new page after each rotation and lost its remembered state: Settings' place, open
    // sheets (M13a-5, SettingsPlaceTest). Movable content keeps the page's state when it moves.
    val current by rememberUpdatedState(content)
    val page = remember { movableContentOf { current() } }
    ScreenSurface {
        if (sizeClass.usesRail) {
            // Phone-land: the six 48 dp rail items need 288 dp; with S3 above and below only about
            // 280 dp was left inside the safe area, so Settings was cut to 40 dp (M13a-2).
            val vertical = if (sizeClass.isTablet) Space.S3 else Space.S1
            Row(Modifier.fillMaxSize().windowInsetsPadding(SafeArea).padding(horizontal = Space.S3, vertical = vertical)) {
                NavRail(selected, onSelect, compact = !sizeClass.isTablet)
                Box(Modifier.weight(1f).padding(start = Space.S3)) { page() }
            }
        } else {
            Box(Modifier.fillMaxSize().windowInsetsPadding(SafeArea)) {
                page()
                // Settings in portrait is a page with a Back arrow and no bar (approved round2 mockup,
                // phones.html row 1; user, M13a-2).
                // On Captions the bar hides while the phone keyboard is open for the typing row (approved m13a5 mockup).
                val typing = selected == Destination.CAPTIONS && WindowInsets.isImeVisible
                if (selected != Destination.SETTINGS && !typing) PillNav(
                    selected,
                    onSelect,
                    Modifier.align(Alignment.BottomCenter).padding(horizontal = Space.S4, vertical = Space.S4),
                )
            }
        }
    }
}
