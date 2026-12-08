package org.ouver.app.ui

import android.text.format.DateFormat
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import org.ouver.app.R
import org.ouver.app.speak.Said
import org.ouver.app.speak.SpeakProblem
import org.ouver.app.speak.SpeakSettings
import org.ouver.app.speak.SpeakUi
import org.ouver.app.speak.VoiceState
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ComposerRow
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LabelText
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverTextArea
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.TextLink
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.ui.design.WarningTextCard
import org.ouver.app.ui.design.WordCut
import org.ouver.core.predict.SpeakLanguage

/*
 * Speaking for the user, as parts of the Captions screen (user, M13a-5: Speak joined Captions; approved
 * mockup docs/mockups/screens/m13a5/captions-speak-fused.*, phone row variant B). The speaking language
 * follows the captions language, so there is no language picker here.
 */

/** What the speaking parts can ask for. */
class SpeakActions(
    val onText: (String) -> Unit,
    val onSay: () -> Unit,
    val onSayWarning: () -> Unit,
    val onSayAgain: (Said) -> Unit,
    val onOpenTtsSettings: () -> Unit,
    val onSaveWarning: (String) -> Unit,
    val onStandardWarning: () -> Unit,
) {
    companion object {
        /** No speaking: for screens and tests that show captions only. */
        val None = SpeakActions({}, {}, {}, {}, {}, {}, {})
    }
}

/** The message for a speaking problem, from strings.xml. */
@StringRes
fun SpeakProblem.message(): Int = when (this) {
    SpeakProblem.SPEAK_FAILED -> R.string.speak_problem_failed
    SpeakProblem.NO_VOICE -> R.string.speak_problem_no_voice
    SpeakProblem.WORD_NOT_SAVED -> R.string.speak_problem_word
    SpeakProblem.LIST_FAILED -> R.string.speak_problem_list
}

/** The name of a speaking language, from strings.xml. */
@StringRes
fun SpeakLanguage.label(): Int = when (this) {
    SpeakLanguage.ENGLISH -> R.string.speak_lang_english
    SpeakLanguage.PORTUGUESE -> R.string.speak_lang_portuguese
    SpeakLanguage.GERMAN -> R.string.speak_lang_german
    SpeakLanguage.FRENCH -> R.string.speak_lang_french
    SpeakLanguage.ITALIAN -> R.string.speak_lang_italian
    SpeakLanguage.SPANISH -> R.string.speak_lang_spanish
}

/** True while no offline voice can speak: the phone has no voice for the language, or no speech engine. */
val SpeakUi.noVoice get() = voice == VoiceState.NO_VOICE || voice == VoiceState.NO_ENGINE

/** Above the typing row while nothing can be said: what is missing, and where Android adds it. */
@Composable
fun NoVoiceBanner(ui: SpeakUi, a: SpeakActions, modifier: Modifier = Modifier) {
    if (!ui.noVoice) return
    val name = stringResource(ui.language.label())
    val engine = ui.voice == VoiceState.NO_ENGINE
    Banner(
        text = if (engine) stringResource(R.string.speak_no_engine_body) else stringResource(R.string.speak_no_voice_body, name),
        kind = BannerKind.INFO,
        title = if (engine) stringResource(R.string.speak_no_engine_title) else stringResource(R.string.speak_no_voice_title, name),
        modifier = modifier,
    ) {
        OuverButton(stringResource(R.string.speak_open_settings), a.onOpenTtsSettings, kind = ButtonKind.TEAL)
    }
}

/**
 * The typing row: the text, typed with the phone's own keyboard, and the speak icon. The text lives in
 * the speak controller, so it survives rotation and keys from a connected keypad show here too.
 */
@Composable
fun SpeakComposer(ui: SpeakUi, a: SpeakActions, modifier: Modifier = Modifier, wide: Boolean = false) {
    val full = ui.compose.full
    var field by remember { mutableStateOf(TextFieldValue(full, TextRange(full.length))) }
    // Text changed from outside (said and cleared, or a keypad key): show it, with the cursor at the end.
    if (field.text != full) field = TextFieldValue(full, TextRange(full.length))
    ComposerRow(
        value = field,
        onValueChange = { field = it; if (it.text != full) a.onText(it.text) },
        placeholder = stringResource(if (ui.loading) R.string.speak_loading else R.string.speak_placeholder),
        speakLabel = stringResource(R.string.captions_action_speak),
        canSend = ui.canSpeak && full.isNotBlank(),
        onSend = a.onSay,
        modifier = modifier,
        wide = wide,
    )
}

/** Phrases said since the app opened, as one scrolling row of chips; a tap says one again (m13a5 P2). */
@Composable
fun RecentChips(ui: SpeakUi, a: SpeakActions, modifier: Modifier = Modifier) {
    if (ui.recent.isEmpty()) return
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        ui.recent.forEach { said ->
            OuverChip(
                WordCut.cut(said.text, RECENT_CHIP_CHARS),
                icon = OuverIcons.History,
                onClick = if (ui.canSpeak) ({ a.onSayAgain(said) }) else null,
            )
        }
    }
}

/** A chip shows the start of a long phrase, so a few chips fit on a phone. */
private const val RECENT_CHIP_CHARS = 32

/** Tablets: the same phrases as a list with the time each was said (m13a5 T1 side column). */
@Composable
fun RecentList(ui: SpeakUi, a: SpeakActions) {
    // The hint moves under the title where both do not fit on one line (large font, M13a-5).
    TextActionRow(
        Modifier.fillMaxWidth().padding(top = Space.S2, start = Space.S1, end = Space.S1),
        actions = { LabelText(stringResource(R.string.speak_recent_hint), OuverType.LabelSmall, color = OuverColor.Text3) },
        gap = Space.S2,
    ) {
        LabelText(stringResource(R.string.speak_recent), OuverType.Label, color = OuverColor.Text2)
    }
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S2) {
        if (ui.recent.isEmpty()) {
            SubText(stringResource(R.string.speak_recent_empty), Modifier.padding(Space.S3))
        }
        val context = LocalContext.current
        val format = remember(context) { DateFormat.getTimeFormat(context) }
        ui.recent.forEach { said ->
            Row(
                Modifier.fillMaxWidth().padding(start = Space.S3),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S2),
            ) {
                TruncatedText(said.text, OuverType.Body, maxLines = 2, modifier = Modifier.weight(1f), color = OuverColor.Text1)
                NoWrapText(format.format(said.atMs), OuverType.LabelSmall, color = OuverColor.Text3)
                OuverIconButton(
                    OuverIcons.Speak,
                    stringResource(R.string.speak_say_again, said.text),
                    { a.onSayAgain(said) },
                    enabled = ui.canSpeak,
                    tint = OuverColor.Amber,
                )
            }
        }
    }
}

/** Tablets: the warning's text with its edit pencil. */
@Composable
fun WarningText(ui: SpeakUi, onEdit: () -> Unit) {
    WarningTextCard(
        title = stringResource(R.string.speak_warning_title),
        quote = if (ui.loading) null else stringResource(R.string.speak_quote, ui.warning),
        editLabel = stringResource(R.string.speak_warning_edit),
        onEdit = onEdit,
    )
}

/**
 * Editing the warning message (m07a mockup): a sheet on phones in portrait, a centred dialog elsewhere.
 * Until the user saves their own, the standard message in the app's language is used. Opened by a long
 * press on Warning, the tablet card's pencil, or Settings.
 */
@Composable
fun WarningSheet(ui: SpeakUi, a: SpeakActions, onClose: () -> Unit) {
    var text by rememberSaveable { mutableStateOf(ui.warning) }
    OuverDialog(onClose, stringResource(R.string.speak_close), actions = {
        ActionRow(listOf(false, true)) { save, m ->
            if (save) OuverButton(stringResource(R.string.speak_save), { a.onSaveWarning(text); onClose() }, m, enabled = SpeakSettings.clean(text) != null)
            else OuverButton(stringResource(R.string.speak_cancel), onClose, m, kind = ButtonKind.GHOST)
        }
    }) {
        CardTitle(stringResource(R.string.speak_warning_title))
        Gap(Space.S2)
        SubText(stringResource(R.string.speak_warning_sheet_sub))
        Gap(Space.S3)
        OuverTextArea(
            value = text,
            onValueChange = { text = it.take(SpeakSettings.MAX_WARNING) },
            placeholder = stringResource(R.string.speak_warning_standard),
            note = stringResource(R.string.speak_warning_kept),
            count = stringResource(R.string.speak_warning_count, text.length, SpeakSettings.MAX_WARNING),
        )
        if (ui.ownWarning) {
            TextLink(stringResource(R.string.speak_warning_use_standard), { a.onStandardWarning(); onClose() })
        }
    }
}
