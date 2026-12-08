package org.ouver.app.ui.design

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Every animation in the app asks this class for its spec, so one switch turns motion off.
 * With reduced motion, durations are 0 (never 1 ms, ui-quality rule 20), springs become snaps,
 * presses do not scale and nothing loops.
 */
class Motion(val reduced: Boolean) {

    val easing: Easing = CubicBezierEasing(MotionToken.EaseX1, MotionToken.EaseY1, MotionToken.EaseX2, MotionToken.EaseY2)

    /** False when motion is reduced: looping cues (equaliser, live dot, caret) stand still. */
    val loops: Boolean get() = !reduced

    fun durationMs(base: Int): Int = if (reduced) 0 else base

    fun <T> tween(base: Int = MotionToken.Short, delay: Int = 0): FiniteAnimationSpec<T> =
        if (reduced) snap() else tween(durationMillis = base, delayMillis = delay, easing = easing)

    /** The scale of a pressed control. Unchanged with reduced motion. */
    fun pressScale(pressed: Boolean, round: Boolean = false): Float = when {
        !pressed || reduced -> 1f
        round -> MotionToken.PressScaleRound
        else -> MotionToken.PressScale
    }

    /** The splash: how long it animates and how long its end frame stays. */
    fun splash(): SplashTiming =
        if (reduced) SplashTiming(animateMs = 0, holdMs = MotionToken.SplashHold)
        else SplashTiming(animateMs = MotionToken.Splash, holdMs = MotionToken.Medium)

    companion object {
        /** Android's "Remove animations" sets the animator duration scale to 0. */
        fun isReduced(animatorScale: Float): Boolean = animatorScale == 0f

        fun read(context: Context): Motion {
            val scale = Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            return Motion(isReduced(scale))
        }
    }
}

data class SplashTiming(val animateMs: Int, val holdMs: Int) {
    val totalMs: Int get() = animateMs + holdMs
}

val LocalMotion = staticCompositionLocalOf { Motion(reduced = false) }
