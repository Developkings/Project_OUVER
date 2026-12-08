package org.ouver.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import org.ouver.app.ui.design.LabelText
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.voice.VoiceStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import org.ouver.app.R
import org.ouver.app.model.ModelState
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ConversationLine
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.Equalizer
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LineStyle
import org.ouver.app.ui.design.LocalMotion
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverProgress
import org.ouver.app.ui.design.OuverTextField
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.RoundAction
import org.ouver.app.ui.design.RoundKind
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.Speaker
import org.ouver.app.ui.design.SpeakerAvatar
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.ui.design.pressScale
import org.ouver.app.voice.EnrolState
import org.ouver.app.voice.Enrollee
import org.ouver.app.voice.KnownVoice
import org.ouver.core.model.ModelCatalog
import org.ouver.core.voice.VoiceRules
import org.ouver.core.voice.VoiceSettings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class VoicesState(
    /** The speaker model: nothing works until it is downloaded. */
    val model: ModelState,
    val settings: VoiceSettings,
    val voices: List<KnownVoice>,
    val enrol: EnrolState,
)

class VoicesActions(
    val onBack: () -> Unit,
    val onDownload: () -> Unit,
    val onSettings: (VoiceSettings) -> Unit,
    val onRecordMe: () -> Unit,
    /** Called only from the consent notice's "They agree" button. */
    val onRecordPerson: (name: String, color: Int) -> Unit,
    val onCancelRecording: () -> Unit,
    val onDoneRecording: () -> Unit,
    val onRename: (id: Long, name: String, color: Int) -> Unit,
    val onDelete: (id: Long) -> Unit,
)

/**
 * Voices (approved mockups: round1 phones.html and tablets.html screens 6 "Voices" and 7 "Consent",
 * and docs/mockups/screens/m04c/voices.html for the states those do not draw). The three settings
 * stay off until the speaker model and the voices they need are there. Each size class has its own
 * layout: one scroll on phones and in tablet portrait, two panes in landscape.
 */
@Composable
fun VoicesScreen(s: VoicesState, a: VoicesActions) {
    var adding by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf<Long?>(null) }
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    val recording = s.enrol != EnrolState.Idle
    val list = VoiceListActions(onAdd = { adding = true }, onRename = { renaming = it }, onDelete = { deleting = it })
    when (LocalSizeClass.current) {
        SizeClass.PHONE_PORTRAIT -> Column(Modifier.fillMaxSize().padding(horizontal = Space.S4)) {
            if (recording) {
                Recording(s.enrol, a, Modifier.weight(1f).padding(bottom = Space.NavClearance), showHeader = true)
            } else {
                Header(a)
                Column(Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    Setup(s, a, list)
                    KnownVoices(s, list)
                }
            }
        }
        SizeClass.TABLET_PORTRAIT -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = Size.ContentMax).fillMaxHeight().padding(horizontal = Space.S6)) {
                if (recording) {
                    Recording(s.enrol, a, Modifier.weight(1f).padding(bottom = Space.NavClearance), showHeader = true)
                } else {
                    Header(a)
                    Column(Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                        Setup(s, a, list)
                        KnownVoices(s, list)
                    }
                }
            }
        }
        // Phone landscape while recording: half the width and the page header left the sentence card no
        // room (M13a-5). The recording takes the whole screen, and the list and header return when it ends.
        SizeClass.PHONE_LANDSCAPE -> if (recording) {
            Recording(s.enrol, a, Modifier.fillMaxSize(), showHeader = false)
        } else VoicesTwoPanes(s, a, list, recording)
        else -> VoicesTwoPanes(s, a, list, recording)
    }
    if (adding) ConsentSheet(s.voices, onCancel = { adding = false }, onAgree = { name, color -> adding = false; a.onRecordPerson(name, color) })
    renaming?.let { id ->
        val v = s.voices.firstOrNull { it.id == id }
        if (v == null) renaming = null else RenameSheet(v, s.voices, onCancel = { renaming = null }, onSave = { name, color -> renaming = null; a.onRename(id, name, color) })
    }
    deleting?.let { id ->
        val v = s.voices.firstOrNull { it.id == id }
        if (v == null) deleting = null else DeleteDialog(v, onKeep = { deleting = null }, onDelete = { deleting = null; a.onDelete(id) })
    }
}

private class VoiceListActions(val onAdd: () -> Unit, val onRename: (Long) -> Unit, val onDelete: (Long) -> Unit)

/** Landscape: setup or the list on the left, the list or the recording on the right. */
@Composable
private fun VoicesTwoPanes(s: VoicesState, a: VoicesActions, list: VoiceListActions, recording: Boolean) {
    Column(Modifier.fillMaxSize()) {
        Header(a)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
            // Mockup T2: while recording, the list stays on the left and the recording takes the right pane.
            Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                if (recording) KnownVoices(s, list, recordingNow = s.enrol) else Setup(s, a, list)
            }
            if (recording) {
                // The recording pane fills the height and does not scroll: inside a scrolling column its
                // weighted part had no height, so the mic and «Listening» were 0 dp (M13a-5).
                Recording(s.enrol, a, Modifier.weight(1f).fillMaxHeight(), showHeader = false)
            } else {
                Column(Modifier.weight(1f).fillMaxHeight().fadingScroll(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    KnownVoices(s, list)
                }
            }
        }
    }
}

@Composable
private fun Header(a: VoicesActions) = BackHeader(stringResource(R.string.voices_title), stringResource(R.string.nav_back), a.onBack)

/** The download first while the model is missing (P1), then the three switches and your voice (P2). */
@Composable
private fun Setup(s: VoicesState, a: VoicesActions, list: VoiceListActions) {
    if (s.model != ModelState.Installed) ModelCard(s.model, a)
    Switches(s, a)
    if (s.model == ModelState.Installed) YourVoice(s, a, list)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2), modifier = Modifier.padding(horizontal = Space.S1)) {
        OuverIcon(OuverIcons.Lock, OuverColor.Teal, size = Size.IconSmall)
        SubText(stringResource(R.string.voices_privacy))
    }
}

@Composable
private fun ModelCard(model: ModelState, a: VoicesActions) {
    val mb = ((ModelCatalog.speaker.sizeBytes + MB / 2) / MB).toInt()
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(OuverIcons.User)
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.voices_model_title))
                SubText(
                    when (model) {
                        is ModelState.Downloading -> stringResource(R.string.voices_model_downloading, (model.fraction * 100).toInt())
                        else -> stringResource(R.string.voices_model_missing, mb)
                    },
                )
            }
        }
        Gap(Space.S3)
        SubText(stringResource(R.string.voices_model_text))
        Gap(Space.S3)
        when (model) {
            is ModelState.Downloading -> OuverProgress(model.fraction, Modifier.fillMaxWidth())
            is ModelState.Failed -> {
                Banner(stringResource(Messages.install(model.error)), BannerKind.ERROR, Modifier.fillMaxWidth())
                Gap(Space.S3)
                OuverButton(stringResource(R.string.model_download_again), a.onDownload, Modifier.fillMaxWidth(), icon = OuverIcons.Refresh)
            }
            else -> OuverButton(stringResource(R.string.voices_model_download, mb), a.onDownload, Modifier.fillMaxWidth(), icon = OuverIcons.Download)
        }
    }
}

/**
 * The three separate settings. Each can be turned on only once what it needs is there; until then it
 * shows off, and its line says what is missing.
 */
@Composable
private fun Switches(s: VoicesState, a: VoicesActions) {
    val ready = s.model == ModelState.Installed
    val hasMe = s.voices.any { it.isWearer }
    val hasOthers = s.voices.any { !it.isWearer }
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.voices_on_captions))
        Gap(Space.S2)
        SwitchRow(
            R.string.voices_hide_me, if (ready && hasMe) R.string.voices_hide_me_sub else R.string.voices_hide_me_needs,
            s.settings.hideWearer, ready && hasMe,
        ) { a.onSettings(s.settings.copy(hideWearer = it)) }
        SwitchRow(
            R.string.voices_changes, if (ready) R.string.voices_changes_sub else R.string.voices_changes_needs,
            s.settings.showChanges, ready,
        ) { a.onSettings(s.settings.copy(showChanges = it)) }
        SwitchRow(
            R.string.voices_names, if (ready && hasOthers) R.string.voices_names_sub else R.string.voices_names_needs,
            s.settings.showNames, ready && hasOthers,
        ) { a.onSettings(s.settings.copy(showNames = it)) }
    }
}

@Composable
private fun SwitchRow(title: Int, sub: Int, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val label = stringResource(title)
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        Column(Modifier.weight(1f)) {
            TitleText(label, OuverType.Label, color = if (enabled) OuverColor.Text1 else OuverColor.Text3)
            SubText(stringResource(sub))
        }
        OuverToggle(on && enabled, onChange, label, enabled = enabled)
    }
}

/** The wearer's own voice: record it, or record it again (a new recording replaces the old). */
@Composable
private fun YourVoice(s: VoicesState, a: VoicesActions, list: VoiceListActions) {
    val me = s.voices.firstOrNull { it.isWearer }
    OuverCard(Modifier.fillMaxWidth()) {
        // "Record again" drops under the name where both do not fit (M13a-3: it overlapped the row).
        TextActionRow(
            Modifier.fillMaxWidth(),
            leading = { DeviceIcon(OuverIcons.User, dim = me == null, accent = OuverColor.VoiceMe) },
            pinned = if (me != null) ({ OuverIconButton(OuverIcons.Trash, stringResource(R.string.voices_delete_mine), { list.onDelete(me.id) }) }) else null,
            actions = {
                OuverButton(
                    stringResource(if (me == null) R.string.voices_record else R.string.voices_record_again),
                    a.onRecordMe,
                    kind = if (me == null) ButtonKind.TEAL else ButtonKind.GHOST,
                    icon = if (me == null) OuverIcons.Mic else null,
                )
            },
        ) {
            Column {
                CardTitle(stringResource(R.string.voices_your_voice))
                if (me != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                        ToneDot(OuverColor.Teal)
                        LabelText(stringResource(R.string.voices_recorded_on, date(me.createdMs)), OuverType.LabelSmall, color = OuverColor.Teal)
                    }
                } else {
                    SubText(stringResource(R.string.voices_your_voice_none))
                }
            }
        }
    }
}

/** Known people, with rename and delete, and the way to add one (through the consent notice). */
@Composable
private fun KnownVoices(s: VoicesState, a: VoiceListActions, recordingNow: EnrolState? = null) {
    val others = s.voices.filter { !it.isWearer }
    // The hint moves under the title where both do not fit on one line (German, M13a-3).
    TextActionRow(
        Modifier.fillMaxWidth().padding(horizontal = Space.S1),
        actions = { LabelText(stringResource(R.string.voices_known_hint), OuverType.LabelSmall, color = OuverColor.Text3) },
        gap = Space.S2,
    ) {
        NoWrapText(stringResource(R.string.voices_known), OuverType.Label)
    }
    if (others.isNotEmpty() || recordingNow != null) {
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S2) {
            others.forEach { v -> VoiceRow(v, a, editable = recordingNow == null) }
            val who = (recordingNow as? EnrolState.Recording)?.who
            if (who != null && !who.isWearer) RecordingRow(who, recordingNow.kept)
        }
    } else {
        SubText(stringResource(R.string.voices_known_none), Modifier.padding(horizontal = Space.S1))
    }
    if (recordingNow == null && s.model == ModelState.Installed) {
        OuverButton(stringResource(R.string.voices_add_person), a.onAdd, Modifier.fillMaxWidth(), icon = OuverIcons.Plus)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
            OuverIcon(OuverIcons.Info, OuverColor.Text3, size = Size.IconSmall)
            SubText(stringResource(R.string.voices_others_letters))
        }
    }
}

@Composable
private fun VoiceRow(v: KnownVoice, a: VoiceListActions, editable: Boolean) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        SpeakerAvatar(look(v.name, v.color))
        Column(Modifier.weight(1f)) {
            TruncatedText(v.name, OuverType.Label, maxLines = 1)
            SubText(stringResource(R.string.voices_added_on, date(v.createdMs)))
        }
        if (editable) {
            OuverIconButton(OuverIcons.Edit, stringResource(R.string.voices_rename_who, v.name), { a.onRename(v.id) })
            OuverIconButton(OuverIcons.Trash, stringResource(R.string.voices_delete_who, v.name), { a.onDelete(v.id) })
        }
    }
}

@Composable
private fun RecordingRow(who: Enrollee, kept: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S2), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        SpeakerAvatar(look(who.name, who.color))
        Column(Modifier.weight(1f)) {
            TruncatedText(who.name, OuverType.Label, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                ToneDot(OuverColor.Amber)
                NoWrapText(stringResource(R.string.voices_recording_row, kept + 1, VoiceRules.ENROL_VECTORS), OuverType.LabelSmall, color = OuverColor.Amber)
            }
        }
    }
}

// ---------- Recording (P3, P4, P5; T2) ----------

/**
 * One sentence at a time, read aloud from the card. Nothing is saved until all four were heard;
 * a sentence too short to use is asked for again with an amber note.
 */
@Composable
private fun Recording(state: EnrolState, a: VoicesActions, modifier: Modifier, showHeader: Boolean) {
    val motion = LocalMotion.current
    AnimatedContent(
        targetState = state,
        contentKey = { it::class },
        transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Short)) },
        label = "recording",
        modifier = modifier,
    ) { st ->
        when (st) {
            is EnrolState.Recording -> {
                val name = whoName(st.who)
                // Phone landscape: under the card the mic block got 17 dp of height (M13a-5 audit), so it
                // takes a column of its own beside the rest, at the full height.
                val side = LocalSizeClass.current == SizeClass.PHONE_LANDSCAPE
                val mic = @Composable { m: Modifier ->
                    Column(m, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.S2, Alignment.CenterVertically)) {
                        RoundAction(RoundKind.MAIN, OuverIcons.Mic, stringResource(if (st.listening) R.string.voices_listening else R.string.voices_starting), onClick = {})
                        Equalizer(active = st.listening)
                        // Full width: shrink-wrapped and centred, the pt sentence measured 1 px wider than its box (M13a-5 audit).
                        // In the phone-landscape column the too-short warning takes the hint's place: both
                        // did not fit its height in German (approved mockup voices-recording-phone-land).
                        if (!(side && st.tooShort)) SubText(
                            if (st.who.isWearer) stringResource(R.string.voices_hold_me) else stringResource(R.string.voices_hold_near, name),
                            Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                    }
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                        if (showHeader) BackHeaderClose(stringResource(R.string.voices_recording_title, name), a.onCancelRecording)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                            SpeakerAvatar(look(name, st.who.color))
                            Column(Modifier.weight(1f)) {
                                // Wraps at a large font: "Recording Rita, sentence 3 of 4" was cut in landscape (M13a-5).
                                LabelText(
                                    if (showHeader) stringResource(R.string.voices_sentence_of, st.kept + 1, VoiceRules.ENROL_VECTORS)
                                    else stringResource(R.string.voices_recording_sentence_of, name, st.kept + 1, VoiceRules.ENROL_VECTORS),
                                    OuverType.Label,
                                )
                                SubText(stringResource(R.string.voices_captions_paused))
                            }
                        }
                        OuverProgress(st.kept / VoiceRules.ENROL_VECTORS.toFloat(), Modifier.fillMaxWidth())
                        if (st.tooShort && !side) {
                            Banner(stringResource(R.string.voices_too_short), BannerKind.INFO, Modifier.fillMaxWidth())
                        }
                        val prompts = stringArrayResource(R.array.voice_prompts)
                        // The mic and Cancel are measured before the sentence card, so a long sentence shortens
                        // the card instead of pushing them to zero height (M13a-2).
                        // CardThenCentred places a second child: with the mic at the side the card is alone (M13a-5).
                        Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = if (side) Arrangement.spacedBy(Space.S3) else CardThenCentred) {
                            OuverCard(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                                NoWrapText(
                                    if (st.who.isWearer) stringResource(R.string.voices_you_read) else stringResource(R.string.voices_reads_aloud, name),
                                    OuverType.LabelSmall, color = OuverColor.Text2,
                                )
                                Gap(Space.S2)
                                // M13a-4: at 64 sp a phone showed one word a line and cut "Saturday"; the phone
                                // takes the state title size, and a sentence taller than the card scrolls inside it.
                                // Phone landscape too: 64 sp needed about 320 dp of a 360 dp screen (M13a-5).
                                val promptStyle = if (LocalSizeClass.current == SizeClass.PHONE_PORTRAIT || side) OuverType.StateTitle else OuverType.Prompt
                                androidx.compose.material3.Text(
                                    prompts[st.kept % prompts.size],
                                    Modifier.verticalScroll(rememberScrollState()),
                                    style = promptStyle,
                                    color = OuverColor.Text1,
                                )
                            }
                            if (!side) mic(Modifier.fillMaxWidth())
                        }
                        OuverButton(stringResource(R.string.voices_cancel), a.onCancelRecording, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
                    }
                    // Phone landscape: the too-short banner sits under the mic, so the sentence card keeps the
                    // left column's height (user, approved mockup voices-recording-phone-land, M13a-5).
                    if (side) Column(Modifier.width(Size.SideColumnCompact).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                        mic(Modifier.weight(1f).fillMaxWidth())
                        if (st.tooShort) Banner(stringResource(R.string.voices_too_short), BannerKind.INFO, Modifier.fillMaxWidth())
                    }
                }
            }
            is EnrolState.Saved -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S4), horizontalAlignment = Alignment.CenterHorizontally) {
                val name = whoName(st.who)
                // Phone landscape left the sample line 6 dp short, so its text was cut at the bottom
                // (M13a-5 baseline): tighter gaps there, and the block scrolls rather than squeezes.
                val gap = if (LocalSizeClass.current == SizeClass.PHONE_LANDSCAPE) Space.S3 else Space.S4
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Column(Modifier.fillMaxWidth().fadingScroll(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(gap)) {
                        Box(Modifier.size(Size.RoundMain).background(OuverColor.Teal.copy(alpha = OuverTint.Halo), CircleShape), contentAlignment = Alignment.Center) {
                            OuverIcon(OuverIcons.Check, OuverColor.Teal, size = Size.IconLarge)
                        }
                        NoWrapText(
                            if (st.who.isWearer) stringResource(R.string.voices_saved_me) else stringResource(R.string.voices_saved_title, name),
                            OuverType.StateTitle,
                        )
                        SubText(
                            if (st.who.isWearer) stringResource(R.string.voices_saved_me_text) else stringResource(R.string.voices_saved_text),
                            // Full width: a centred text in a box that wraps it ran 1 px past the box on tablets.
                            Modifier.fillMaxWidth(),
                            textAlign = TextAlign.Center,
                        )
                        if (!st.who.isWearer) {
                            ConversationLine(look(name, st.who.color), stringResource(R.string.voices_saved_sample), LineStyle.NORMAL)
                        }
                    }
                }
                OuverButton(stringResource(R.string.voices_done), a.onDoneRecording, Modifier.fillMaxWidth())
            }
            is EnrolState.Failed -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.S4)) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Banner(stringResource(R.string.voices_failed), BannerKind.ERROR, Modifier.fillMaxWidth())
                }
                OuverButton(stringResource(R.string.voices_done), a.onDoneRecording, Modifier.fillMaxWidth())
            }
            EnrolState.Idle -> Box(Modifier.fillMaxSize())
        }
    }
}

/**
 * The sentence card at the top, then the mic block centred in the room left under it, one
 * [Space.S3] gap below the card: the places the recording page had when the card fitted.
 */
private val CardThenCentred = object : Arrangement.Vertical {
    override val spacing = Space.S3

    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        outPositions[0] = 0
        val top = sizes[0] + spacing.roundToPx()
        outPositions[1] = top + ((totalSize - top - sizes[1]) / 2).coerceAtLeast(0)
    }
}

@Composable
private fun BackHeaderClose(title: String, onClose: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S2), verticalAlignment = Alignment.CenterVertically) {
        OuverIconButton(OuverIcons.Close, stringResource(R.string.voices_cancel), onClose, tint = OuverColor.Text1)
        TitleText(title, OuverType.StateTitle)
    }
}

// ---------- Sheets and dialogs (round 1 screen 7; P6, P7; T3) ----------

/** Asked before any recording of another person: their name, a colour, and what is stored. */
@Composable
private fun ConsentSheet(voices: List<KnownVoice>, onCancel: () -> Unit, onAgree: (String, Int) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(freeColor(voices)) }
    OuverDialog(onCancel, stringResource(R.string.add_close), actions = {
        Gap(Space.S4)
        OuverButton(stringResource(R.string.voices_consent_agree), { onAgree(name.trim(), color) }, Modifier.fillMaxWidth(), enabled = name.isNotBlank())
        Gap(Space.S2)
        OuverButton(stringResource(R.string.voices_consent_not_now), onCancel, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST)
    }) {
        CardTitle(stringResource(R.string.voices_add_person))
        Gap(Space.S4)
        NoWrapText(stringResource(R.string.voices_their_name), OuverType.LabelSmall, color = OuverColor.Text2)
        Gap(Space.S2)
        OuverTextField(name, { name = it.take(MAX_NAME) }, stringResource(R.string.voices_name_hint), Modifier.fillMaxWidth())
        Gap(Space.S4)
        ColourPicker(color, voices, null) { color = it }
        Gap(Space.S4)
        val who = name.trim().ifEmpty { stringResource(R.string.voices_this_person) }
        OuverCard(Modifier.fillMaxWidth()) {
            CardTitle(stringResource(R.string.voices_consent_title, who))
            Gap(Space.S2)
            ConsentPoint(OuverIcons.Mic, stringResource(R.string.voices_consent_stored))
            ConsentPoint(OuverIcons.Lock, stringResource(R.string.voices_consent_local))
            ConsentPoint(OuverIcons.Trash, stringResource(R.string.voices_consent_delete))
        }
    }
}

@Composable
private fun ConsentPoint(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String) {
    Row(Modifier.padding(vertical = Space.S1), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        OuverIcon(icon, OuverColor.Teal, size = Size.IconSmall)
        SubText(text)
    }
}

@Composable
private fun RenameSheet(v: KnownVoice, voices: List<KnownVoice>, onCancel: () -> Unit, onSave: (String, Int) -> Unit) {
    var name by rememberSaveable { mutableStateOf(v.name) }
    var color by rememberSaveable { mutableStateOf(v.color) }
    OuverDialog(onCancel, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { save, m ->
            if (save) OuverButton(stringResource(R.string.voices_save), { onSave(name.trim(), color) }, m, enabled = name.isNotBlank())
            else OuverButton(stringResource(R.string.voices_cancel), onCancel, m, kind = ButtonKind.GHOST)
        }
    }) {
        CardTitle(stringResource(R.string.voices_rename))
        Gap(Space.S4)
        NoWrapText(stringResource(R.string.voices_name), OuverType.LabelSmall, color = OuverColor.Text2)
        Gap(Space.S2)
        OuverTextField(name, { name = it.take(MAX_NAME) }, stringResource(R.string.voices_name_hint), Modifier.fillMaxWidth())
        Gap(Space.S4)
        ColourPicker(color, voices, v.id) { color = it }
    }
}

@Composable
private fun DeleteDialog(v: KnownVoice, onKeep: () -> Unit, onDelete: () -> Unit) {
    OuverDialog(onKeep, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { delete, m ->
            if (delete) OuverButton(stringResource(R.string.voices_delete), onDelete, m, kind = ButtonKind.DANGER)
            else OuverButton(stringResource(R.string.voices_keep), onKeep, m, kind = ButtonKind.GHOST)
        }
    }) {
        DeviceIcon(OuverIcons.Trash, accent = OuverColor.Danger)
        Gap(Space.S4)
        CardTitle(if (v.isWearer) stringResource(R.string.voices_delete_mine_title) else stringResource(R.string.voices_delete_title, v.name))
        Gap(Space.S2)
        SubText(stringResource(R.string.voices_delete_text))
    }
}

/** The caption colours; one already used by another person is crossed out but can still be picked. */
@Composable
private fun ColourPicker(selected: Int, voices: List<KnownVoice>, self: Long?, onPick: (Int) -> Unit) {
    val used = voices.filter { it.id != self && !it.isWearer }.map { it.color }.toSet()
    NoWrapText(stringResource(R.string.voices_colour), OuverType.LabelSmall, color = OuverColor.Text2)
    Gap(Space.S2)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        OuverColor.VoiceChoices.forEachIndexed { i, c ->
            val argb = c.toArgb()
            val on = argb == selected
            val description = stringResource(R.string.voices_colour_n, i + 1)
            val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            Box(
                Modifier.size(Size.Hit).pressScale(interaction, round = true)
                    .clickable(interaction, null, role = Role.RadioButton) { onPick(argb) }
                    .semantics { contentDescription = description; this.selected = on },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(Size.Avatar)
                        .then(if (on) Modifier.border(Size.StrokeBold, c, CircleShape).padding(Space.S1) else Modifier)
                        .background(if (argb in used) c.copy(alpha = OuverTint.Disabled) else c, CircleShape),
                )
            }
        }
    }
}

// ---------- Helpers ----------

@Composable
private fun whoName(who: Enrollee): String = if (who.isWearer) stringResource(R.string.voices_you) else who.name

private fun look(name: String, color: Int) = Speaker(name, Color(color), name.take(1).uppercase())

/** The first colour nobody uses yet, so two people rarely share one. */
private fun freeColor(voices: List<KnownVoice>): Int {
    val used = voices.map { it.color }.toSet()
    return OuverColor.VoiceChoices.map { it.toArgb() }.firstOrNull { it !in used } ?: OuverColor.VoiceChoices[0].toArgb()
}

private fun date(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

private const val MB = 1_000_000L
private const val MAX_NAME = VoiceStore.MAX_NAME
