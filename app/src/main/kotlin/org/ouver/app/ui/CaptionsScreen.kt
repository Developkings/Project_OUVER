package org.ouver.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import org.ouver.app.R
import org.ouver.app.dictionary.PendingWord
import org.ouver.app.model.ModelState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import org.ouver.app.service.CaptionError
import org.ouver.app.service.SessionPhase
import org.ouver.app.ui.design.LoadingArea
import org.ouver.app.service.SessionState
import org.ouver.app.ui.design.edgeFade
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.sideColumnWidth
import org.ouver.app.ui.design.StateIconButton
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ConversationLine
import org.ouver.app.ui.design.Equalizer
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LineStyle
import org.ouver.app.ui.design.LocalMotion
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.WrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverMenu
import org.ouver.app.ui.design.OuverProgress
import org.ouver.app.ui.design.OuverType
import org.ouver.app.speak.SpeakUi
import org.ouver.app.ui.design.RoundIcon
import org.ouver.app.ui.design.RoundKind
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.Speaker
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.readableWidth
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.core.model.ModelCatalog
import org.ouver.core.speech.CallMe
import org.ouver.core.speech.Language
import org.ouver.core.voice.SpeakerLabel
import androidx.compose.ui.graphics.Color

/** Name tags under the waiting panel; more would wrap on a phone. */
private const val MAX_NAME_TAGS = 3

/** What the captions screen can ask for. [onLater] answers controls whose feature arrives in a later milestone. */
class CaptionsActions(
    val onLanguage: (Language) -> Unit,
    val onDownload: (Language) -> Unit,
    val onStart: (Language) -> Unit,
    val onStop: () -> Unit,
    val onLater: () -> Unit,
    val onHistory: () -> Unit,
    /** Opens the "Call me" sheet. */
    val onCallMe: () -> Unit,
    /** Opens Settings from the sliders button (M11). */
    val onSettings: () -> Unit,
    /** Opens Android's page for this app, where the microphone is allowed (M13a-4). */
    val onAppSettings: () -> Unit = {},
    /** Opens the warning message sheet: a long press on Warning, or the tablet card's pencil (M13a-5). */
    val onEditWarning: () -> Unit = {},
)

/**
 * State that must survive rotation and the change of layout it brings: the conversation's scroll
 * position, and what was typed to speak (kept by the speak controller). The caller keeps it above the
 * size-class switch. [speak] and [say] are the speaking parts that joined Captions (M13a-5).
 */
class CaptionsUiState(
    val list: LazyListState,
    val speak: SpeakUi = SpeakUi(),
    val say: SpeakActions = SpeakActions.None,
    /** The sound dictionary (M08): a matched word waiting to be spoken, and whether it listens now. */
    val match: PendingWord? = null,
    val dictionaryListening: Boolean = false,
    val onMatchSpeak: () -> Unit = {},
    val onMatchCancel: () -> Unit = {},
)

/**
 * Live captions, as a conversation, with speaking for the user below it (approved mockups:
 * docs/mockups/directions/b, screen 1; docs/mockups/screens/m13a5/captions-speak-fused.* and, for the
 * phone control row, captions-speak-fused-b.*). Each size class declares its own layout; nothing is
 * measured at runtime:
 * - phone portrait: title with language and settings; one row of 48 dp controls (sources, info, Pause,
 *   Warning); the conversation; the typing row. While typing, Recent shows as chips and the tab bar hides.
 * - tablet portrait: the same, with chips for the sources and History, and Recent chips always shown.
 * - phone landscape: title, conversation and typing row on the left; sources, Pause and Warning on the right.
 * - tablet landscape: every control in the header row, the typing row under the conversation; the side
 *   column holds the warning text and Recent.
 */
@Composable
fun CaptionsScreen(
    language: Language,
    session: SessionState,
    modelStates: Map<Language, ModelState>,
    ui: CaptionsUiState,
    actions: CaptionsActions,
    notice: String?,
    callMe: CallMeSettings,
) {
    val model = modelStates[language] ?: ModelState.NotInstalled
    val downloading = modelStates.values.any { it is ModelState.Downloading }
    val parts = CaptionParts(language, session, model, downloading, actions, callMe, ui.dictionaryListening)
    parts.notReady = Language.entries.filter { modelStates[it] != ModelState.Installed }.toSet()
    when (LocalSizeClass.current) {
        SizeClass.PHONE_PORTRAIT, SizeClass.TABLET_PORTRAIT -> PortraitLayout(parts, ui, notice)
        SizeClass.PHONE_LANDSCAPE -> PhoneLandscapeLayout(parts, ui, notice)
        SizeClass.TABLET_LANDSCAPE -> TabletLandscapeLayout(parts, ui, notice)
    }
}

/** Inputs shared by the three layouts. */
private class CaptionParts(
    val language: Language,
    val session: SessionState,
    val model: ModelState,
    val downloading: Boolean,
    val actions: CaptionsActions,
    val callMe: CallMeSettings,
    val dictionaryListening: Boolean,
) {
    val running get() = session.phase != SessionPhase.IDLE
    val ready get() = model == ModelState.Installed

    /** Languages whose model is not ready; the phone portrait menu marks them "Download" (M12d). */
    var notReady: Set<Language> = emptySet()

    /** Waiting for the user's name: the screen shows the waiting panel instead of the conversation. */
    val waiting get() = running && session.waitingForName
}

// ---------- Layouts per size class ----------

/** Phone portrait and tablet portrait: header, control row, conversation, then the typing row above the pill. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortraitLayout(p: CaptionParts, ui: CaptionsUiState, notice: String?) {
    val tablet = LocalSizeClass.current.isTablet
    // Phones show the state sentence only on the info button (user, M13a-5); tablets always show it.
    var info by rememberSaveable { mutableStateOf(false) }
    // The keyboard hides the tab bar (AppFrame), so the typing row sits right on the keyboard.
    val typing = WindowInsets.isImeVisible
    Column(Modifier.fillMaxSize().padding(bottom = if (typing) Space.S2 else Space.NavClearance)) {
        PageHeader(p, Modifier.fillMaxWidth().padding(start = Space.S5, end = Space.S2, top = Space.S3), showSub = tablet || info) {
            // M12d: on a phone in portrait the chip covered the state, so the globe stands alone.
            if (tablet) LanguageChip(p) else LanguageButton(p)
            // Phones reach History from Settings (variant B: 8 buttons of 48 dp do not fit 360 dp).
            if (tablet) HistoryChip(p)
            OuverIconButton(OuverIcons.Settings, stringResource(R.string.nav_settings), p.actions.onSettings)
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.S4, vertical = Space.S2),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.S2),
        ) {
            if (tablet) {
                // The chips wrap to a second line where they do not fit (M13a-2: "Call me" was squeezed to nothing).
                FlowRow(
                    Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(Space.S2),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    SourceChips(p)
                    CallMeChip(p)
                }
            } else {
                SourceIcons(p, Modifier.weight(1f), info = info) { info = !info }
            }
            SessionControls(p, ui)
        }
        // The messages and the match card share the weighted area with the conversation, so the typing
        // row below is measured first and keeps its full height; a tall card scrolls instead (M13a-4b).
        ConversationArea(p, ui, notice, wide = tablet, inset = Space.S4, modifier = Modifier.weight(1f).fillMaxWidth())
        SpeakArea(ui, chips = tablet || typing, wide = tablet, modifier = Modifier.fillMaxWidth().padding(horizontal = Space.S4))
    }
}

/**
 * The conversation, with the status messages above it and the matched word below it (M08 frame 4: it
 * counts down above the dock). Each message area takes at most [MESSAGE_SHARE] of the height and
 * scrolls past that, so the conversation always keeps a part of the area (M13a-5: measured before
 * it, a tall message at font 2.0 could take all of it).
 */
@Composable
private fun ConversationArea(p: CaptionParts, ui: CaptionsUiState, notice: String?, wide: Boolean, inset: Dp, modifier: Modifier) {
    BoxWithConstraints(modifier) {
        val cap = Modifier.heightIn(max = maxHeight * MESSAGE_SHARE).padding(horizontal = inset)
        Column(Modifier.fillMaxSize()) {
            StatusMessages(p, notice, cap.fadingScroll())
            Conversation(p, ui.list, wide = wide, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = inset))
            Match(ui, cap.padding(top = Space.S2).fadingScroll())
        }
    }
}

private const val MESSAGE_SHARE = 0.45f

/** Phone landscape: compact rail (from the frame), conversation and typing row in the middle, controls on the right. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneLandscapeLayout(p: CaptionParts, ui: CaptionsUiState, notice: String?) {
    var info by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // History and Settings sit beside the language here (M13a-3): in the narrow right
            // column the microphone chip squeezed them to 0–46 dp.
            PageHeader(p, Modifier.fillMaxWidth(), showSub = info) {
                LanguageChip(p)
                HistoryButton(p)
                OuverIconButton(OuverIcons.Settings, stringResource(R.string.nav_settings), p.actions.onSettings)
            }
            // Messages and the matched word sit with the conversation here, as in portrait: the right
            // column is too short and narrow for them (M13a-5: the match card pushed the dock to 0 dp
            // and its tag was wider than the column).
            ConversationArea(p, ui, notice, wide = false, inset = Space.None, modifier = Modifier.weight(1f).fillMaxWidth())
            SpeakArea(ui, chips = WindowInsets.isImeVisible, wide = false, modifier = Modifier.fillMaxWidth())
        }
        Column(Modifier.width(sideColumnWidth()).fillMaxHeight().padding(top = Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
            // The same icon row as phone portrait (user, M13a-5); the state sentence shows in the left column.
            SourceIcons(p, Modifier, info = info) { info = !info }
            SessionControls(p, ui)
        }
    }
}

/** Tablet landscape: every control in the header row, conversation and typing row on the left; warning text and Recent on the right. */
@Composable
private fun TabletLandscapeLayout(p: CaptionParts, ui: CaptionsUiState, notice: String?) {
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // The header's sentence sits under the whole row, as on tablets in portrait (m13a5 T1).
            PageHeader(p, Modifier.fillMaxWidth().padding(top = Space.S2), showSub = true) {
                SourceIcons(p, Modifier)
                SessionControls(p, ui)
                LanguageButton(p)
                HistoryButton(p)
            }
            ConversationArea(p, ui, notice, wide = true, inset = Space.None, modifier = Modifier.weight(1f).fillMaxWidth().padding(top = Space.S3))
            SpeakArea(ui, chips = false, wide = true, modifier = Modifier.fillMaxWidth())
        }
        Column(
            Modifier.width(sideColumnWidth()).fillMaxHeight().fadingScroll().padding(top = Space.S2),
            verticalArrangement = Arrangement.spacedBy(Space.S3),
        ) {
            WarningText(ui.speak, p.actions.onEditWarning)
            RecentList(ui.speak, ui.say)
        }
    }
}

/**
 * Speaking under the conversation: the no-voice banner when nothing can be said, Recent as chips when
 * [chips], then the typing row.
 */
@Composable
private fun SpeakArea(ui: CaptionsUiState, chips: Boolean, wide: Boolean, modifier: Modifier) {
    Column(modifier.padding(vertical = Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        NoVoiceBanner(ui.speak, ui.say)
        if (chips) RecentChips(ui.speak, ui.say)
        SpeakComposer(ui.speak, ui.say, wide = wide)
    }
}

// ---------- Blocks ----------

/**
 * The page header: the state title with the header buttons on one line, and the status sentence
 * under both at the full width (M13a-3: beside the buttons it took two or three lines on the
 * 360 dp phone, where the mockup has one).
 */
@Composable
private fun PageHeader(p: CaptionParts, modifier: Modifier, showSub: Boolean, buttons: @Composable RowScope.() -> Unit) {
    val motion = LocalMotion.current
    Column(modifier.animateContentSize(motion.tween(MotionToken.Short))) {
        TextActionRow(Modifier.fillMaxWidth(), pinned = buttons, gap = Space.S2) { StateTitle(p) }
        if (showSub) StateSub(p)
    }
}

@Composable
private fun StateTitle(p: CaptionParts) {
    if (p.waiting) {
        TitleText(stringResource(R.string.call_me_state_waiting), OuverType.StateTitle)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        TitleText(stringResource(stateTexts(p).first), OuverType.StateTitle)
        Equalizer(active = p.session.phase == SessionPhase.LISTENING)
    }
}

@Composable
private fun StateSub(p: CaptionParts) {
    if (p.waiting) {
        NoWrapText(stringResource(R.string.call_me_state_for, p.callMe.names.first()), OuverType.LabelSmall, color = OuverColor.Text2)
        return
    }
    // A sentence: it may wrap in long languages, never run under the buttons.
    WrapText(stringResource(stateTexts(p).second), OuverType.LabelSmall, color = OuverColor.Text2)
}

/** The title and sentence string ids for the state (not used while waiting for a name). */
private fun stateTexts(p: CaptionParts): Pair<Int, Int> =
    when {
        p.session.phase == SessionPhase.LISTENING -> R.string.captions_state_listening to when {
            p.callMe.active -> R.string.call_me_heard
            p.dictionaryListening -> R.string.dictionary_captions_listening
            else -> R.string.captions_sub_listening
        }
        p.session.phase == SessionPhase.LOADING -> R.string.captions_state_starting to R.string.captions_loading_model
        // M13a-4: the title never says "Ready" while captions cannot start (user, 2026-12-07).
        p.session.error != null -> R.string.captions_state_stopped to R.string.captions_sub_error
        p.model is ModelState.Downloading -> R.string.captions_state_downloading to R.string.captions_sub_downloading
        !p.ready -> R.string.captions_state_not_ready to R.string.captions_sub_no_model
        p.session.transcript.lines.isNotEmpty() -> R.string.captions_state_paused to R.string.captions_sub_ready
        else -> R.string.captions_state_ready to R.string.captions_sub_ready
    }

@Composable
private fun LanguageChip(p: CaptionParts) {
    var open by remember { mutableStateOf(false) }
    Box {
        OuverChip(
            stringResource(Messages.language(p.language)),
            icon = OuverIcons.Globe,
            onClick = if (p.running) null else ({ open = true }),
        )
        val names = Language.entries.map { stringResource(Messages.language(it)) }
        OuverMenu(open, { open = false }, names, Language.entries.indexOf(p.language)) {
            open = false
            p.actions.onLanguage(Language.entries[it])
        }
    }
}

/** Phone portrait: the globe as a 48 dp icon button; its menu names every language. */
@Composable
private fun LanguageButton(p: CaptionParts) {
    var open by remember { mutableStateOf(false) }
    Box {
        OuverIconButton(
            OuverIcons.Globe,
            stringResource(R.string.captions_language_button, stringResource(Messages.language(p.language))),
            { open = true },
            enabled = !p.running,
            tint = OuverColor.Teal,
        )
        val names = Language.entries.map { stringResource(Messages.language(it)) }
        val download = stringResource(R.string.languages_menu_download)
        OuverMenu(open, { open = false }, names, Language.entries.indexOf(p.language), trailing = Language.entries.map { if (it in p.notReady) download else null }) {
            open = false
            p.actions.onLanguage(Language.entries[it])
        }
    }
}

@Composable
private fun SourceChips(p: CaptionParts) {
    OuverChip(stringResource(R.string.source_phone_mic), icon = OuverIcons.Mic)
    OuverChip(stringResource(R.string.device_display), icon = OuverIcons.Pendant, trailing = stringResource(R.string.device_not_connected), onClick = p.actions.onLater)
}

/**
 * Phones and tablet landscape: the microphone, the display and "Call me" as one row of icons, teal
 * while on or connected and amber while off (user, M13a-5: as chips they took up to three lines, and
 * the conversation started lower). The same taps as the chips; names and states are read aloud.
 * With [onInfo], an info button ends the row and shows or hides the state sentence.
 */
@Composable
private fun SourceIcons(p: CaptionParts, modifier: Modifier, info: Boolean = false, onInfo: (() -> Unit)? = null) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        StateIconButton(OuverIcons.Mic, stringResource(R.string.source_phone_mic), on = true)
        StateIconButton(
            OuverIcons.Pendant,
            stringResource(R.string.device_display),
            on = false,
            state = stringResource(R.string.device_not_connected),
            onClick = p.actions.onLater,
        )
        val label = if (p.callMe.active) stringResource(R.string.call_me_chip_on, p.callMe.names.first()) else stringResource(R.string.call_me_chip_off)
        StateIconButton(OuverIcons.Ear, label, on = p.callMe.active, onClick = p.actions.onCallMe)
        if (onInfo != null) {
            OuverIconButton(
                OuverIcons.Info,
                stringResource(R.string.captions_state_info),
                onInfo,
                tint = if (info) OuverColor.Teal else OuverColor.Text2,
            )
        }
    }
}

/** "Call me" mode: amber with the name while on, a plain chip while off. Opens the sheet. */
@Composable
private fun CallMeChip(p: CaptionParts) {
    if (p.callMe.active) {
        OuverChip(stringResource(R.string.call_me_chip_on, p.callMe.names.first()), icon = OuverIcons.Ear, onClick = p.actions.onCallMe, active = true)
    } else {
        OuverChip(stringResource(R.string.call_me_chip_off), icon = OuverIcons.Ear, onClick = p.actions.onCallMe)
    }
}

@Composable
private fun HistoryButton(p: CaptionParts) =
    OuverIconButton(OuverIcons.Clock, stringResource(R.string.captions_history), p.actions.onHistory)

@Composable
private fun HistoryChip(p: CaptionParts) =
    OuverChip(stringResource(R.string.captions_history), icon = OuverIcons.History, onClick = p.actions.onHistory)

/** Shown instead of the conversation while "Call me" waits for a name (M04b mockup, frame 1). */
@Composable
private fun WaitingPanel(p: CaptionParts, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        DeviceIcon(OuverIcons.Ear, accent = OuverColor.Amber)
        Gap(Space.S5)
        TitleText(stringResource(R.string.call_me_waiting_title), OuverType.CardTitle)
        Gap(Space.S2)
        SubText(stringResource(R.string.call_me_waiting_text), Modifier.fillMaxWidth().readableWidth(), textAlign = TextAlign.Center) // shrink-wrapped, centred German ran past its box (M13a-5)
        Gap(Space.S4)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            p.callMe.names.take(MAX_NAME_TAGS).forEach { OuverChip(it, active = true) }
        }
    }
}

/** Errors, the model download and the "later" notice, in that order. */
@Composable
private fun StatusMessages(p: CaptionParts, notice: String?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S2)) {
        p.session.error?.let { error ->
            // A refused microphone is fixed in Android's app page, so the banner leads there (M13a-4).
            val action: (@Composable () -> Unit)? = if (error == CaptionError.MIC_PERMISSION) {
                { OuverButton(stringResource(R.string.devices_permission_open), p.actions.onAppSettings, kind = ButtonKind.AMBER) }
            } else null
            Banner(stringResource(Messages.caption(error)), BannerKind.ERROR, action = action)
        }
        if (!p.ready && !p.running) ModelCard(p)
        notice?.let { Banner(it, BannerKind.INFO) }
    }
}

@Composable
private fun ModelCard(p: CaptionParts) {
    val mb = (ModelCatalog.forLanguage(p.language).sizeBytes / 1_000_000).toInt()
    // M13a-4: a failed download is marked in the danger colour, so it no longer looks like "not
    // downloaded"; the size shows once, in the sentence when there is one that names it.
    val failed = p.model is ModelState.Failed
    OuverCard(Modifier.fillMaxWidth(), accent = if (failed) OuverColor.Danger else null) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            if (failed) Icon(OuverIcons.Alert, null, tint = OuverColor.Danger, modifier = Modifier.size(Size.Icon))
            CardTitle(stringResource(R.string.model_title), Modifier.weight(1f))
            if (p.model is ModelState.Downloading) NoWrapText(stringResource(R.string.model_size_mb, mb), OuverType.LabelSmall, color = OuverColor.Text2)
        }
        Gap(Space.S2)
        when (val state = p.model) {
            is ModelState.Downloading -> {
                SubText(stringResource(R.string.model_downloading, (state.fraction * 100).toInt()))
                Gap(Space.S2)
                OuverProgress(state.fraction)
            }
            is ModelState.Failed -> {
                SubText(stringResource(Messages.install(state.error)))
                ActionRow(listOf(Unit)) { _, m ->
                    OuverButton(stringResource(R.string.model_download_again), { p.actions.onDownload(p.language) }, m, icon = OuverIcons.Download, enabled = !p.downloading)
                }
            }
            else -> {
                SubText(stringResource(R.string.model_not_installed, mb))
                ActionRow(listOf(Unit)) { _, m ->
                    OuverButton(stringResource(R.string.model_download), { p.actions.onDownload(p.language) }, m, icon = OuverIcons.Download, enabled = !p.downloading)
                }
            }
        }
    }
}

/**
 * How a labelled line looks (M04c): a known person by name in their colour, an unknown voice as
 * "Speaker A" with its letter. Null for a line without a label.
 */
@Composable
fun speakerLook(label: SpeakerLabel?): Speaker? = when (label) {
    null -> null
    is SpeakerLabel.Named -> Speaker(label.name, Color(label.color), label.name.take(1).uppercase())
    is SpeakerLabel.Letter -> Speaker(stringResource(R.string.voice_speaker_letter, label.letter.toString()), OuverColor.VoiceNeutral, label.letter.toString())
    // M04d mockup frame 1: "You", amber, with the person icon.
    SpeakerLabel.Wearer -> Speaker(stringResource(R.string.voice_you), OuverColor.VoiceMe, icon = OuverIcons.User)
    // M08 mockup frame 5: "You, from your dictionary", amber, with the book icon.
    SpeakerLabel.FromDictionary -> Speaker(stringResource(R.string.dictionary_line_label), OuverColor.VoiceMe, icon = OuverIcons.Dictionary)
    // M13a-5 mockup: what the user typed and the phone said, "You", amber, with the speak icon.
    SpeakerLabel.Typed -> Speaker(stringResource(R.string.voice_you), OuverColor.VoiceMe, icon = OuverIcons.Speak)
}

/** The conversation. Labelled lines show their speaker; the rest share the neutral colour. */
@Composable
private fun Conversation(p: CaptionParts, list: LazyListState, wide: Boolean, modifier: Modifier) {
    if (p.waiting) {
        WaitingPanel(p, modifier)
        return
    }
    val lines = p.session.transcript.lines
    val pending = p.session.transcript.pending
    val count = lines.size + if (pending.isEmpty()) 0 else 1
    // In "Call me" mode the name is marked wherever it was heard.
    val names = p.callMe.names
    val finder = remember(names) { if (p.callMe.active) CallMe(names) else null }
    // Follow the newest words, as a reader of live captions expects.
    // scrollToItem aligns the newest caption's top; a caption taller than the area then hid its end
    // (M12d item 5), so scroll on until its last line sits at the bottom.
    LaunchedEffect(count, pending) {
        if (count == 0) return@LaunchedEffect
        list.scrollToItem(count - 1)
        val info = list.layoutInfo
        val last = info.visibleItemsInfo.lastOrNull { it.index == count - 1 } ?: return@LaunchedEffect
        val hidden = last.offset + last.size - info.viewportEndOffset
        if (hidden > 0) list.scrollBy(hidden.toFloat())
    }
    if (count == 0) {
        // M13a-4: the ring while the model loads; the empty-state line only when captions can start.
        when {
            p.session.phase == SessionPhase.LOADING -> LoadingArea(modifier)
            p.session.error != null || !p.ready -> Box(modifier)
            else -> Box(modifier, contentAlignment = Alignment.Center) {
                // Full width: a shrink-wrapped centred line measured 1 px wider than its box (audit overflow).
                SubText(stringResource(R.string.captions_empty), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
        return
    }
    val speaker = Speaker(name = null, color = OuverColor.VoiceNeutral)
    val motion = LocalMotion.current
    LazyColumn(modifier.edgeFade(list), state = list, verticalArrangement = Arrangement.spacedBy(Space.S3, Alignment.Bottom)) {
        itemsIndexed(lines, key = { index, _ -> index }) { index, line ->
            // Older lines dim, so the eye lands on the newest ones; the wearer's own lines sit on the right.
            val label = p.session.transcript.speakerOf(index)
            val style = when {
                label == SpeakerLabel.Wearer || label == SpeakerLabel.FromDictionary || label == SpeakerLabel.Typed -> LineStyle.ME
                index < lines.size - 2 -> LineStyle.OLD
                else -> LineStyle.NORMAL
            }
            ConversationLine(
                speakerLook(label) ?: speaker,
                line,
                style,
                Modifier.readableWidth().animateItem(motion.tween(MotionToken.Medium), motion.tween(MotionToken.Medium), motion.tween(MotionToken.Short)),
                mark = finder?.find(line),
            )
        }
        if (pending.isNotEmpty()) {
            item(key = "live") {
                ConversationLine(speaker, pending, LineStyle.LIVE, Modifier.readableWidth(), liveTag = stringResource(R.string.captions_live_tag), wide = wide, mark = finder?.find(pending))
            }
        }
    }
}

/**
 * Start or pause, then Warning, as same-size round icons beside the sources (user, M13a-5). Warning
 * says the warning message; a long press opens its edit sheet. It stays enabled without a voice, so the
 * long press still works; saying then reports the missing voice.
 */
@Composable
private fun SessionControls(p: CaptionParts, ui: CaptionsUiState) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically) {
        if (p.running) {
            RoundIcon(RoundKind.MAIN, OuverIcons.Pause, stringResource(R.string.captions_action_pause), p.actions.onStop)
        } else {
            RoundIcon(RoundKind.MAIN, OuverIcons.Play, stringResource(R.string.captions_action_start), { p.actions.onStart(p.language) }, enabled = p.ready)
        }
        RoundIcon(
            RoundKind.WARN,
            OuverIcons.Alert,
            stringResource(R.string.captions_action_warning),
            ui.say.onSayWarning,
            onLongClick = p.actions.onEditWarning,
            longLabel = stringResource(R.string.speak_warning_edit),
        )
    }
}

@Composable
private fun Match(ui: CaptionsUiState, modifier: Modifier) {
    val p = ui.match ?: return
    MatchCard(p, stringResource(R.string.dictionary_from_dictionary, p.percent), OuverIcons.Dictionary, ui.onMatchCancel, ui.onMatchSpeak, modifier)
}

