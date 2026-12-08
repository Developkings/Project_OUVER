package org.ouver.app.ui.design

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pure rules behind the components: size classes, the UI scale, word truncation, choice grids. */
class LayoutRulesTest {

    @Test
    fun sizeClassComesFromTheWindow() {
        assertEquals(SizeClass.PHONE_PORTRAIT, SizeClass.of(360, 800))
        assertEquals(SizeClass.PHONE_LANDSCAPE, SizeClass.of(800, 360))
        assertEquals(SizeClass.TABLET_PORTRAIT, SizeClass.of(800, 1280))
        assertEquals(SizeClass.TABLET_LANDSCAPE, SizeClass.of(1280, 800))
        // A large phone stays a phone; the tablet line is a smallest width of 600 dp.
        assertEquals(SizeClass.PHONE_PORTRAIT, SizeClass.of(599, 1000))
        assertEquals(SizeClass.TABLET_PORTRAIT, SizeClass.of(600, 960))
    }

    @Test
    fun scaleGrowsWithinAClassAndNeverShrinksTouchTargets() {
        assertEquals(1f, SizeClass.scale(360, 800), 0.001f)
        assertEquals(1f, SizeClass.scale(320, 640), 0.001f)
        assertEquals(412f / 360f, SizeClass.scale(412, 915), 0.001f)
        assertEquals(1.2f, SizeClass.scale(560, 1200), 0.001f)
        assertEquals(1f, SizeClass.scale(1280, 800), 0.001f)
    }

    @Test
    fun wordCutKeepsWholeWords() {
        assertEquals("Five works", WordCut.cut("Five works", 20))
        assertEquals("Five works…", WordCut.cut("Five works. I'll bring the tickets", 14))
        assertEquals("Five…", WordCut.cut("Five works", 7))
        assertEquals("Donaudampfsc…", WordCut.cut("Donaudampfschifffahrt", 12))
        assertEquals("…", WordCut.cut("Five", 0))
        assertTrue(WordCut.cut("a b c d e f", 5).endsWith(WordCut.ELLIPSIS))
    }

    @Test
    fun choiceGridLeavesNoneAloneOnARow() {
        assertEquals(listOf(1, 2, 3, 2, 3, 3), (1..6).map(ChoiceGrid::columns))
        for (count in 2..6) {
            val columns = ChoiceGrid.columns(count)
            assertTrue("$count items in $columns columns leave one alone", count % columns != 1)
        }
    }

    @Test
    fun wordGridsLeaveNoneAloneWhereTheyCan() {
        // count to max columns -> columns
        assertEquals(4, ChoiceGrid.columnsUpTo(4, 4))
        assertEquals(3, ChoiceGrid.columnsUpTo(5, 4)) // 3+2, not 4+1
        assertEquals(2, ChoiceGrid.columnsUpTo(4, 3)) // 2+2, not 3+1
        assertEquals(2, ChoiceGrid.columnsUpTo(5, 2)) // two columns: one stays alone, at full width
        for (max in 2..4) for (count in max + 1..20) {
            val c = ChoiceGrid.columnsUpTo(count, max)
            val avoidable = (2..max).any { count % it != 1 }
            assertTrue("$count words in $c columns (max $max) leave one alone", c in 2..max && (count % c != 1 || !avoidable))
        }
    }

    @Test
    fun percentFollowsTheLocale() {
        assertEquals("87%", Units.percent(87, java.util.Locale.ENGLISH))
        // French puts a (narrow) no-break space before the sign, so the number never wraps apart from it.
        val fr = Units.percent(87, java.util.Locale.FRENCH)
        assertTrue(fr, fr.startsWith("87") && fr.endsWith("%") && fr.length == 4 && !fr[2].isLetterOrDigit() && fr[2] != ' ')
    }

    @Test
    fun numbersAndUnitsAreJoinedByANoBreakSpace() {
        assertEquals("41 MB", Units.megabytes(41, "MB"))
    }
}
