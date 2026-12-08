package org.ouver.app.ui.design

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

private val Scheme = darkColorScheme(
    primary = OuverColor.Teal,
    onPrimary = OuverColor.TealInk,
    secondary = OuverColor.Amber,
    onSecondary = OuverColor.AmberInk,
    background = OuverColor.Ink0,
    onBackground = OuverColor.Text1,
    surface = OuverColor.Ink2,
    onSurface = OuverColor.Text1,
    surfaceVariant = OuverColor.Ink3,
    onSurfaceVariant = OuverColor.Text2,
    outline = OuverColor.Line2,
    error = OuverColor.Danger,
)

/**
 * Root of every screen: colours, type, motion policy, size class and the size-class scale.
 * Material 3 is used only for its plumbing (text fields, ripples); the look comes from the tokens.
 */
@Composable
fun OuverTheme(motion: Motion, content: @Composable () -> Unit) {
    val config = LocalConfiguration.current
    val sizeClass = SizeClass.of(config.screenWidthDp, config.screenHeightDp)
    val scale = SizeClass.scale(config.screenWidthDp, config.screenHeightDp)
    val base = LocalDensity.current
    // Text ignores the system font size (user, 2026-12-07): above 1.0 the dense screens became unusable.
    val density = remember(base, scale) { Density(base.density * scale, 1f) }
    val selection = remember { TextSelectionColors(handleColor = OuverColor.Teal, backgroundColor = OuverColor.Teal.copy(alpha = OuverTint.Tag)) }
    MaterialTheme(colorScheme = Scheme) {
        CompositionLocalProvider(
            LocalDensity provides density,
            LocalMotion provides motion,
            LocalSizeClass provides sizeClass,
            LocalContentColor provides OuverColor.Text1,
            LocalTextStyle provides OuverType.Body,
            LocalTextSelectionColors provides selection,
            content = content,
        )
    }
}
