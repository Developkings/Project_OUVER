package org.ouver.app.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.ouver.app.ui.design.Motion
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.OuverTheme
import org.ouver.app.ui.design.SizeClass
import org.ouver.core.audio.WavReader
import java.io.File
import java.util.Locale

/**
 * The Compose UI audit (M13a-1): opens every scene of [AuditScenes] in each app language and checks
 * from the semantics tree, in every window (sheets and dialogs are windows of their own):
 *  - text: a line ellipsized, a line past its own box, the last line cut at the bottom, the box
 *    clipped by a parent that does not scroll, or the box outside its window;
 *  - touch targets: every clickable node at least 48 dp both ways (its touch bounds, which include
 *    Compose's minimum interactive size).
 * It also saves a screenshot of each scene (the whole display, so sheets and the system bars show)
 * for the pixel diff and for looking at each screen at full size.
 *
 * The window size and the font scale come from the device, set by `e2e/ui-audit.sh` with `wm size`,
 * `wm density` and `settings put system font_scale`; this test only reads them. Arguments (am
 * instrument -e): `size` the size label for file names (phone, phone-land, tablet, tablet-land),
 * `locales` (default en,pt-PT,de,fr,it,es), `only` scene names, `capture` (en = English shots only,
 * all, none; default en at font 1.0, none otherwise).
 *
 * Results: `files/ui-audit/findings-<size>-f<font>.tsv` in the app's data folder, one finding a line
 * (kind, scene, size, locale, font, detail), and `files/ui-audit/shots/<scene>-<size>.png`.
 */
@RunWith(AndroidJUnit4::class)
class UiAuditTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args = InstrumentationRegistry.getArguments()
    private val activity get() = rule.activity
    private val density get() = activity.resources.displayMetrics.density

    private class Shown(val scene: Scene, val locale: Locale)
    private var shown by mutableStateOf<Shown?>(null)

    private data class Finding(val kind: String, val scene: String, val locale: String, val detail: String)

    private fun start() {
        rule.setContent {
            val s = shown ?: return@setContent
            key(s.scene.name, s.locale) {
                ScreenText.InLocale(s.locale) { OuverTheme(Motion(reduced = true)) { s.scene.content() } }
            }
        }
    }

    /** Shows [scene] in [locale], opens its sheet if it has one, and returns what the checks found. */
    private fun show(scene: Scene, locale: Locale): List<Finding> {
        shown = Shown(scene, locale)
        rule.waitForIdle()
        val open = scene.open
        if (open != null) {
            val res = ScreenText.context(activity, locale).resources
            object : Opener {
                override fun click(label: Int, vararg args: Any) {
                    val text = res.getString(label, *args)
                    rule.onAllNodes(hasText(text) or hasContentDescription(text), useUnmergedTree = true)
                        .fetchSemanticsNodes().firstOrNull() ?: throw AssertionError("no control labelled «$text»")
                    rule.onAllNodes(hasText(text) or hasContentDescription(text), useUnmergedTree = true)[0].performClick()
                }

                override fun text(label: Int): String = res.getString(label)

                override fun tablet(): Boolean {
                    val config = activity.resources.configuration
                    return SizeClass.of(config.screenWidthDp, config.screenHeightDp).isTablet
                }

                override fun scrollToTopInPortrait(label: Int) {
                    val config = activity.resources.configuration
                    if (SizeClass.of(config.screenWidthDp, config.screenHeightDp).isLandscape) return
                    val text = res.getString(label)
                    fun scrollBy(scroller: SemanticsNode, dy: Float) {
                        rule.onNode(SemanticsMatcher("node ${scroller.id}") { it.id == scroller.id }, useUnmergedTree = true)
                            .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
                        rule.waitForIdle()
                    }
                    // A lazy list composes only what is near the screen, so a label further down is
                    // brought closer a screen at a time first (M13a-2: relay and about were never found).
                    repeat(SCROLL_STEPS) {
                        // The topmost node with this text in a scrolling parent (the nav bar's labels are not).
                        val found = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
                            .mapNotNull { n -> generateSequence(n.parent) { it.parent }.firstOrNull { SemanticsActions.ScrollBy in it.config }?.let { n to it } }
                            .minByOrNull { it.first.positionInRoot.y }
                        if (found != null) {
                            val (node, scroller) = found
                            // positionInRoot, not boundsInRoot: a label below the screen is clipped to an
                            // empty rect at 0, so relay and about scrolled by -350 px, i.e. not at all (M13a-2b).
                            val before = node.positionInRoot.y
                            val dy = before - scroller.positionInRoot.y
                            scrollBy(scroller, dy)
                            // A scroll that did nothing would leave the scene showing the list: fail instead.
                            // A list already at its end is fine: the label shows, just not at the top
                            // (M13a-5: Settings got shorter, so relay and about fit a tablet's screen).
                            val range = rule.onNode(SemanticsMatcher("node ${scroller.id}") { it.id == scroller.id }, useUnmergedTree = true)
                                .fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                            val atEnd = range != null && range.value() >= range.maxValue() - 1f
                            if (dy > 1f && !atEnd && node.positionInRoot.y > before - dy / 2) {
                                throw AssertionError("«$text» did not scroll: top $before -> ${node.positionInRoot.y}, dy $dy")
                            }
                            return
                        }
                        val list = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy), useUnmergedTree = true)
                            .fetchSemanticsNodes().maxByOrNull { it.boundsInRoot.height } ?: throw AssertionError("nothing scrolls")
                        scrollBy(list, list.boundsInRoot.height * 0.8f)
                    }
                    throw AssertionError("no scrolling text «$text»")
                }
            }.open()
            rule.waitForIdle()
        }
        return check(scene.name, locale)
    }

    private fun check(scene: String, locale: Locale): List<Finding> {
        val out = mutableListOf<Finding>()
        val tag = locale.toLanguageTag()
        for (root in rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()) {
            fun walk(n: SemanticsNode, scrolls: Boolean) {
                val inScroll = scrolls || n.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null ||
                    n.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null ||
                    n.config.getOrNull(SemanticsProperties.CollectionInfo) != null
                textFaults(scene, n, root, inScroll).forEach { (kind, d) -> out += Finding(kind, scene, tag, d) }
                targetFault(n)?.let { out += Finding("target", scene, tag, it) }
                n.children.forEach { walk(it, inScroll) }
            }
            walk(root, false)
        }
        return out
    }

    private fun textFaults(scene0: String, n: SemanticsNode, root: SemanticsNode, inScroll: Boolean): List<Pair<String, String>> {
        val action = n.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action ?: return emptyList()
        val text = n.config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text } ?: return emptyList()
        if (text.isBlank() || n.size.width == 0 || n.size.height == 0) return emptyList()
        val layouts = mutableListOf<TextLayoutResult>()
        if (!action(layouts) || layouts.isEmpty()) return emptyList()
        val layout = layouts.first()
        val what = "«${text.take(60)}»"
        val out = mutableListOf<Pair<String, String>>()
        for (i in 0 until layout.lineCount) {
            if (layout.isLineEllipsized(i)) { out += "ellipsized" to "$what line $i"; break }
        }
        val w = layout.size.width
        val past = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) } ?: 0f
        val before = (0 until layout.lineCount).minOfOrNull { layout.getLineLeft(it) } ?: 0f
        if (scene0.startsWith("plant_")) {
            Log.i(TAG, "$scene0 layout ${layout.size} para ${layout.multiParagraph.width}x${layout.multiParagraph.height} lines ${layout.lineCount} " +
                "right $past bottom ${layout.getLineBottom(layout.lineCount - 1)} overW ${layout.didOverflowWidth} overH ${layout.didOverflowHeight}")
        }
        // Not didOverflowWidth: the paragraph is as wide as its constraint, so a short line in a
        // narrower box reads as overflow (M13a-1 planted test).
        // Compared by line width, not position: centred text is laid out in the full constraint, so
        // its lines start right of 0 in a box that wraps it (M13a-1 full run: 69..915 of 845 px).
        val widest = (0 until layout.lineCount).maxOfOrNull { layout.getLineRight(it) - layout.getLineLeft(it) } ?: 0f
        if (widest > w + SLACK) out += "overflow" to "$what runs past its box (${before.toInt()}..${past.toInt()} of $w px)"
        if (layout.getLineBottom(layout.lineCount - 1) > layout.size.height + SLACK || (layout.didOverflowHeight && out.none { it.first == "ellipsized" })) {
            out += "cut" to "$what does not fit its box (needs more lines or width than it has; " +
                "bottom ${layout.getLineBottom(layout.lineCount - 1).toInt()} of ${layout.size.height} px, overH ${layout.didOverflowHeight})"
        }
        if (!inScroll) {
            val seen = n.boundsInRoot
            if (seen.width < n.size.width - 1 || seen.height < n.size.height - 1) {
                out += "clipped" to "$what clipped by a parent (${seen.width.toInt()}x${seen.height.toInt()} of ${n.size.width}x${n.size.height} px)"
            }
            val x = n.positionInRoot.x
            val y = n.positionInRoot.y
            if (x < -SLACK || y < -SLACK || x + n.size.width > root.size.width + SLACK || y + n.size.height > root.size.height + SLACK) {
                out += "offscreen" to "$what outside its window (${x.toInt()},${y.toInt()} ${n.size.width}x${n.size.height} in ${root.size.width}x${root.size.height})"
            }
        }
        return out
    }

    /**
     * B.4 (M13a-3): with the floating pill on screen and no sheet open, scrolls every list to its end
     * and reports text or controls that end under the pill. Runs after the shot, so the shots stay
     * at the top of each list as before. Returns nothing in landscape (the rail) and on Settings.
     */
    private fun underNav(scene: String, locale: Locale): List<Finding> {
        val roots = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes()
        if (roots.size != 1) return emptyList()
        val root = roots.single()
        fun all(n: SemanticsNode): Sequence<SemanticsNode> = sequenceOf(n) + n.children.asSequence().flatMap { all(it) }
        val tabs = all(root).filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }.toList()
        // The pill is the lowest row of at least PILL_MIN_TABS tabs; the rail is a column of them.
        // Segmented controls are tabs too (2 or 3 in a row), so they must not count as the pill.
        val pill = tabs.groupBy { it.positionInRoot.y.toInt() }.filterValues { it.size >= PILL_MIN_TABS }
            .maxByOrNull { it.key }?.value ?: return emptyList()
        val pillTop = pill.first().positionInRoot.y - PILL_INSET_DP * density
        val scrollers = all(root).filter { SemanticsActions.ScrollBy in it.config && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }.toList()
        for (s in scrollers) {
            val matcher = SemanticsMatcher("node ${s.id}") { it.id == s.id }
            // The visual bottom: the largest value, or 0 for a reversed list (the newest captions).
            fun gap(): Float? = rule.onAllNodes(matcher, useUnmergedTree = true).fetchSemanticsNodes().firstOrNull()
                ?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
                ?.let { if (it.reverseScrolling) it.value() else it.maxValue() - it.value() }
            var dy = BIG_SCROLL
            repeat(SCROLL_STEPS) {
                val before = gap() ?: return@repeat
                if (before < 1f) return@repeat
                rule.onNode(matcher, useUnmergedTree = true).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, dy) }
                rule.waitForIdle()
                // The sign of a semantic scroll depends on the list; turn round if it went the wrong way.
                if ((gap() ?: 0f) >= before) dy = -dy
            }
        }
        val fresh = rule.onAllNodes(isRoot(), useUnmergedTree = true).fetchSemanticsNodes().single()
        val tabIds = all(fresh).filter { it.config.getOrNull(SemanticsProperties.Role) == Role.Tab }.flatMap { all(it) }.map { it.id }.toSet()
        val tag = locale.toLanguageTag()
        return all(fresh).filter { it.id !in tabIds }
            .filter { SemanticsProperties.Text in it.config || SemanticsActions.OnClick in it.config }
            .filter { it.size.height > 0 && it.boundsInRoot.height > 0 }
            .filter { it.positionInRoot.y < fresh.size.height && it.positionInRoot.y + it.size.height > pillTop + SLACK }
            .map {
                val label = it.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
                    ?: it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() ?: "(no label)"
                val under = ((it.positionInRoot.y + it.size.height - pillTop) / density).toInt()
                Finding("undernav", scene, tag, "«${label.take(40)}» ends $under dp under the nav bar's top")
            }.toList()
    }

    private fun targetFault(n: SemanticsNode): String? {
        if (n.config.getOrNull(SemanticsActions.OnClick) == null) return null
        // The laid-out size, not touchBoundsInRoot: Compose widens the touch bounds of any clickable
        // to 48 dp, so they never show a small control (M13a-1 planted test).
        val w = n.size.width / density
        val h = n.size.height / density
        if (w >= MIN_TARGET_DP - 0.5f && h >= MIN_TARGET_DP - 0.5f) return null
        val label = n.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull()
            ?: n.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text
            ?: n.children.firstNotNullOfOrNull { c -> c.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text }
            ?: "(no label)"
        return "«${label.take(40)}» ${w.toInt()}x${h.toInt()} dp"
    }

    /**
     * Saves the screen once it shows the scene. waitForIdle does not wait for the frame to reach the
     * screen: in the first full run 1 shot in 8 was the empty light window, so this takes shots until
     * two in a row match and the frame is not that window (every Ouver screen is dark).
     */
    private fun shoot(file: File) {
        rule.waitForIdle()
        var prev: Bitmap? = null
        var bmp: Bitmap? = null
        for (i in 0 until SHOT_TRIES) {
            bmp = instrumentation.uiAutomation.takeScreenshot() ?: break
            val p = prev
            if (p != null && bmp.sameAs(p) && !blank(bmp)) break
            p?.recycle()
            prev = bmp
            Thread.sleep(SHOT_GAP_MS)
        }
        if (prev != null && prev !== bmp) prev.recycle()
        val shot = bmp ?: throw AssertionError("no screenshot for ${file.name}")
        if (blank(shot)) throw AssertionError("${file.name}: the screen stayed empty")
        file.parentFile?.mkdirs()
        file.outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 100, it) }
        shot.recycle()
    }

    private fun waitBlank() {
        repeat(SHOT_TRIES) {
            val b = instrumentation.uiAutomation.takeScreenshot() ?: return
            val empty = blank(b)
            b.recycle()
            if (empty) return
            Thread.sleep(SHOT_GAP_MS)
        }
    }

    /** The empty window of the test activity is light grey; every scene draws a dark surface. */
    private fun blank(b: Bitmap): Boolean =
        listOf(0.5f to 0.5f, 0.25f to 0.3f, 0.75f to 0.7f).all { (x, y) ->
            val c = b.getPixel((b.width * x).toInt(), (b.height * y).toInt())
            android.graphics.Color.red(c) > LIGHT && android.graphics.Color.green(c) > LIGHT && android.graphics.Color.blue(c) > LIGHT
        }

    private fun take(): ShortArray =
        instrumentation.context.assets.open("trainer/$TAKE.wav").use { WavReader.readSamples(it) }

    @Test
    fun audit() {
        start()
        val config = activity.resources.configuration
        val size = args.getString("size") ?: SizeClass.of(config.screenWidthDp, config.screenHeightDp).name.lowercase()
        val font = "%.1f".format(Locale.ROOT, config.fontScale)
        // A landscape size that runs in portrait would pass with the wrong layout (M13a-1 first run).
        if (args.getString("size") != null) assertEquals("$size: screen ${config.screenWidthDp}x${config.screenHeightDp} dp", size.endsWith("-land"), config.screenWidthDp > config.screenHeightDp)
        val locales = (args.getString("locales") ?: "en,pt-PT,de,fr,it,es").split(',').map(Locale::forLanguageTag)
        val only = args.getString("only")?.split(',')?.toSet()
        val capture = args.getString("capture") ?: if (font == "1.0") "en" else "none"
        val dir = File(activity.filesDir, "ui-audit").apply { mkdirs() }
        val all = AuditScenes(activity, take()).all()
        // An unknown name in `only` would audit nothing and still pass (M13a-1 review).
        val unknown = only.orEmpty() - all.map { it.name }.toSet()
        check(unknown.isEmpty()) { "only: unknown scene names $unknown" }
        val scenes = all.filter { only == null || it.name in only }
        val findings = mutableListOf<Finding>()
        // Each scene's findings are appended as soon as it ends, so a crash or stop loses only that scene (user, 2026-12-07).
        val out = File(dir, "findings-$size-f$font.tsv").apply { writeText("") }
        fun save(list: List<Finding>) {
            if (list.isNotEmpty()) out.appendText(list.joinToString("") { "${it.kind}\t${it.scene}\t$size\t${it.locale}\tf$font\t${it.detail.replace('\t', ' ').replace('\n', ' ')}\n" })
        }
        var covered = 0
        for (locale in locales) {
            val undo = ScreenText.useLocale(activity, locale)
            try {
                for (scene in scenes) {
                    val found = try {
                        show(scene, locale)
                    } catch (e: Throwable) {
                        listOf(Finding("error", scene.name, locale.toLanguageTag(), "${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()}"))
                    }
                    findings += found
                    if (found.none { it.kind == "error" }) covered++
                    val english = locale.language == "en"
                    if (capture == "all" || (capture == "en" && english)) {
                        shoot(File(dir, "shots/${scene.name}-$size.png"))
                    } else if (found.any { it.kind != "target" } && capture != "none" || found.any { it.kind != "target" } && font != "1.0") {
                        // A text finding in another language or font: keep a shot to look at.
                        shoot(File(dir, "findings/${scene.name}-$size-${locale.toLanguageTag()}-f$font.png"))
                    }
                    save(found)
                    if (found.none { it.kind == "error" }) {
                        val under = underNav(scene.name, locale)
                        findings += under
                        save(under)
                        // The end of each list, to show nothing ends under the bar (M13a-3 Done when 2).
                        if (capture == "all" || (capture == "en" && english) || under.isNotEmpty()) {
                            shoot(File(dir, "ends/${scene.name}-$size-${locale.toLanguageTag()}-f$font.png"))
                        }
                    }
                    shown = null
                    rule.waitForIdle()
                    // The next shot must not catch this scene's last frame: wait for the empty window.
                    waitBlank()
                }
            } finally {
                undo()
            }
        }
        val total = scenes.size * locales.size
        Log.i(TAG, "covered $covered of $total scene×language at $size font $font: ${findings.size} findings")
        assertEquals("scenes that could not be shown (see error findings)", total, covered)
        assertTrue("${findings.size} UI findings at $size font $font (see findings-$size-f$font.tsv)", findings.isEmpty())
    }

    /** Each check fails on its planted fault, and the good examples pass. */
    @Test
    fun plantedFaultsAreCaught() {
        start()
        val long = "A label far too long to fit in this narrow box"
        val planted = listOf(
            Scene("plant_ellipsized") { Box(Modifier.width(80.dp)) { Text(long, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
            Scene("plant_overflow") { Box(Modifier.width(80.dp)) { NoWrapText(long, OuverType.Body) } },
            Scene("plant_clipped") { Box(Modifier.height(12.dp).clipToBounds()) { Text(long) } },
            Scene("plant_target") { Box(Modifier.size(24.dp).clickable {}) },
            Scene("good") {
                Column {
                    Text("Fine")
                    Box(Modifier.size(48.dp).clickable {})
                    // Centred text in a box that wraps it: once a false overflow.
                    Text("A centred line", textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 40.dp))
                }
            },
        )
        val en = Locale.ENGLISH
        val found = planted.associate { it.name to show(it, en) }
        found.values.flatten().forEach { Log.i(TAG, "planted ${it.scene} ${it.kind} ${it.detail}") }
        val kinds = found.mapValues { (_, f) -> f.map { it.kind }.toSet() }
        Log.i(TAG, "planted: $kinds")
        assertTrue("ellipsized not caught: $kinds", "ellipsized" in kinds.getValue("plant_ellipsized"))
        // The semantics layout of unwrapped text is measured wrapped at its box, so text too wide
        // for its box shows as lines below the box ("cut"): the same fault, caught.
        assertTrue("overflow not caught: $kinds", kinds.getValue("plant_overflow").any { it == "overflow" || it == "clipped" || it == "cut" })
        assertTrue("clipped not caught: $kinds", kinds.getValue("plant_clipped").any { it == "clipped" || it == "cut" })
        assertTrue("small target not caught: $kinds", "target" in kinds.getValue("plant_target"))
        assertTrue("good example flagged: $kinds", kinds.getValue("good").isEmpty())
    }

    private companion object {
        const val TAG = "UiAudit"
        const val MIN_TARGET_DP = 48f
        const val SCROLL_STEPS = 8
        const val SLACK = 0.5f
        const val SHOT_TRIES = 30
        const val SHOT_GAP_MS = 100L
        const val LIGHT = 200
        const val TAKE = "george-held-a-medium"
        /** The pill is 64 dp high around 48 dp tabs. */
        const val PILL_INSET_DP = 8f

        /** More than a segmented choice holds (3), fewer than the pill's 5 tabs. */
        const val PILL_MIN_TABS = 4
        const val BIG_SCROLL = 100_000f
    }
}
