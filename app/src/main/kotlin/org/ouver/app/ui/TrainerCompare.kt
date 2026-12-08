package org.ouver.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import org.ouver.app.R
import org.ouver.app.trainer.CompareReference
import org.ouver.app.trainer.CompareUi
import org.ouver.app.trainer.TrainerPage
import org.ouver.app.trainer.TrainerUi
import org.ouver.app.ui.design.ChoiceGrid
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.GoalStrip
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.largeFont
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverSegmented
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.SegmentOption
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TakeLanes
import org.ouver.app.ui.design.WordCard
import org.ouver.core.trainer.Exercise
import org.ouver.core.trainer.HissGoal
import org.ouver.core.trainer.Lane
import org.ouver.core.trainer.SoundInventory
import org.ouver.core.trainer.VoiceGoal
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The comparison view and the practice-word picker (M09d), built from the approved mockups in
 * docs/mockups/screens/m09d/ (phones.png frames 1 to 4, tablets.png frames 1 and 2) and laid out
 * per size class as notes.md there describes.
 */

// Compare.

@Composable
internal fun ComparePage(ui: TrainerUi, a: TrainerActions) {
    val c = ui.compare ?: return
    val size = LocalSizeClass.current
    val header = @Composable {
        BackHeader(stringResource(R.string.trainer_compare_title), stringResource(R.string.nav_back), a.onCloseCompare)
    }
    if (!size.isLandscape) {
        PageColumn {
            header()
            CompareSubtitle(c.exercise)
            if (size.isTablet) SoundCard(c.exercise, Size.Drawing)
            CompareStrips(ui, c, a, tall = size.isTablet)
            CompareNotes(ui, c)
            CompareActions(a)
        }
    } else {
        // Landscape: sound, difference and actions left; switch and strips right (tablets.png frame 1).
        Column(Modifier.fillMaxSize().padding(horizontal = Space.S1)) {
            header()
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                Column(
                    Modifier.weight(if (size.isTablet) 0.42f else 0.4f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    CompareSubtitle(c.exercise)
                    if (size.isTablet) SoundCard(c.exercise, Size.Drawing)
                    CompareNotes(ui, c)
                    CompareActions(a)
                }
                Column(
                    Modifier.weight(if (size.isTablet) 0.58f else 0.6f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) { CompareStrips(ui, c, a, tall = size.isTablet) }
            }
        }
    }
}

/** "“da”, as in dark" under the title. */
@Composable
private fun CompareSubtitle(e: Exercise) {
    val text = exerciseText(e)
    val hint = exerciseLook(e).hint
    SubText(
        if (hint != null) stringResource(R.string.trainer_compare_sound_hint, text, stringResource(R.string.trainer_as_in, hint))
        else stringResource(R.string.trainer_compare_sound, text),
    )
}

/** The reference switch, the no-voice card, the goal and the two takes. */
@Composable
private fun ColumnScope.CompareStrips(ui: TrainerUi, c: CompareUi, a: TrainerActions, tall: Boolean) {
    if (c.modelOffered) {
        OuverSegmented(
            listOf(
                SegmentOption(stringResource(R.string.trainer_ref_best), OuverIcons.Check),
                SegmentOption(stringResource(R.string.trainer_ref_model), OuverIcons.User),
            ),
            selected = if (c.reference == CompareReference.MODEL) 1 else 0,
            onSelect = { a.onCompareWith(if (it == 1) CompareReference.MODEL else CompareReference.BEST) },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    if (c.noVoice) {
        OuverCard(Modifier.fillMaxWidth(), accent = OuverColor.Amber) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                OuverIcon(OuverIcons.Alert, OuverColor.Amber, size = Size.Icon)
                Text(stringResource(R.string.trainer_no_voice, stringResource(languageName(ui.language))), style = OuverType.BodySmall, color = OuverColor.Text1)
            }
        }
    }
    val cmp = c.comparison
    // The shared axis: the aligned one when there is a reference, else this take's own.
    val takePoints = cmp?.a ?: c.take.points
    val takeVowelAt = c.take.vowelStart?.let { v -> if (cmp == null) v else cmp.indexA.indexOfFirst { it >= v }.takeIf { it >= 0 } }
    val laneNames = listOf(
        stringResource(R.string.trainer_lane_loud), stringResource(R.string.trainer_lane_voice),
        stringResource(R.string.trainer_lane_hiss), stringResource(R.string.trainer_lane_vowel),
    )
    c.goal?.let { goal ->
        val length = takePoints.size
        val vowelAt = takeVowelAt ?: (length / 3)
        GoalStrip(
            title = stringResource(R.string.trainer_goal),
            subtitle = stringResource(R.string.trainer_goal_sub, exerciseText(c.exercise)),
            laneNames = laneNames.drop(1),
            voiceText = stringResource(voiceGoalText(goal.voice)),
            voiceZone = goal.voiceZone(vowelAt, length),
            hissText = hissGoalText(goal.hiss)?.let { stringResource(it) },
            hissZone = goal.hissZone(vowelAt, length),
            vowelAt = vowelAt,
            vowelLetter = goal.vowel,
            length = length,
            tall = tall,
        )
    }
    val thisTry = stringResource(R.string.trainer_this_try)
    TakeLanes(
        title = thisTry, time = stringResource(R.string.trainer_just_now), dot = OuverColor.Amber,
        points = takePoints, vowelAt = takeVowelAt, vowelLetter = c.takeVowel,
        mark = cmp?.mark, markLabel = stringResource(R.string.trainer_most_different),
        laneNames = laneNames, tall = tall, description = stringResource(R.string.trainer_strip_desc, thisTry),
    )
    val ref = c.referenceStrip
    if (ref != null && cmp != null) {
        val model = c.reference == CompareReference.MODEL
        val title = stringResource(if (model) R.string.trainer_ref_model else R.string.trainer_ref_best)
        val refVowelAt = ref.vowelStart?.let { v -> cmp.indexB.indexOfFirst { it >= v }.takeIf { it >= 0 } }
        TakeLanes(
            title = title,
            time = if (model) stringResource(R.string.trainer_made_on_phone) else c.referenceAtMs?.let { remember(it) { shortTime(it) } },
            dot = OuverColor.Teal,
            points = cmp.b, vowelAt = refVowelAt, vowelLetter = c.referenceVowel,
            mark = cmp.mark, markLabel = null,
            laneNames = laneNames, tall = tall, description = stringResource(R.string.trainer_strip_desc, title),
        )
    }
}

/** The difference line, and the line that explains the reference (model voice, first try, loading). */
@Composable
private fun CompareNotes(ui: TrainerUi, c: CompareUi) {
    val cmp = c.comparison
    if (cmp != null) {
        OuverCard(Modifier.fillMaxWidth(), accent = OuverColor.Amber) {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                OuverIcon(OuverIcons.Info, OuverColor.Amber, size = Size.Icon)
                Text(stringResource(differenceText(cmp.lane, cmp.more, c.reference == CompareReference.MODEL)), style = OuverType.BodySmall, color = OuverColor.Text1)
            }
        }
    }
    when {
        c.loading -> SubText(stringResource(R.string.trainer_compare_loading))
        c.noBest -> SubText(stringResource(R.string.trainer_no_best))
        c.reference == CompareReference.MODEL -> SubText(stringResource(R.string.trainer_model_note, exerciseText(c.exercise)))
    }
}

@Composable
private fun CompareActions(a: TrainerActions) {
    ActionRow(listOf(true, false)) { again, m ->
        if (again) OuverButton(stringResource(R.string.trainer_try_again), a.onTryAgain, m)
        else OuverButton(stringResource(R.string.trainer_back_to_result), a.onCloseCompare, m, kind = ButtonKind.GHOST)
    }
}

private fun voiceGoalText(v: VoiceGoal): Int = when (v) {
    VoiceGoal.BEFORE_POP -> R.string.trainer_goal_voice_before_pop
    VoiceGoal.WITH_POP -> R.string.trainer_goal_voice_with_pop
    VoiceGoal.AFTER_SHORT_POP -> R.string.trainer_goal_voice_after_short_pop
    VoiceGoal.AFTER_PUFF -> R.string.trainer_goal_voice_after_puff
    VoiceGoal.AFTER_HISS -> R.string.trainer_goal_voice_after_hiss
    VoiceGoal.WITH_HISS -> R.string.trainer_goal_voice_with_hiss
    VoiceGoal.HUM -> R.string.trainer_goal_voice_hum
    VoiceGoal.ON -> R.string.trainer_goal_voice_on
}

private fun hissGoalText(h: HissGoal): Int? = when (h) {
    HissGoal.NONE -> null
    HissGoal.SHORT_POP -> R.string.trainer_goal_hiss_short_pop
    HissGoal.PUFF -> R.string.trainer_goal_hiss_puff
    HissGoal.LONG -> R.string.trainer_goal_hiss_long
}

/** What differs most in the marked stretch: the lane, whether this take has more of it, and the reference. */
internal fun differenceText(lane: Lane, more: Boolean, model: Boolean): Int = when (lane) {
    Lane.VOICE -> if (more) {
        if (model) R.string.trainer_diff_voice_more_model else R.string.trainer_diff_voice_more_best
    } else {
        if (model) R.string.trainer_diff_voice_less_model else R.string.trainer_diff_voice_less_best
    }
    Lane.HISS -> if (more) {
        if (model) R.string.trainer_diff_hiss_more_model else R.string.trainer_diff_hiss_more_best
    } else {
        if (model) R.string.trainer_diff_hiss_less_model else R.string.trainer_diff_hiss_less_best
    }
    Lane.LOUD -> if (more) {
        if (model) R.string.trainer_diff_loud_more_model else R.string.trainer_diff_loud_more_best
    } else {
        if (model) R.string.trainer_diff_loud_less_model else R.string.trainer_diff_loud_less_best
    }
}

/** "Tue 14:02" in the phone's own format. */
private fun shortTime(ms: Long): String {
    val locale = Locale.getDefault()
    val pattern = android.text.format.DateFormat.getBestDateTimePattern(locale, "EEEHm")
    return SimpleDateFormat(pattern, locale).format(Date(ms))
}

// My words.

/** A filter of the word list: all words, the chosen ones, or the words starting with one sound group. */
private const val FILTER_ALL = "all"
private const val FILTER_CHOSEN = "chosen"

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WordsPage(ui: TrainerUi, a: TrainerActions) {
    val size = LocalSizeClass.current
    var filter by rememberSaveable { mutableStateOf(FILTER_ALL) }
    val words = ui.words
    val inventory = remember(ui.language) { SoundInventory.of(ui.language) }
    // Sound groups by where in the mouth the first sound is made, in the order of the list.
    val groups = remember(words, inventory) {
        words?.exercises.orEmpty().groupBy { e -> e.consonant?.let { inventory.consonant(it)?.place?.name } ?: "" }
            .mapValues { (_, list) -> list.mapNotNull { it.consonant }.distinct() }
    }
    val chosenIds = ui.progress.of(ui.language).words
    val shown = when (filter) {
        FILTER_ALL -> words?.exercises.orEmpty()
        FILTER_CHOSEN -> ui.chosen
        else -> words?.exercises.orEmpty().filter { e -> e.consonant in groups[filter].orEmpty() }
    }
    val filters = listOf(FILTER_ALL to stringResource(R.string.trainer_words_all), FILTER_CHOSEN to stringResource(R.string.trainer_words_chosen)) +
        groups.filterKeys { it.isNotEmpty() }.map { (k, cs) -> k to cs.joinToString(" ") }
    val columns = when (size) {
        // One word a row at a larger font size on a phone: two did not fit "summer · not scored" (M13a-4).
        SizeClass.PHONE_PORTRAIT -> if (largeFont()) 1 else 2
        // Landscape phones take two at a larger font size: three cut "summer" (M13a-5).
        SizeClass.PHONE_LANDSCAPE -> if (largeFont()) 2 else 3
        SizeClass.TABLET_LANDSCAPE -> 4
        else -> 3
    }
    val header = @Composable {
        BackHeader(stringResource(R.string.trainer_words_title), stringResource(R.string.nav_back), { a.onPage(TrainerPage.MAP) }, trailing = { LanguageChip(ui, a) })
    }
    val list = @Composable { modifier: Modifier ->
        Column(modifier.fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
            if (words == null) {
                SubText(stringResource(R.string.trainer_words_missing))
            } else if (shown.isEmpty()) {
                SubText(stringResource(R.string.trainer_words_none))
            } else if (filter == FILTER_CHOSEN) {
                WordGrid(shown, chosenIds, columns, a)
            } else {
                shown.groupBy { it.consonant.orEmpty() }.forEach { (c, list) ->
                    NoWrapText(stringResource(R.string.trainer_words_starts, c), OuverType.LabelSmall, color = OuverColor.Text2)
                    WordGrid(list, chosenIds, columns, a)
                }
            }
        }
    }
    if (!size.isLandscape) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = if (size.isTablet) Space.S6 else Space.S4).padding(bottom = Space.NavClearance),
            verticalArrangement = Arrangement.spacedBy(Space.S3),
        ) {
            header()
            SubText(stringResource(R.string.trainer_words_sub))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                filters.forEach { (k, label) -> OuverChip(label, onClick = { filter = k }, active = filter == k) }
            }
            list(Modifier.weight(1f).fillMaxWidth())
            WordsBar(ui, a)
        }
    } else {
        // Landscape: the filter list left (30% phone, 28% tablet), the grid and its bar right.
        Column(Modifier.fillMaxSize().padding(horizontal = Space.S1)) {
            header()
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                Column(
                    Modifier.weight(if (size.isTablet) 0.28f else 0.3f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S2),
                ) {
                    SubText(stringResource(R.string.trainer_words_sub))
                    filters.forEach { (k, label) -> OuverChip(label, Modifier.fillMaxWidth(), onClick = { filter = k }, active = filter == k) }
                }
                Column(
                    Modifier.weight(if (size.isTablet) 0.72f else 0.7f).fillMaxHeight().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    list(Modifier.weight(1f).fillMaxWidth())
                    WordsBar(ui, a)
                }
            }
        }
    }
}

/**
 * Words in rows of up to [max] equal cards, fewer where that leaves none alone on the last row; a
 * card still alone (two columns, an odd count) takes the full width (M13a-5).
 */
@Composable
private fun WordGrid(list: List<Exercise>, chosen: List<String>, max: Int, a: TrainerActions) {
    val notScored = stringResource(R.string.trainer_word_not_scored)
    val columns = ChoiceGrid.columnsUpTo(list.size, max)
    Column(verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        list.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                row.forEach { e ->
                    WordCard(
                        word = exerciseText(e),
                        detail = if (e.scored) e.consonant.orEmpty() else notScored,
                        chosen = e.id in chosen,
                        scored = e.scored,
                        onClick = { a.onToggleWord(e.id) },
                        modifier = Modifier.weight(1f),
                    )
                }
                if (row.size > 1) repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The count of chosen words and Practise, disabled with none chosen. */
@Composable
private fun WordsBar(ui: TrainerUi, a: TrainerActions) {
    val n = ui.chosen.size
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            Column(Modifier.weight(1f)) {
                CardTitle(pluralStringResource(R.plurals.trainer_words_count, n, n))
                NoWrapText(stringResource(R.string.trainer_words_order), OuverType.LabelSmall, color = OuverColor.Text3)
            }
            OuverButton(stringResource(R.string.trainer_words_practise), a.onPractiseWords, enabled = n > 0)
        }
    }
}
