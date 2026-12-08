package org.ouver.app.settings

import androidx.annotation.StringRes

/**
 * The attribution page's groups, in page order. [PERMISSION] holds content that is not under an open
 * licence and is used with its owner's written permission (the OUVIR logo, M09d-b).
 */
enum class CreditGroup { CODE, FONTS, DATA, PERMISSION }

/**
 * One row of the attribution page (generated into [AttributionData] by scripts/gen-attribution.mjs).
 * The full licence is either a text shipped in the app's assets ([licenceFile]) or a page ([licenceUrl]).
 * [url] is null when the source has no public page to open.
 */
class Credit(
    val group: CreditGroup,
    @StringRes val name: Int,
    @StringRes val use: Int,
    @StringRes val licence: Int,
    val url: String?,
    val licenceFile: String?,
    val licenceUrl: String?,
)

/** Who makes Ouver and where its code lives (the repository of this project). */
object Creator {
    const val REPO = "https://github.com/Developkings/Project_OUVER"
    const val ISSUES = "$REPO/issues"

    /** The link as the page shows it, without the scheme. */
    val repoLabel: String get() = REPO.removePrefix("https://")
}

/** A settings row that exists only in debug builds (the M03 recording test). Release builds have none. */
class DebugEntry(val title: String, val detail: String, val tag: String, val open: () -> Unit)
