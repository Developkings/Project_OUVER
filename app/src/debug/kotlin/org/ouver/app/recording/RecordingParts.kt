package org.ouver.app.recording

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import org.ouver.app.R
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.OuverShape
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.HGap
import org.ouver.app.ui.design.LocalMotion
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverMenu
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.pressScale
import org.ouver.core.speech.Language
import org.ouver.recording.Prompt
import org.ouver.recording.PromptKind
import org.ouver.recording.SessionChoice
import org.ouver.recording.SessionProgress
import org.ouver.recording.TakeLevels
import java.util.Locale

/*
 * The parts of the recording test screen (round2 mockups "6. Recording test" and tablet "3. Recording
 * test"), built from design-system tokens only. Debug builds only.
 */

private val Pill = OuverShape.Pill

/** The amber "Debug" marker beside the title. */
@Composable
fun DebugTag() {
    Row(
        Modifier
            .height(Size.TagSmall)
            .background(OuverColor.Amber.copy(alpha = OuverTint.AmberFill), Pill)
            .border(Size.Stroke, OuverColor.Amber.copy(alpha = OuverTint.AmberLine), Pill)
            .padding(horizontal = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        OuverIcon(OuverIcons.Bug, OuverColor.Amber, size = Size.IconSmall)
        NoWrapText(stringResource(R.string.rec_debug).uppercase(Locale.ROOT), OuverType.Tag, color = OuverColor.Amber)
    }
}

/** Speaker, session and language chips, each opening a menu. */
@Composable
fun ChoiceChips(state: RecordingState, controller: RecordingController, modifier: Modifier = Modifier) {
    val choice = state.choice
    val enabled = state.phase != Phase.RECORDING && !state.busy
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically) {
        val speakers = (SessionChoice.speakers(state.all) + choice.speaker).distinct().sorted()
        ChipMenu(
            label = stringResource(R.string.rec_speaker, choice.speaker),
            icon = OuverIcons.User,
            items = speakers.map { stringResource(R.string.rec_speaker, it) } + stringResource(R.string.rec_new_speaker),
            selected = speakers.indexOf(choice.speaker),
            enabled = enabled,
        ) { i -> if (i < speakers.size) controller.pickSpeaker(speakers[i]) else controller.newSpeaker() }
        val sessions = (SessionChoice.sessions(state.all, choice.speaker) + choice.session).distinct().sorted()
        ChipMenu(
            label = stringResource(R.string.rec_session, choice.session),
            icon = OuverIcons.Clock,
            items = sessions.map { stringResource(R.string.rec_session, it) } + stringResource(R.string.rec_new_session),
            selected = sessions.indexOf(choice.session),
            enabled = enabled,
        ) { i -> if (i < sessions.size) controller.pickSession(sessions[i]) else controller.newSession() }
        val languages = listOf(Language.ENGLISH, Language.PORTUGUESE)
        val names = listOf(stringResource(R.string.rec_language_en), stringResource(R.string.rec_language_pt))
        ChipMenu(
            label = names[languages.indexOf(choice.language).coerceAtLeast(0)],
            icon = OuverIcons.Globe,
            items = names,
            selected = languages.indexOf(choice.language),
            enabled = enabled,
        ) { i -> controller.pickLanguage(languages[i]) }
    }
}

@Composable
private fun ChipMenu(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, items: List<String>, selected: Int, enabled: Boolean, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OuverChip(label, icon = icon, onClick = { if (enabled) open = true })
        OuverMenu(open, { open = false }, items, selected) { open = false; onPick(it) }
    }
}

/** Five dots: kept takes teal, the next take amber with a halo, the rest quiet. */
@Composable
fun TakeDots(done: Int, now: Int?, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.S1), verticalAlignment = Alignment.CenterVertically) {
        for (n in 1..SessionProgress.TAKES_PER_PROMPT) {
            val color = when {
                n <= done -> OuverColor.Teal
                n == now -> OuverColor.Amber
                else -> OuverColor.Text3.copy(alpha = OuverTint.Rest)
            }
            val halo = if (n == now && n > done) {
                Modifier.background(OuverColor.Amber.copy(alpha = OuverTint.Tag), CircleShape).padding(Size.TakeDotHalo)
            } else Modifier.padding(Size.TakeDotHalo)
            Box(halo) { Box(Modifier.size(Size.TakeDot).background(color, CircleShape)) }
        }
    }
}

/** "Word 6 of 30" on the left, "Take 2 of 5" and the dots on the right. */
@Composable
fun PromptTop(state: RecordingState, style: androidx.compose.ui.text.TextStyle = OuverType.Label) {
    val pos = state.position ?: return
    val prompt = state.prompts.getOrNull(pos.index - 1) ?: return
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val label = if (prompt.kind == PromptKind.WORD) R.string.rec_word_of else R.string.rec_syllable_of
        NoWrapText(stringResource(label, pos.index, state.prompts.size), style, color = OuverColor.Text2)
        Box(Modifier.weight(1f))
        NoWrapText(stringResource(R.string.rec_take_of, pos.take, SessionProgress.TAKES_PER_PROMPT), style, color = OuverColor.Amber)
        HGap(Space.S2)
        TakeDots(pos.take - 1, pos.take)
    }
}

/** The word to say, one line, sized down for long words and phrases. */
@Composable
fun PromptWord(state: RecordingState, base: TextUnit, modifier: Modifier = Modifier) {
    val pos = state.position
    if (pos == null) {
        Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            NoWrapText(stringResource(R.string.rec_done_title), OuverType.StateTitle, color = OuverColor.Teal)
            Gap(Space.S2)
            SubText(stringResource(R.string.rec_done_hint), textAlign = TextAlign.Center)
        }
        return
    }
    val text = state.prompts.getOrNull(pos.index - 1)?.text ?: return
    val size = base * TakeLevels.promptShare(text.length)
    Column(modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        NoWrapText(text, OuverType.Prompt.copy(fontSize = size, lineHeight = size), color = OuverColor.PromptInk)
        Gap(Space.S2)
        NoWrapText(stringResource(R.string.rec_say_hint), OuverType.BodySmall, color = OuverColor.Text2)
    }
}

/** The prompts in a row: done ones with a check, the current one amber, faded at the right edge. */
@Composable
fun PromptStrip(state: RecordingState, modifier: Modifier = Modifier) {
    val scroll = rememberScrollState()
    val current = state.position?.index ?: 0
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.horizontalGradient(0.8f to Color.Black, 1f to Color.Transparent),
                    blendMode = BlendMode.DstIn,
                )
            }
            .horizontalScroll(scroll, enabled = false),
        horizontalArrangement = Arrangement.spacedBy(Space.S2),
    ) {
        state.prompts.forEachIndexed { i, prompt ->
            val done = SessionProgress.taken(state.sessionTakes, i + 1) >= SessionProgress.TAKES_PER_PROMPT
            StripTag(prompt.text, done = done, now = i + 1 == current)
        }
    }
    ScrollToCurrent(scroll, current, state.prompts.size)
}

/** Keeps the current prompt in view: the done ones before it scroll off to the left. */
@Composable
private fun ScrollToCurrent(scroll: ScrollState, current: Int, count: Int) {
    val motion = LocalMotion.current
    LaunchedEffect(current, count, scroll.maxValue) {
        if (count == 0 || current == 0) return@LaunchedEffect
        // Two done prompts stay visible before the current one, as in the mockup.
        val target = (scroll.maxValue * (current - 3).coerceAtLeast(0) / count.coerceAtLeast(1)).coerceAtMost(scroll.maxValue)
        if (motion.reduced) scroll.scrollTo(target) else scroll.animateScrollTo(target, motion.tween(MotionToken.Medium))
    }
}

@Composable
private fun StripTag(text: String, done: Boolean, now: Boolean) {
    val fill = if (now) OuverColor.Amber else OuverColor.Inset
    Row(
        Modifier
            .height(Size.StripTag)
            .background(fill, Pill)
            .then(if (now) Modifier else Modifier.border(Size.Stroke, OuverColor.Line, Pill))
            .padding(horizontal = Space.S3),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S1),
    ) {
        if (done) OuverIcon(OuverIcons.Check, OuverColor.Teal, size = Size.IconSmall)
        NoWrapText(text, if (now) OuverType.Tag else OuverType.LabelSmall, color = if (now) OuverColor.AmberInk else OuverColor.Text2)
    }
}

/**
 * The big round record button: amber with a microphone, coral with a stop square while recording.
 * Its outer ring pulses while recording, unless motion is reduced.
 */
@Composable
fun CaptureButton(recording: Boolean, enabled: Boolean, onClick: () -> Unit, diameter: Dp, modifier: Modifier = Modifier) {
    val motion = LocalMotion.current
    val interaction = remember { MutableInteractionSource() }
    val pulse = if (recording && motion.loops) {
        val t = rememberInfiniteTransition(label = "rec")
        t.animateFloat(OuverTint.RingOuter, OuverTint.Halo, infiniteRepeatable(tween(MotionToken.Pulse, easing = LinearEasing), RepeatMode.Reverse), label = "ring").value
    } else OuverTint.RingOuter
    val main = if (recording) OuverColor.Coral else OuverColor.Amber
    val label = stringResource(if (recording) R.string.rec_stop else R.string.rec_record)
    Box(
        modifier
            .size(diameter + (Size.CaptureRing + Size.CaptureRingOuter) * 2)
            .graphicsLayer { alpha = if (enabled) 1f else OuverTint.Disabled }
            .background(main.copy(alpha = pulse), CircleShape)
            .padding(Size.CaptureRingOuter)
            .background(main.copy(alpha = OuverTint.Ring), CircleShape)
            .padding(Size.CaptureRing)
            .pressScale(interaction, round = true)
            .shadow(Size.Float, CircleShape, ambientColor = main, spotColor = main)
            .background(
                if (recording) Brush.radialGradient(listOf(OuverColor.Coral, OuverColor.Coral))
                else Brush.radialGradient(listOf(OuverColor.CaptureTop, OuverColor.Amber2), center = Offset.Unspecified),
                CircleShape,
            )
            .clickable(interaction, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (recording) OuverIcons.Stop else OuverIcons.Mic,
            contentDescription = null,
            tint = if (recording) OuverColor.White else OuverColor.AmberInk,
            modifier = Modifier.size(Size.CaptureIcon),
        )
    }
}

/** The line under the record button, with the coral dot. */
@Composable
fun CaptureCaption(recording: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .background(OuverColor.Coral.copy(alpha = OuverTint.Tag), CircleShape)
                .padding(Size.TakeDotHalo),
        ) { Box(Modifier.size(Size.TakeDot).background(OuverColor.Coral, CircleShape)) }
        HGap(Space.S2)
        NoWrapText(
            stringResource(if (recording) R.string.rec_recording_hint else R.string.rec_tap_hint),
            OuverType.Label,
            color = OuverColor.Text2,
        )
    }
}

/** The record button with its caption, centred. */
@Composable
fun CaptureBlock(state: RecordingState, onRecord: () -> Unit, diameter: Dp, modifier: Modifier = Modifier) {
    val recording = state.phase == Phase.RECORDING
    val enabled = !state.loading && !state.busy && state.position != null && state.prompts.isNotEmpty()
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        CaptureButton(recording, enabled || recording, onRecord, diameter)
        Gap(Space.S2)
        CaptureCaption(recording)
    }
}

/** "1.4 s · 16 kHz" for the pending take. */
@Composable
fun takeInfo(pending: PendingTake?, wide: Boolean): String {
    val seconds = String.format(Locale.ROOT, "%.1f", (pending?.durationMs ?: 0) / 1000f)
    return stringResource(if (wide) R.string.rec_take_info_wide else R.string.rec_take_info, seconds)
}

/** The play button and the loudness bars of the pending take. */
@Composable
fun Wave(state: RecordingState, controller: RecordingController, modifier: Modifier = Modifier) {
    val pending = state.pending
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .height(Size.Wave)
            .background(OuverColor.Inset, RoundedCornerShape(Radius.M))
            .border(Size.Stroke, OuverColor.Line, RoundedCornerShape(Radius.M))
            .padding(start = Space.S1, end = Space.S3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playLabel = stringResource(if (state.playing) R.string.rec_stop_play else R.string.rec_play)
        Box(
            Modifier
                .size(Size.Hit)
                .pressScale(interaction, round = true)
                .clickable(interaction, null, enabled = pending != null, role = Role.Button) { controller.togglePlayback() }
                .semantics { contentDescription = playLabel },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier.size(Size.Hit - Space.S2).background(OuverColor.Teal.copy(alpha = OuverTint.Ring), CircleShape),
                contentAlignment = Alignment.Center,
            ) { OuverIcon(if (state.playing) OuverIcons.Pause else OuverIcons.Play, OuverColor.Teal, size = Size.IconSmall) }
        }
        HGap(Space.S2)
        Bars(pending?.bars, Modifier.weight(1f).height(Size.WaveBars))
    }
}

@Composable
private fun Bars(bars: FloatArray?, modifier: Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Size.WaveBar), verticalAlignment = Alignment.CenterVertically) {
        val values = bars ?: FloatArray(RecordingScreenConfig.BAR_COUNT)
        for (v in values) {
            val quiet = v < RecordingScreenConfig.QUIET
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight(v.coerceAtLeast(RecordingScreenConfig.MIN_BAR))
                    .background(if (quiet) OuverColor.Text3.copy(alpha = OuverTint.Rest) else OuverColor.Teal, RoundedCornerShape(Radius.Bar)),
            )
        }
    }
}

/** Redo and Keep, enabled only while a take waits for review. */
@Composable
fun RedoKeep(state: RecordingState, controller: RecordingController, modifier: Modifier = Modifier, fill: Boolean = true) {
    val review = state.phase == Phase.REVIEW && !state.busy
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        val m = if (fill) Modifier.weight(1f) else Modifier
        OuverButton(stringResource(R.string.rec_redo), controller::redo, m, ButtonKind.GHOST, OuverIcons.Refresh, enabled = review)
        OuverButton(stringResource(R.string.rec_keep), controller::keep, m, ButtonKind.TEAL, OuverIcons.Check, enabled = review)
    }
}

/** The "Last take" heading with its length. */
@Composable
fun LastTakeHead(state: RecordingState, wide: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CardTitle(stringResource(R.string.rec_last_take))
        Box(Modifier.weight(1f))
        if (state.pending != null) NoWrapText(takeInfo(state.pending, wide), OuverType.LabelSmall, color = OuverColor.Text2)
        else NoWrapText(stringResource(R.string.rec_no_take), OuverType.LabelSmall, color = OuverColor.Text3)
    }
}

/** Export as zip, with the size of what would be exported. */
@Composable
fun ExportButton(state: RecordingState, onExport: () -> Unit, modifier: Modifier = Modifier) {
    val mb = String.format(Locale.ROOT, "%.1f", state.exportBytes / 1_000_000.0)
    Box(modifier) {
        OuverButton(
            stringResource(R.string.rec_export) + " " + stringResource(R.string.rec_export_size, mb),
            onExport,
            Modifier.fillMaxWidth(),
            ButtonKind.GHOST,
            OuverIcons.Share,
            enabled = state.all.isNotEmpty() && !state.busy && state.phase != Phase.RECORDING,
        )
    }
}

/** One row of the tablet prompt list: bead, word and kind, take dots. */
@Composable
fun PromptRow(index: Int, prompt: Prompt, state: RecordingState) {
    val taken = SessionProgress.taken(state.sessionTakes, index)
    val now = state.position?.index == index
    val done = taken >= SessionProgress.TAKES_PER_PROMPT
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Size.ListRow)
            .then(if (now) Modifier.background(OuverColor.Teal.copy(alpha = OuverTint.Track)) else Modifier)
            .padding(horizontal = Space.S5, vertical = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Bead(index, done, now)
        HGap(Space.S3)
        Column(Modifier.weight(1f)) {
            NoWrapText(prompt.text, OuverType.CardTitle)
            val kind = stringResource(if (prompt.kind == PromptKind.WORD) R.string.rec_kind_word else R.string.rec_kind_syllable)
            NoWrapText(if (now) stringResource(R.string.rec_kind_now, kind) else kind, OuverType.LabelSmall, color = OuverColor.Text3)
        }
        TakeDots(taken, if (now) state.position?.take else null)
    }
}

@Composable
private fun Bead(index: Int, done: Boolean, now: Boolean) {
    val m = Modifier.size(Size.Bead)
    val box = when {
        done -> m.background(OuverColor.Teal.copy(alpha = OuverTint.Ring), CircleShape).border(Size.StrokeBold, OuverColor.Teal.copy(alpha = OuverTint.LiveLine), CircleShape)
        now -> m.shadow(Size.Glow, CircleShape, ambientColor = OuverColor.Amber, spotColor = OuverColor.Amber).background(OuverColor.Amber, CircleShape)
        else -> m.border(Size.StrokeBold, OuverColor.Text3.copy(alpha = OuverTint.Tag), CircleShape)
    }
    Box(box, contentAlignment = Alignment.Center) {
        if (done) OuverIcon(OuverIcons.Check, OuverColor.Teal, size = Size.IconSmall)
        else NoWrapText(index.toString(), OuverType.AvatarLetter, color = if (now) OuverColor.AmberInk else OuverColor.Off)
    }
}

/** Fixed numbers of the screen that are not design tokens: how the waveform is drawn. */
object RecordingScreenConfig {
    const val BAR_COUNT = 26
    /** Bars under this share of the loudest one are drawn quiet. */
    const val QUIET = 0.2f
    const val MIN_BAR = 0.08f
}
