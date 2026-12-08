package org.ouver.app.ui.design

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.TweenSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Done when 4 of M02: with the reduced-motion setting on, animations are skipped. */
class MotionTest {

    private val reduced = Motion(reduced = true)
    private val normal = Motion(reduced = false)

    @Test
    fun removeAnimationsSettingMeansReducedMotion() {
        assertTrue(Motion.isReduced(0f))
        assertFalse(Motion.isReduced(1f))
        assertFalse(Motion.isReduced(0.5f))
    }

    @Test
    fun reducedMotionSnapsInsteadOfAnimating() {
        assertTrue(reduced.tween<Float>(MotionToken.Medium) is SnapSpec<*>)
        assertEquals(0, (reduced.tween<Float>(MotionToken.Medium, delay = 0) as SnapSpec<*>).delay)
        assertEquals(0, reduced.durationMs(MotionToken.Long))
    }

    @Test
    fun normalMotionAnimatesForTheTokenDuration() {
        val spec = normal.tween<Float>(MotionToken.Medium)
        assertTrue(spec is TweenSpec<*>)
        assertEquals(MotionToken.Medium, (spec as TweenSpec<*>).durationMillis)
        assertEquals(MotionToken.Long, normal.durationMs(MotionToken.Long))
    }

    @Test
    fun reducedMotionStopsPressScaleAndLoops() {
        assertEquals(1f, reduced.pressScale(pressed = true), 0f)
        assertEquals(1f, reduced.pressScale(pressed = true, round = true), 0f)
        assertFalse(reduced.loops)
        assertEquals(MotionToken.PressScale, normal.pressScale(pressed = true), 0f)
        assertEquals(1f, normal.pressScale(pressed = false), 0f)
        assertTrue(normal.loops)
    }

    @Test
    fun reducedMotionShowsTheSplashEndFrameAtOnce() {
        val still = reduced.splash()
        assertEquals(0, still.animateMs)
        assertTrue("the brand still shows for a moment", still.holdMs > 0)
        assertEquals(MotionToken.Splash, normal.splash().animateMs)
    }

    @Test
    fun splashStagesRunFromZeroToOne() {
        assertEquals(0f, SplashCurve.stage(0f, 0.3f, 0.7f), 0f)
        assertEquals(0f, SplashCurve.stage(0.3f, 0.3f, 0.7f), 0f)
        assertEquals(1f, SplashCurve.stage(0.7f, 0.3f, 0.7f), 0f)
        assertEquals(1f, SplashCurve.stage(1f, 0.3f, 0.7f), 0f)
        val mid = SplashCurve.stage(0.5f, 0.3f, 0.7f)
        assertTrue(mid > 0f && mid < 1f)
    }
}
