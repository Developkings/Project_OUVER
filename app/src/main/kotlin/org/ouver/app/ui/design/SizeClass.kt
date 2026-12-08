package org.ouver.app.ui.design

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The four layouts every screen declares (ui-quality rule 3). The class comes from the window's
 * configuration, never from measuring content, so it does not move with fonts, animations or the
 * keyboard (the keyboard changes insets, not the configuration).
 */
enum class SizeClass {
    PHONE_PORTRAIT, PHONE_LANDSCAPE, TABLET_PORTRAIT, TABLET_LANDSCAPE;

    val isTablet: Boolean get() = this == TABLET_PORTRAIT || this == TABLET_LANDSCAPE
    val isLandscape: Boolean get() = this == PHONE_LANDSCAPE || this == TABLET_LANDSCAPE

    /** Phone portrait and tablet portrait use the floating pill navigation; landscape uses the rail. */
    val usesRail: Boolean get() = isLandscape

    companion object {
        /** Android's own tablet line: smallest width 600 dp. */
        const val TABLET_MIN_DP = 600

        private const val PHONE_BASE_DP = 360f
        private const val TABLET_PORTRAIT_BASE_DP = 800f
        private const val TABLET_LANDSCAPE_BASE_W = 1280f
        private const val TABLET_LANDSCAPE_BASE_H = 800f
        private const val MAX_SCALE = 1.2f

        fun of(widthDp: Int, heightDp: Int): SizeClass {
            val tablet = minOf(widthDp, heightDp) >= TABLET_MIN_DP
            val landscape = widthDp > heightDp
            return when {
                tablet && landscape -> TABLET_LANDSCAPE
                tablet -> TABLET_PORTRAIT
                landscape -> PHONE_LANDSCAPE
                else -> PHONE_PORTRAIT
            }
        }

        /**
         * How much larger than its design size the UI is drawn, so a bigger phone shows the same
         * page larger instead of empty space (ui-quality rule 4). Never below 1, so touch targets
         * never shrink under 48 dp; capped so lines do not grow too long.
         */
        fun scale(widthDp: Int, heightDp: Int): Float {
            val ratio = when (of(widthDp, heightDp)) {
                PHONE_PORTRAIT -> widthDp / PHONE_BASE_DP
                PHONE_LANDSCAPE -> heightDp / PHONE_BASE_DP
                TABLET_PORTRAIT -> widthDp / TABLET_PORTRAIT_BASE_DP
                TABLET_LANDSCAPE -> minOf(widthDp / TABLET_LANDSCAPE_BASE_W, heightDp / TABLET_LANDSCAPE_BASE_H)
            }
            return ratio.coerceIn(1f, MAX_SCALE)
        }
    }
}

val LocalSizeClass = staticCompositionLocalOf { SizeClass.PHONE_PORTRAIT }
