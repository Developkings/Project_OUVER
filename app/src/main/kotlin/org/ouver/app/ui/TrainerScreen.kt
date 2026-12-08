package org.ouver.app.ui

import android.annotation.SuppressLint
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import org.ouver.app.ui.design.sideColumnWidth
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.R
import org.ouver.app.trainer.AttemptResult
import org.ouver.app.trainer.CalibrationRefusal
import org.ouver.app.trainer.CalibrationUi
import org.ouver.app.trainer.CompareReference
import org.ouver.app.trainer.MicProblem
import org.ouver.app.trainer.TrainerMessage
import org.ouver.app.trainer.TrainerPage
import org.ouver.app.trainer.TrainerUi
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.LoadingArea
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CalibrationStep
import org.ouver.app.ui.design.CaptureButton
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.CellLook
import org.ouver.app.ui.design.ChoiceRows
import org.ouver.app.ui.design.Equalizer
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalMotion
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.MapCellChip
import org.ouver.app.ui.design.MapKey
import org.ouver.app.ui.design.MeterRow
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.MouthDrawing
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.largeFont
import org.ouver.app.ui.design.WrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.ReachedRing
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TextLink
import org.ouver.app.ui.design.TrainerWarning
import org.ouver.app.ui.design.VowelArea
import org.ouver.core.trainer.CellState
import org.ouver.core.trainer.Exercise
import org.ouver.core.trainer.HissKind
import org.ouver.core.trainer.MapCell
import org.ouver.core.trainer.Measured
import org.ouver.core.trainer.SoundInventory
import org.ouver.core.trainer.TrainerLanguage
import org.ouver.core.trainer.VowelCalibration

/** What the trainer's pages can ask for. */
data class TrainerActions(
    val onLanguage: (TrainerLanguage) -> Unit,
    val onPage: (TrainerPage) -> Unit,
    val onNext: () -> Unit,
    val onTryAgain: () -> Unit,
    val onPractised: () -> Unit,
    val onSkip: () -> Unit,
    val onPractise: (Exercise) -> Unit,
    val onSelect: (String) -> Unit,
    val onRecordStep: (Int) -> Unit,
    val onStopStep: () -> Unit,
    val onSaveCalibration: () -> Unit,
    val onAllowMic: () -> Unit,
    val onRetryMic: () -> Unit,
    val onVibrate: (Boolean) -> Unit,
    val onDismissMessage: () -> Unit,
    /** Start on the practice-aid notice, or the notice closed by the user (M09b). */
    val onAcceptNotice: () -> Unit,
    /** The "A practice aid" line: opens the notice again. */
    val onShowNotice: () -> Unit,
    /** The comparison of the last take (M09d), its reference switch, and back to the result. */
    val onCompare: () -> Unit = {},
    val onCompareWith: (CompareReference) -> Unit = {},
    val onCloseCompare: () -> Unit = {},
    /** My words (M09d): choose or unchoose a word, and practise the chosen ones. */
    val onToggleWord: (String) -> Unit = {},
    val onPractiseWords: () -> Unit = {},
)

/**
 * The speech trainer (m09 mockups, phones.png frames 1 to 7 and tablets.png frames 1 to 3), laid
 * out per size class as docs/mockups/screens/m09/notes.md describes. The practice-aid notice
 * (phones frame 8, tablets frame 4) shows on top before first use and from "A practice aid".
 */
@Composable
fun TrainerScreen(ui: TrainerUi, a: TrainerActions) {
    val motion = LocalMotion.current
    AnimatedContent(
        targetState = ui.page,
        transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Short)) },
        label = "trainer",
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        when (page) {
            TrainerPage.PRACTICE -> PracticePage(ui, a)
            TrainerPage.CALIBRATION -> CalibrationPage(ui, a)
            TrainerPage.MAP -> MapPage(ui, a)
            TrainerPage.COMPARE -> ComparePage(ui, a)
            TrainerPage.WORDS -> WordsPage(ui, a)
        }
    }
    if (ui.notice) PracticeAidNotice(ui, a)
}

/**
 * The practice-aid notice (M09b; phones.png frame 8, tablets.png frame 4): a bottom sheet on phones
 * in portrait, a centred dialog elsewhere ([OuverDialog]). Closing it counts as Start. The vibration
 * row is left out on a device without a vibration motor.
 */
@Composable
private fun PracticeAidNotice(ui: TrainerUi, a: TrainerActions) {
    OuverDialog(a.onAcceptNotice, stringResource(R.string.add_close), actions = {
        Gap(Space.S4)
        OuverButton(stringResource(R.string.trainer_notice_start), a.onAcceptNotice, Modifier.fillMaxWidth())
    }) {
        DeviceIcon(OuverIcons.Trainer)
        Gap(Space.S3)
        PageTitle(stringResource(R.string.trainer_notice_title))
        Gap(Space.S2)
        SubText(stringResource(R.string.trainer_notice_lead))
        Gap(Space.S4)
        NoticeFact(OuverIcons.Check, bolded(stringResource(R.string.trainer_notice_checks), stringResource(R.string.trainer_notice_checks_bold)))
        Gap(Space.S3)
        NoticeFact(OuverIcons.Info, AnnotatedString(stringResource(R.string.trainer_notice_wrong)))
        Gap(Space.S3)
        NoticeFact(OuverIcons.Lock, AnnotatedString(stringResource(R.string.trainer_notice_private)))
        Gap(Space.S4)
        if (ui.canVibrate) {
            OuverCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                    Column(Modifier.weight(1f)) {
                        CardTitle(stringResource(R.string.trainer_notice_vibrate))
                        SubText(stringResource(R.string.trainer_notice_vibrate_sub))
                    }
                    OuverToggle(ui.vibrate, a.onVibrate, stringResource(R.string.trainer_vibrate_description))
                }
            }
        }
    }
}

@Composable
private fun NoticeFact(icon: androidx.compose.ui.graphics.vector.ImageVector, text: AnnotatedString) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        OuverIcon(icon, OuverColor.Teal)
        androidx.compose.material3.Text(text, Modifier.weight(1f), color = OuverColor.Text2, style = OuverType.BodySmall)
    }
}

/** [text] with its part [bold] in the strong text colour; plain when the part is not found (a translation). */
private fun bolded(text: String, bold: String): AnnotatedString = buildAnnotatedString {
    val at = text.indexOf(bold)
    if (bold.isEmpty() || at < 0) {
        append(text)
        return@buildAnnotatedString
    }
    append(text.substring(0, at))
    withStyle(SpanStyle(color = OuverColor.Text1, fontWeight = FontWeight.SemiBold)) { append(bold) }
    append(text.substring(at + bold.length))
}

/** Page padding: the pill needs room under portrait pages; landscape has the rail instead. */
@Composable
internal fun PageColumn(scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val size = LocalSizeClass.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier
                .then(if (size == SizeClass.TABLET_PORTRAIT) Modifier.widthIn(max = Size.ContentMax) else Modifier)
                .fillMaxHeight()
                .padding(horizontal = if (size.isLandscape) Space.S1 else if (size.isTablet) Space.S6 else Space.S4)
                .then(if (scroll) Modifier.fadingScroll() else Modifier)
                .padding(bottom = if (size.isLandscape) Space.S3 else Space.NavClearance),
            verticalArrangement = Arrangement.spacedBy(Space.S3),
            content = content,
        )
    }
}

// Practice.

@Composable
private fun PracticePage(ui: TrainerUi, a: TrainerActions) {
    val size = LocalSizeClass.current
    val exercise = ui.exercise
    if (!size.isLandscape) {
        PageColumn {
            PracticeHeader(ui, a)
            Notices(ui, a)
            if (exercise == null) {
                NoExercise(ui, a)
            } else {
                val drawing = when {
                    size.isTablet -> Size.DrawingTablet
                    !exercise.scored -> Size.DrawingLarge
                    else -> Size.Drawing
                }
                SoundCard(exercise, drawing)
                if (size.isTablet) {
                    LiveArea(ui, a, exercise, sideBySide = true)
                } else {
                    LiveArea(ui, a, exercise, sideBySide = false)
                }
                ListenBar(ui, a)
            }
        }
    } else {
        // Landscape: drawing on the left, meters, vowel area or result on the right (tablets frame 1).
        Column(Modifier.fillMaxSize().padding(horizontal = Space.S1)) {
            PracticeHeader(ui, a)
            Notices(ui, a)
            if (exercise == null) {
                NoExercise(ui, a)
                return@Column
            }
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    SoundCard(exercise, if (size.isTablet) Size.DrawingTablet else Size.Drawing)
                    if (size.isTablet) ListenBar(ui, a)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    LiveArea(ui, a, exercise, sideBySide = false)
                    if (!size.isTablet) ListenBar(ui, a)
                }
            }
        }
    }
}

@Composable
private fun PracticeHeader(ui: TrainerUi, a: TrainerActions) {
    Row(
        Modifier.fillMaxWidth().padding(top = Space.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        Column(Modifier.weight(1f)) {
            PageTitle(stringResource(R.string.trainer_title))
            // "A practice aid" opens the notice again (m09 mockups, frame 8 caption).
            Row(
                Modifier.heightIn(min = Size.Hit).clickable(onClickLabel = stringResource(R.string.trainer_aid_open), role = Role.Button, onClick = a.onShowNotice),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S1),
            ) {
                OuverIcon(OuverIcons.Info, OuverColor.Text2, size = Size.IconSmall)
                WrapText(stringResource(R.string.trainer_aid), OuverType.LabelSmall, Modifier.weight(1f, fill = false), color = OuverColor.Text2)
            }
        }
        LanguageChip(ui, a)
        OuverIconButton(OuverIcons.Grid, stringResource(R.string.trainer_open_map), { a.onPage(TrainerPage.MAP) }, soft = true)
    }
}

/** The language practised; tapping switches to the other one. */
@Composable
internal fun LanguageChip(ui: TrainerUi, a: TrainerActions) {
    val other = if (ui.language == TrainerLanguage.EN) TrainerLanguage.PT else TrainerLanguage.EN
    OuverChip(stringResource(languageName(ui.language)), icon = OuverIcons.Globe, onClick = { a.onLanguage(other) })
}

internal fun languageName(l: TrainerLanguage) = when (l) {
    TrainerLanguage.EN -> R.string.trainer_lang_en
    TrainerLanguage.PT -> R.string.trainer_lang_pt
}

@Composable
private fun Notices(ui: TrainerUi, a: TrainerActions) {
    val message = ui.message ?: return
    val text = when (message) {
        TrainerMessage.PROGRESS_SET_ASIDE -> R.string.trainer_msg_set_aside
        TrainerMessage.PROGRESS_NEWER -> R.string.trainer_msg_newer
        TrainerMessage.SAVE_FAILED -> R.string.trainer_msg_save_failed
    }
    Banner(stringResource(text), BannerKind.ERROR, action = { TextLink(stringResource(R.string.trainer_dismiss), a.onDismissMessage) })
}

@Composable
private fun NoExercise(ui: TrainerUi, a: TrainerActions) {
    // M13a-4: the ring while the exercises load, not an empty page.
    if (!ui.loaded) {
        LoadingArea(Modifier.fillMaxWidth().padding(top = Space.S12))
        return
    }
    OuverCard(Modifier.fillMaxWidth()) {
        if (ui.set == null) {
            CardTitle(stringResource(R.string.trainer_no_set_title))
            Gap(Space.S2)
            SubText(stringResource(R.string.trainer_no_set_body))
        } else {
            SubText(stringResource(R.string.trainer_all_done))
        }
        Gap(Space.S3)
        OuverButton(stringResource(R.string.trainer_record_vowels), { a.onPage(TrainerPage.CALIBRATION) }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, icon = OuverIcons.Mic)
    }
}

/** The text of an exercise, from its string key; the id when this build has no such string. */
@SuppressLint("DiscouragedApi")
@Composable
internal fun exerciseText(e: Exercise): String {
    val context = LocalContext.current
    // The key comes from the exercise file, so it is looked up by name (M09b checks every key exists).
    val id = remember(e.stringKey) { context.resources.getIdentifier(e.stringKey, "string", context.packageName) }
    return if (id != 0) stringResource(id) else e.id
}

/**
 * The exercise's resources looked up by name (M09b): its drawing, its "as in" word (syllables) and
 * the cues of its drawing. A missing one gives 0, null or an empty list, never a crash;
 * scripts/check-trainer-content.mjs makes sure none is missing in a build.
 */
@SuppressLint("DiscouragedApi")
@Composable
internal fun exerciseLook(e: Exercise): ExerciseLook {
    val context = LocalContext.current
    return remember(e.id, e.drawing, e.stringKey) {
        val res = context.resources
        val pkg = context.packageName
        val hint = res.getIdentifier("${e.stringKey}_hint", "string", pkg).takeIf { it != 0 }?.let { res.getString(it) }
        val cues = res.getIdentifier("trainer_cue_${e.drawing}", "array", pkg).takeIf { it != 0 }?.let { res.getStringArray(it).toList() }
        ExerciseLook(res.getIdentifier(e.drawing, "drawable", pkg), hint, cues.orEmpty())
    }
}

internal data class ExerciseLook(val drawing: Int, val hint: String?, val cues: List<String>)

/** "as in dark", with the word in the strong text colour. */
@Composable
internal fun asIn(word: String): AnnotatedString = bolded(stringResource(R.string.trainer_as_in, word), word)

/** The cues under a drawing (mockup: "Tongue tip up · Short pop · Voice on at once"). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Cues(cues: List<String>) {
    if (cues.isEmpty()) return
    FlowRow(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
        verticalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        cues.forEach { cue ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S1)) {
                ToneDot(OuverColor.Teal)
                NoWrapText(cue, OuverType.LabelSmall, color = OuverColor.Text1)
            }
        }
    }
}

/** A map unit as text: "syl:t+a" is "ta", "word:dog" is "dog". */
private fun unitText(unit: String): String =
    if (unit.startsWith("syl:")) unit.removePrefix("syl:").replace("+", "") else unit.removePrefix("word:")

@Composable
internal fun SoundCard(exercise: Exercise, drawing: Dp) {
    val text = exerciseText(exercise)
    val look = exerciseLook(exercise)
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            TitleText(text, OuverType.StateTitle, color = OuverColor.Text1)
            Column(Modifier.weight(1f)) {
                NoWrapText(stringResource(R.string.trainer_say, text), OuverType.Label, color = OuverColor.Text2)
                look.hint?.let { androidx.compose.material3.Text(asIn(it), color = OuverColor.Text2, style = OuverType.LabelSmall, maxLines = 1) }
            }
            if (!exercise.scored) OuverChip(stringResource(R.string.trainer_not_scored))
        }
        Gap(Space.S3)
        MouthDrawing(look.drawing, drawing, stringResource(R.string.trainer_drawing, text))
        if (look.cues.isNotEmpty()) {
            Gap(Space.S2)
            Cues(look.cues)
        }
    }
}

/** Meters and vowel area, or the result, or the microphone warning: the same place at every size. */
@Composable
private fun LiveArea(ui: TrainerUi, a: TrainerActions, exercise: Exercise, sideBySide: Boolean) {
    val mic = ui.mic
    val result = ui.result
    when {
        mic == MicProblem.BUSY -> TrainerWarning(
            stringResource(R.string.trainer_mic_busy_title), stringResource(R.string.trainer_mic_busy_body),
            stringResource(R.string.trainer_try_again), a.onRetryMic,
        )
        mic == MicProblem.DENIED -> TrainerWarning(
            stringResource(R.string.trainer_mic_denied_title), stringResource(R.string.trainer_mic_denied_body),
            stringResource(R.string.trainer_allow_mic), a.onAllowMic, accent = OuverColor.Danger,
        )
        result != null -> ResultCard(result, a, ui.canCompare)
        !exercise.scored -> {
            Meters(ui, scored = false)
            NotScoredCard(a)
        }
        sideBySide -> Row(horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
            Column(Modifier.weight(1f)) { Meters(ui, scored = true) }
            Column(Modifier.weight(1f)) { VowelPart(ui, a, exercise) }
        }
        else -> {
            Meters(ui, scored = true)
            VowelPart(ui, a, exercise)
        }
    }
}

@Composable
private fun Meters(ui: TrainerUi, scored: Boolean) {
    val r = ui.reading
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
        val voice = r?.voiceOn == true
        MeterRow(stringResource(R.string.trainer_meter_voice), stringResource(if (voice) R.string.trainer_on else R.string.trainer_off), if (voice) 1f else 0f, voice)
        if (scored) {
            val kind = r?.hissKind ?: HissKind.NONE
            val word = when (kind) {
                HissKind.NONE -> R.string.trainer_hiss_none
                HissKind.S_LIKE -> R.string.trainer_hiss_s
                HissKind.SH_LIKE -> R.string.trainer_hiss_sh
            }
            MeterRow(stringResource(R.string.trainer_meter_hiss), stringResource(word), (r?.hiss ?: 0.0).toFloat(), kind != HissKind.NONE)
        }
        val loud = ((r?.loudnessDb ?: -120.0) + LOUD_FLOOR_DB) / LOUD_RANGE_DB
        val good = r?.sounding == true
        MeterRow(stringResource(R.string.trainer_meter_loud), stringResource(if (good) R.string.trainer_loud_good else R.string.trainer_loud_quiet), loud.toFloat(), good)
        if (!scored) {
            val seconds = (r?.lengthMs ?: 0.0) / 1000
            MeterRow(
                stringResource(R.string.trainer_meter_length), stringResource(R.string.trainer_seconds, String.format(java.util.Locale.ROOT, "%.1f", seconds)),
                (seconds / LENGTH_FULL_S).toFloat(), good,
            )
        }
    }
}

private const val LOUD_FLOOR_DB = 60.0
private const val LOUD_RANGE_DB = 50.0
private const val LENGTH_FULL_S = 1.5

/** The vowel area when the exercise has a scored vowel and the user's vowels are recorded. */
@Composable
private fun VowelPart(ui: TrainerUi, a: TrainerActions, exercise: Exercise) {
    val vowel = exercise.vowel ?: return
    if (SoundInventory.of(ui.language).vowel(vowel)?.calibrated != true) return
    val cal = ui.progress.of(ui.language).calibration
    if (cal == null) {
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
            SubText(stringResource(R.string.trainer_vowels_unchecked))
            Gap(Space.S2)
            OuverButton(stringResource(R.string.trainer_record_vowels), { a.onPage(TrainerPage.CALIBRATION) }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
        }
        return
    }
    val positions = remember(cal) { cal.points.mapValues { cal.position(it.value) } }
    VowelArea(
        positions, vowel, ui.trail,
        stringResource(R.string.trainer_vowel_closed), stringResource(R.string.trainer_vowel_open), stringResource(R.string.trainer_vowel_area),
    )
}

@Composable
private fun NotScoredCard(a: TrainerActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        SubText(stringResource(R.string.trainer_not_scored_body))
        Gap(Space.S3)
        ChoiceRows(listOf(false, true)) { primary, m ->
            if (primary) {
                OuverButton(stringResource(R.string.trainer_practised), a.onPractised, m, icon = OuverIcons.Check)
            } else {
                OuverButton(stringResource(R.string.trainer_skip), a.onSkip, m, kind = ButtonKind.GHOST)
            }
        }
    }
}

@Composable
private fun ResultCard(r: AttemptResult, a: TrainerActions, canCompare: Boolean) {
    val matched = r.decision.matched
    val target = exerciseText(r.exercise)
    val made = r.credited?.let(::unitText) ?: listOfNotNull(r.decision.consonant, r.decision.vowel).joinToString("").ifEmpty { null }
    OuverCard(Modifier.fillMaxWidth(), accent = if (matched) OuverColor.Teal else if (r.discovery) OuverColor.Amber else null) {
        val title = when {
            matched -> R.string.trainer_result_match
            r.discovery -> R.string.trainer_result_found
            else -> R.string.trainer_result_miss
        }
        CardTitle(stringResource(title))
        if (!matched && made != null && r.decision.heard) {
            Gap(Space.S1)
            SubText(stringResource(R.string.trainer_result_made, made))
        }
        Gap(Space.S2)
        Text(measuredText(r), OuverType.Body)
        Gap(Space.S3)
        when {
            matched -> OuverButton(stringResource(R.string.trainer_next), a.onNext, Modifier.fillMaxWidth(), icon = OuverIcons.Chevron)
            r.discovery && made != null -> ChoiceRows(listOf(true, false)) { found, m ->
                if (found) {
                    OuverButton(stringResource(R.string.trainer_practise_sound, made), a.onNext, m, kind = ButtonKind.AMBER)
                } else {
                    OuverButton(stringResource(R.string.trainer_again_sound, target), a.onTryAgain, m, kind = ButtonKind.GHOST)
                }
            }
            else -> OuverButton(stringResource(R.string.trainer_try_again), a.onTryAgain, Modifier.fillMaxWidth(), icon = OuverIcons.Refresh)
        }
        // M09d: the take beside the best try or a model voice.
        if (canCompare) {
            Gap(Space.S2)
            OuverButton(stringResource(R.string.trainer_compare), a.onCompare, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, icon = OuverIcons.Grid)
        }
    }
}

@Composable
private fun Text(text: String, style: androidx.compose.ui.text.TextStyle) =
    androidx.compose.material3.Text(text, style = style, color = OuverColor.Text1)

@Composable
private fun measuredText(r: AttemptResult): String = when (r.measured) {
    Measured.MATCH -> stringResource(R.string.trainer_measured_match)
    Measured.NOT_HEARD -> stringResource(R.string.trainer_measured_not_heard)
    Measured.NO_ONSET -> stringResource(R.string.trainer_measured_no_onset)
    Measured.VOICE_WITH_POP -> stringResource(R.string.trainer_measured_voice_with_pop)
    Measured.VOICE_AFTER_PUFF -> stringResource(R.string.trainer_measured_voice_after_puff)
    Measured.VOICE_BEFORE_POP -> stringResource(R.string.trainer_measured_voice_before_pop)
    Measured.VOICE_UNCLEAR -> stringResource(R.string.trainer_measured_voice_unclear)
    Measured.HISS_HIGH -> stringResource(R.string.trainer_measured_hiss_high)
    Measured.HISS_LOW -> stringResource(R.string.trainer_measured_hiss_low)
    Measured.HISS_VOICED -> stringResource(R.string.trainer_measured_hiss_voiced)
    Measured.HISS_VOICELESS -> stringResource(R.string.trainer_measured_hiss_voiceless)
    Measured.HUM -> stringResource(R.string.trainer_measured_hum)
    Measured.VOWEL_OTHER -> stringResource(R.string.trainer_measured_vowel_other, r.decision.vowel.orEmpty())
    Measured.VOWEL_UNCLEAR -> stringResource(R.string.trainer_measured_vowel_unclear)
}

/** Listening state, the captions note, and the vibration switch (left out without a motor). */
@Composable
private fun ListenBar(ui: TrainerUi, a: TrainerActions) {
    if (ui.mic != null || ui.result != null) return
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
        Row(Modifier.heightIn(min = Size.Hit), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            Equalizer(ui.listening)
            Column(Modifier.weight(1f)) {
                NoWrapText(stringResource(if (ui.analysing) R.string.trainer_measuring else R.string.trainer_listening), OuverType.Label, color = OuverColor.Text1)
                NoWrapText(stringResource(R.string.trainer_captions_paused), OuverType.LabelSmall, color = OuverColor.Text2)
            }
            if (ui.canVibrate) {
                NoWrapText(stringResource(R.string.trainer_vibrate), OuverType.LabelSmall, color = OuverColor.Text2)
                OuverToggle(ui.vibrate, a.onVibrate, stringResource(R.string.trainer_vibrate_description))
            }
        }
    }
}

// Calibration.

@Composable
private fun CalibrationPage(ui: TrainerUi, a: TrainerActions) {
    val size = LocalSizeClass.current
    val back = { a.onPage(TrainerPage.PRACTICE) }
    if (!size.isLandscape) {
        PageColumn {
            BackHeader(stringResource(R.string.trainer_vowels_title), stringResource(R.string.nav_back), back)
            SubText(stringResource(R.string.trainer_vowels_intro))
            Steps(ui, a)
            if (size.isTablet) {
                Row(horizontalArrangement = Arrangement.spacedBy(Space.S4), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Recorder(ui, a) }
                    Column(Modifier.weight(1f)) { CalibrationMap(ui) }
                }
            } else {
                Recorder(ui, a)
                CalibrationMap(ui)
            }
            Refusal(ui, a)
            CalibrationButtons(a, back)
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = Space.S1)) {
            BackHeader(stringResource(R.string.trainer_vowels_title), stringResource(R.string.nav_back), back)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    SubText(stringResource(R.string.trainer_vowels_intro))
                    Steps(ui, a)
                    Recorder(ui, a)
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    CalibrationMap(ui)
                    Refusal(ui, a)
                    CalibrationButtons(a, back)
                }
            }
        }
    }
}

/** How a calibration step is named on screen: the vowel itself, or the word for s and sh. */
@Composable
private fun stepSound(step: String, language: TrainerLanguage): String = when (step) {
    "s" -> stringResource(if (language == TrainerLanguage.PT) R.string.trainer_word_s_pt else R.string.trainer_word_s_en)
    "sh" -> stringResource(if (language == TrainerLanguage.PT) R.string.trainer_word_sh_pt else R.string.trainer_word_sh_en)
    else -> step
}

@Composable
private fun Steps(ui: TrainerUi, a: TrainerActions) {
    val cal = ui.calibration
    val missing = (cal.refusal as? CalibrationRefusal.Missing)?.sounds.orEmpty()
    val steps = CalibrationUi.STEPS.withIndex().toList()
    // Five vowels on one row, the two words on the next, so each step keeps a 48 dp target.
    for (row in listOf(steps.take(SoundInventory.CALIBRATION_VOWELS.size), steps.drop(SoundInventory.CALIBRATION_VOWELS.size))) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            for ((i, step) in row) {
                val now = i == cal.step && (ui.listening || ui.analysing)
                val done = cal.done(step)
                val word = when {
                    now -> R.string.trainer_step_now
                    step in missing -> R.string.trainer_step_missing
                    done -> R.string.trainer_step_done
                    else -> R.string.trainer_step_next
                }
                CalibrationStep(stepSound(step, ui.language), stringResource(word), now, done, step in missing, { a.onRecordStep(i) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun Recorder(ui: TrainerUi, a: TrainerActions) {
    val cal = ui.calibration
    val step = CalibrationUi.STEPS[cal.step]
    val sound = stepSound(step, ui.language)
    val prompt = if (step in SoundInventory.CALIBRATION_VOWELS) stringResource(R.string.trainer_hold, sound) else stringResource(R.string.trainer_say_word, sound)
    val mic = ui.mic
    if (mic != null) {
        if (mic == MicProblem.BUSY) {
            TrainerWarning(stringResource(R.string.trainer_mic_busy_title), stringResource(R.string.trainer_mic_busy_body), stringResource(R.string.trainer_try_again), a.onRetryMic)
        } else {
            TrainerWarning(
                stringResource(R.string.trainer_mic_denied_title), stringResource(R.string.trainer_mic_denied_body),
                stringResource(R.string.trainer_allow_mic), a.onAllowMic, accent = OuverColor.Danger,
            )
        }
        return
    }
    // In a phone's landscape layout, with a large font, the intro and the steps push the phrase below
    // the scrolling column's edge (M09e item 2): it is scrolled into view at each step, size and font.
    val bring = remember { BringIntoViewRequester() }
    LaunchedEffect(cal.step, LocalSizeClass.current, LocalDensity.current.fontScale) { bring.bringIntoView() }
    Column(
        Modifier.fillMaxWidth().bringIntoViewRequester(bring),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        TitleText(prompt, OuverType.StateTitle, color = OuverColor.Text1)
        val recording = ui.listening || ui.analysing
        CaptureButton(recording, stringResource(R.string.trainer_record), { if (recording) a.onStopStep() else a.onRecordStep(cal.step) })
        if (cal.missed) SubText(stringResource(R.string.trainer_cal_missed))
    }
}

/** The vowels recorded so far, placed against each other once two or more are in. */
@Composable
private fun CalibrationMap(ui: TrainerUi) {
    val vowels = ui.calibration.vowels
    val positions = remember(vowels) {
        if (vowels.size < 2) emptyMap() else VowelCalibration(ui.language, vowels).let { c -> vowels.mapValues { c.position(it.value) } }
    }
    val now = CalibrationUi.STEPS[ui.calibration.step].takeIf { it in SoundInventory.CALIBRATION_VOWELS }
    VowelArea(
        positions, now, ui.trail,
        stringResource(R.string.trainer_vowel_closed), stringResource(R.string.trainer_vowel_open), stringResource(R.string.trainer_vowel_area),
    )
}

@Composable
private fun Refusal(ui: TrainerUi, a: TrainerActions) {
    when (val r = ui.calibration.refusal) {
        null -> Unit
        is CalibrationRefusal.Missing -> {
            val names = r.sounds.map { stepSound(it, ui.language) }
            val first = CalibrationUi.STEPS.indexOf(r.sounds.first())
            Banner(
                stringResource(R.string.trainer_cal_missing_body), BannerKind.ERROR,
                title = stringResource(R.string.trainer_cal_missing_title, names.joinToString(", ")),
                action = { TextLink(stringResource(R.string.trainer_record_sound, names.first()), { a.onRecordStep(first) }) },
            )
        }
        is CalibrationRefusal.Alike -> {
            val second = CalibrationUi.STEPS.indexOf(r.second)
            Banner(
                stringResource(R.string.trainer_cal_alike_body), BannerKind.ERROR,
                title = stringResource(R.string.trainer_cal_alike_title, stepSound(r.first, ui.language), stepSound(r.second, ui.language)),
                action = { TextLink(stringResource(R.string.trainer_record_sound, stepSound(r.second, ui.language)), { a.onRecordStep(second) }) },
            )
        }
    }
}

@Composable
private fun CalibrationButtons(a: TrainerActions, later: () -> Unit) {
    ChoiceRows(listOf(false, true)) { save, m ->
        if (save) {
            OuverButton(stringResource(R.string.trainer_save), a.onSaveCalibration, m, icon = OuverIcons.Check)
        } else {
            OuverButton(stringResource(R.string.trainer_later), later, m, kind = ButtonKind.GHOST)
        }
    }
}

// Reached-sound map.

private fun CellState.look(): CellLook = when (this) {
    CellState.REACHED -> CellLook.REACHED
    CellState.DISCOVERED -> CellLook.FOUND
    CellState.PRACTISED -> CellLook.PRACTISED
    CellState.OPEN -> CellLook.OPEN
    CellState.LOCKED -> CellLook.LOCKED
    CellState.NOT_SCORED -> CellLook.NOT_SCORED
}

@Composable
private fun MapPage(ui: TrainerUi, a: TrainerActions) {
    val size = LocalSizeClass.current
    val back = { a.onPage(TrainerPage.PRACTICE) }
    val header = @Composable {
        BackHeader(stringResource(R.string.trainer_map_title), stringResource(R.string.nav_back), back, trailing = { LanguageChip(ui, a) })
    }
    if (!size.isLandscape) {
        PageColumn {
            header()
            MapSummary(ui, a)
            MapKeys()
            MapGrid(ui, a, select = size.isTablet)
            if (size.isTablet) SelectedCell(ui, a)
        }
    } else {
        Column(Modifier.fillMaxSize().padding(horizontal = Space.S1)) {
            header()
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                // Phone landscape: a third of the width (about 218 dp) cut the count and the legend while
                // the grid left about 120 dp empty, so the side column takes its standard width (M13a-5).
                Column(
                    (if (size.isTablet) Modifier.weight(0.4f) else Modifier.width(sideColumnWidth())).fillMaxHeight().fadingScroll(),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    MapSummary(ui, a)
                    MapKeys()
                    if (size.isTablet) SelectedCell(ui, a)
                }
                Column(
                    Modifier.weight(if (size.isTablet) 0.6f else 1f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) { MapGrid(ui, a, select = size.isTablet) }
            }
        }
    }
}

@Composable
private fun MapSummary(ui: TrainerUi, a: TrainerActions) {
    val map = ui.map
    val reached = map?.reached ?: 0
    val total = map?.total ?: 0
    val found = ui.progress.of(ui.language).reached.values.count { it.discovered }
    val count = stringResource(R.string.trainer_map_count, reached, total)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
        ReachedRing(reached, total, count)
        Column(Modifier.weight(1f)) {
            // Wraps: «0 von 73 Lauten» was cut beside the ring in phone landscape (M13a-5).
            WrapText(count, OuverType.CardTitle, color = OuverColor.Text1)
            if (found > 0) WrapText(stringResource(R.string.trainer_map_found, found), OuverType.LabelSmall, color = OuverColor.Text2)
        }
    }
    // M09d: the practice-word picker opens from beside the summary.
    if (ui.words != null) {
        OuverButton(stringResource(R.string.trainer_my_words), { a.onPage(TrainerPage.WORDS) }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, icon = OuverIcons.Edit)
    }
}

@Composable
private fun MapKeys() {
    val keys = listOf(
        R.string.trainer_key_reached to CellLook.REACHED, R.string.trainer_key_found to CellLook.FOUND,
        R.string.trainer_key_practised to CellLook.PRACTISED, R.string.trainer_key_open to CellLook.OPEN,
        R.string.trainer_key_locked to CellLook.LOCKED, R.string.trainer_key_not_scored to CellLook.NOT_SCORED,
    )
    // Two columns (three rows, none alone): three did not fit "Sin puntuación" at 360 dp; one column
    // at a larger font size, where two do not fit either (M13a-4).
    val columns = if (largeFont()) 1 else 2
    ChoiceRows(keys, columns = columns) { (label, look), m -> MapKey(stringResource(label), look, m) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapGrid(ui: TrainerUi, a: TrainerActions, select: Boolean) {
    val map = ui.map
    if (map == null) {
        if (ui.loaded) NoExercise(ui, a)
        return
    }
    for (row in map.rows) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            Box(Modifier.heightIn(min = Size.MapCell).padding(top = Space.S3), contentAlignment = Alignment.Center) {
                NoWrapText(row.consonant ?: "·", OuverType.Figure, Modifier.widthIn(min = Size.Hit), color = OuverColor.Teal)
            }
            FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
                for (cell in row.syllables + row.words) Cell(cell, ui, a, select)
            }
        }
    }
}

@Composable
private fun Cell(cell: MapCell, ui: TrainerUi, a: TrainerActions, select: Boolean) {
    val label = cell.exercise?.let { exerciseText(it) } ?: unitText(cell.unit)
    MapCellChip(label, cell.state.look(), selected = select && ui.selected == cell.unit, onClick = {
        val e = cell.exercise
        if (select) a.onSelect(cell.unit) else if (e != null) a.onPractise(e)
    })
}

/** Tablets: the selected cell's drawing and its Practise button (tablets frame 3). */
@Composable
private fun SelectedCell(ui: TrainerUi, a: TrainerActions) {
    val cell = ui.map?.rows?.flatMap { it.syllables + it.words }?.firstOrNull { it.unit == ui.selected }
    val exercise = cell?.exercise
    OuverCard(Modifier.fillMaxWidth()) {
        if (cell == null || exercise == null) {
            SubText(stringResource(R.string.trainer_map_pick))
            return@OuverCard
        }
        val text = exerciseText(exercise)
        TitleText(text, OuverType.StateTitle, color = OuverColor.Text1)
        Gap(Space.S3)
        val look = exerciseLook(exercise)
        MouthDrawing(look.drawing, Size.DrawingLarge, stringResource(R.string.trainer_drawing, text))
        Gap(Space.S2)
        Cues(look.cues)
        Gap(Space.S3)
        OuverButton(stringResource(R.string.trainer_practise), { a.onPractise(exercise) }, Modifier.fillMaxWidth(), enabled = cell.state != CellState.LOCKED)
    }
}
