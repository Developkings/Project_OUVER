package org.ouver.app.ui.design

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import org.ouver.app.R

/**
 * The animated splash: the mark grows in, DEVELOPKINGS AWESOME fades in, then the name "Ouver"
 * rises into place. With reduced motion the end frame shows at once and stays for a short hold.
 */
@Composable
fun Splash(onDone: () -> Unit) {
    val motion = LocalMotion.current
    val timing = remember(motion) { motion.splash() }
    val progress = remember { Animatable(if (timing.animateMs == 0) 1f else 0f) }
    LaunchedEffect(timing) {
        if (timing.animateMs > 0) progress.animateTo(1f, tween(timing.animateMs, easing = LinearEasing))
        delay(timing.holdMs.toLong())
        onDone()
    }
    ScreenSurface {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(Space.S3, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val p = progress.value
            val mark = SplashCurve.stage(p, 0f, MotionToken.SplashMarkEnd)
            val over = SplashCurve.stage(p, MotionToken.SplashOverStart, MotionToken.SplashOverEnd)
            val name = SplashCurve.stage(p, MotionToken.SplashNameStart, 1f)
            Icon(
                OuverIcons.Logo,
                contentDescription = null,
                tint = OuverColor.Teal,
                modifier = Modifier
                    .size(Size.SplashMark)
                    .graphicsLayer { alpha = mark; scaleX = MotionToken.SplashMarkFrom + (1f - MotionToken.SplashMarkFrom) * mark; scaleY = scaleX },
            )
            Gap(Space.S2)
            NoWrapText(
                stringResource(R.string.splash_brand),
                OuverType.SplashOver,
                color = OuverColor.Text2,
                modifier = Modifier.graphicsLayer { alpha = over },
            )
            NoWrapText(
                stringResource(R.string.app_name),
                OuverType.SplashName,
                modifier = Modifier
                    .semantics { heading() }
                    .graphicsLayer { alpha = name; translationY = (1f - name) * size.height * MotionToken.SplashNameRise },
            )
        }
    }
}

/** Splits one 0..1 progress into overlapping stages. Pure, so it is tested on the JVM. */
object SplashCurve {
    /** 0 before [start], 1 after [end], eased in between. */
    fun stage(progress: Float, start: Float, end: Float): Float {
        if (progress <= start) return 0f
        if (progress >= end) return 1f
        val t = (progress - start) / (end - start)
        return 1f - (1f - t) * (1f - t) * (1f - t)
    }
}
