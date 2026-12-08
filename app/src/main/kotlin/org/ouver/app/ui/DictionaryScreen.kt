package org.ouver.app.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import org.ouver.app.R
import org.ouver.app.dictionary.DictEntry
import org.ouver.app.dictionary.DictTry
import org.ouver.app.dictionary.DraftTake
import org.ouver.app.dictionary.LiveUi
import org.ouver.app.dictionary.PendingWord
import org.ouver.app.dictionary.SpeakMode
import org.ouver.app.dictionary.TeachProblem
import org.ouver.app.dictionary.TeachUi
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.TextActionRow
import org.ouver.app.ui.design.AccentTag
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.LoadingArea
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CaptureButton
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.CountBadge
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.Equalizer
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LevelBars
import org.ouver.app.ui.design.LiveTag
import org.ouver.app.ui.design.LocalMotion
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.MotionToken
import org.ouver.app.ui.design.LabelText
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverMenu
import org.ouver.app.ui.design.OuverSegmented
import org.ouver.app.ui.design.OuverTextField
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.SegmentOption
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.dictionary.TakePlayer
import org.ouver.app.dictionary.WordTeacher
import org.ouver.app.ui.design.TakeDots
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.ui.design.TruncatedText
import org.ouver.core.dictionary.DictionaryRules
import org.ouver.core.dictionary.WordQuality
import org.ouver.core.predict.SpeakLanguage
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class DictionaryState(
    val entries: List<DictEntry>,
    val loaded: Boolean,
    val qualities: Map<Long, WordQuality>,
    val teach: TeachUi,
    val live: LiveUi,
    val mode: SpeakMode,
    val withCaptions: Boolean,
    /** The Test page is open. */
    val testOpen: Boolean,
    /** The key of the take or word playing now: [TakePlayer.takeKey] or [TakePlayer.wordKey]. */
    val playing: Any?,
    /** The wearer's voice is recorded, so the dictionary hears only them. */
    val onlyWearer: Boolean,
    /** Captions run, so the dictionary hears sentences now. */
    val listening: Boolean,
    /** A short message, such as a word that could not be deleted. */
    val notice: String? = null,
)

/** Teaching and correcting a word; recording goes through the activity, which asks for the microphone. */
class TeachActions(
    val onClose: () -> Unit,
    val onText: (String) -> Unit,
    val onLanguage: (SpeakLanguage) -> Unit,
    /** Records a new take, or again the take at the given place. */
    val onRecord: (Int?) -> Unit,
    val onStop: () -> Unit,
    val onRecordAll: () -> Unit,
    val onStartAgain: () -> Unit,
    val onRemove: (Int) -> Unit,
    val onSave: () -> Unit,
)

class DictionaryActions(
    val onTeach: () -> Unit,
    val onOpen: (DictEntry) -> Unit,
    val onTest: () -> Unit,
    val onCloseTest: () -> Unit,
    /** Starts or pauses captions, which the dictionary listens through. */
    val onListen: () -> Unit,
    val onPlayEntry: (DictEntry) -> Unit,
    val onPlayTake: (DraftTake) -> Unit,
    val onDelete: (Long) -> Unit,
    val onMode: (SpeakMode) -> Unit,
    val onWithCaptions: (Boolean) -> Unit,
    val onSpeakNow: () -> Unit,
    val onCancelWord: () -> Unit,
    val teach: TeachActions,
)

private enum class DictPage { LIST, WORD, TEST }

/**
 * The sound dictionary (approved mockups: round1 phones.html frames "Dictionary", "Teach" and "Test";
 * m08 phones.html frames 1 to 6 and m08 tablets.html). Portrait sizes show one page at a time; in
 * landscape the list stays on the left and the chosen word, Teach or Test opens on the right.
 */
@Composable
fun DictionaryScreen(s: DictionaryState, a: DictionaryActions) {
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val page = when {
        s.teach.open -> DictPage.WORD
        s.testOpen -> DictPage.TEST
        else -> DictPage.LIST
    }
    val motion = LocalMotion.current
    val size = LocalSizeClass.current
    if (!size.isLandscape) {
        val tablet = size.isTablet
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            AnimatedContent(
                targetState = page,
                transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Short)) },
                label = "dictionary",
                modifier = Modifier
                    .then(if (tablet) Modifier.widthIn(max = Size.ContentMax) else Modifier)
                    .fillMaxHeight()
                    .padding(horizontal = if (tablet) Space.S6 else Space.S4),
            ) { p ->
                when (p) {
                    DictPage.LIST -> Column(Modifier.fillMaxSize()) {
                        ListHeader(s, a, wide = false)
                        Column(
                            Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance),
                            verticalArrangement = Arrangement.spacedBy(Space.S3),
                        ) { ListBody(s, a, query, { query = it }, withTestCard = true) }
                    }
                    DictPage.WORD -> Column(Modifier.fillMaxSize()) {
                        WordHeader(s, a) { deleting = it }
                        Column(
                            Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance),
                            verticalArrangement = Arrangement.spacedBy(Space.S3),
                        ) { WordBody(s, a) }
                    }
                    DictPage.TEST -> Column(Modifier.fillMaxSize()) {
                        BackHeader(stringResource(R.string.dictionary_test_title), stringResource(R.string.nav_back), a.onCloseTest)
                        Column(
                            Modifier.weight(1f).fadingScroll().padding(bottom = Space.NavClearance),
                            verticalArrangement = Arrangement.spacedBy(Space.S3),
                        ) { TestBody(s, a) }
                    }
                }
            }
        }
    } else {
        // Landscape (m08 tablets.html): the list on the left, the open page on the right.
        Column(Modifier.fillMaxSize()) {
            ListHeader(s, a, wide = true)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (size.isTablet) Space.S5 else Space.S3)) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().fadingScroll().padding(bottom = Space.S3),
                    verticalArrangement = Arrangement.spacedBy(Space.S3),
                ) { ListBody(s, a, query, { query = it }, withTestCard = false) }
                AnimatedContent(
                    targetState = page,
                    transitionSpec = { fadeIn(motion.tween(MotionToken.Medium)) togetherWith fadeOut(motion.tween(MotionToken.Short)) },
                    label = "pane",
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                ) { p ->
                    Column(
                        Modifier.fillMaxSize().fadingScroll().padding(bottom = Space.S3),
                        verticalArrangement = Arrangement.spacedBy(Space.S3),
                    ) {
                        when (p) {
                            DictPage.WORD -> OuverCard(Modifier.fillMaxWidth()) {
                                PaneHeader(s, a) { deleting = it }
                                Gap(Space.S3)
                                Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) { WordBody(s, a) }
                            }
                            DictPage.TEST -> {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CardTitle(stringResource(R.string.dictionary_test_title), Modifier.weight(1f))
                                    OuverIconButton(OuverIcons.Close, stringResource(R.string.dictionary_close), a.onCloseTest)
                                }
                                TestBody(s, a)
                            }
                            DictPage.LIST -> if (s.entries.isNotEmpty()) EmptyPane()
                        }
                    }
                }
            }
        }
    }
    deleting?.let { id ->
        val entry = s.entries.firstOrNull { it.id == id }
        if (entry == null) deleting = null else DeleteDialog(entry, onKeep = { deleting = null }, onDelete = { deleting = null; a.onDelete(id) })
    }
}

// ---------- List (round1 "Dictionary"; m08 tablets "Dictionary, correct a word") ----------

@Composable
private fun ListHeader(s: DictionaryState, a: DictionaryActions, wide: Boolean) {
    TextActionRow(
        Modifier.fillMaxWidth().padding(top = Space.S3, bottom = Space.S3),
        actions = {
            if (wide && s.entries.isNotEmpty()) {
                OuverButton(stringResource(R.string.dictionary_test_short), a.onTest, kind = ButtonKind.GHOST, icon = OuverIcons.Mic)
            }
            OuverButton(stringResource(if (wide) R.string.dictionary_teach_title else R.string.dictionary_teach), a.onTeach, icon = OuverIcons.Plus)
        },
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            PageTitle(stringResource(R.string.dictionary_title))
            if (wide && s.entries.isNotEmpty()) {
                NoWrapText(pluralStringResource(R.plurals.dictionary_word_count, s.entries.size, s.entries.size), OuverType.LabelSmall, color = OuverColor.Text2)
            }
        }
    }
}

@Composable
private fun ColumnScope.ListBody(s: DictionaryState, a: DictionaryActions, query: String, onQuery: (String) -> Unit, withTestCard: Boolean) {
    // In landscape the open page on the right shows the notice instead.
    if (withTestCard || !(s.teach.open || s.testOpen)) s.notice?.let { Banner(it, BannerKind.INFO) }
    // M13a-4: while the words load, the ring instead of "Search 0 words" and "No word matches".
    if (!s.loaded) {
        LoadingArea(Modifier.fillMaxWidth().padding(top = Space.S8))
        return
    }
    if (s.entries.isEmpty()) {
        EmptyList(a)
        return
    }
    OuverTextField(
        query, onQuery,
        pluralStringResource(R.plurals.dictionary_search_count, s.entries.size, s.entries.size),
        Modifier.fillMaxWidth(), icon = OuverIcons.Search,
    )
    if (withTestCard) TestCard(a)
    val shown = remember(s.entries, query) {
        val q = query.trim()
        if (q.isEmpty()) s.entries else s.entries.filter { it.text.contains(q, ignoreCase = true) }
    }
    if (shown.isEmpty()) {
        SubText(stringResource(R.string.dictionary_no_results), Modifier.padding(horizontal = Space.S1))
        return
    }
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
        shown.forEach { e ->
            EntryRow(e, s.qualities[e.id], selected = s.teach.editing == e.id, playing = s.playing == TakePlayer.wordKey(e.id), onOpen = { a.onOpen(e) }, onPlay = { a.onPlayEntry(e) })
        }
    }
}

@Composable
private fun EmptyList(a: DictionaryActions) {
    Column(Modifier.fillMaxWidth().padding(top = Space.S8), horizontalAlignment = Alignment.CenterHorizontally) {
        DeviceIcon(OuverIcons.Dictionary)
        Gap(Space.S4)
        CardTitle(stringResource(R.string.dictionary_empty_title))
        Gap(Space.S2)
        SubText(stringResource(R.string.dictionary_empty_text), Modifier.widthIn(max = Size.DialogWidth), textAlign = TextAlign.Center)
        Gap(Space.S5)
        OuverButton(stringResource(R.string.dictionary_teach_title), a.onTeach, icon = OuverIcons.Plus)
    }
}

@Composable
private fun EmptyPane() {
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(OuverIcons.Dictionary, dim = true)
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.dictionary_pane_title))
                SubText(stringResource(R.string.dictionary_pane_text))
            }
        }
    }
}

@Composable
private fun TestCard(a: DictionaryActions) {
    OuverCard(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.L)).clickable(role = Role.Button, onClick = a.onTest), padding = Space.S3) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(OuverIcons.Mic)
            Column(Modifier.weight(1f)) {
                NoWrapText(stringResource(R.string.dictionary_test_title), OuverType.Label)
                SubText(stringResource(R.string.dictionary_test_text))
            }
            OuverIcon(OuverIcons.Chevron, OuverColor.Text3)
        }
    }
}

@Composable
private fun EntryRow(e: DictEntry, quality: WordQuality?, selected: Boolean, playing: Boolean, onOpen: () -> Unit, onPlay: () -> Unit) {
    val shape = RoundedCornerShape(Radius.M)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Size.ListRow)
            .clip(shape)
            .then(if (selected) Modifier.background(OuverColor.Teal.copy(alpha = OuverTint.Ring)) else Modifier)
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(start = Space.S3, end = Space.S1, top = Space.S1, bottom = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        Column(Modifier.weight(1f)) {
            TruncatedText(e.text, OuverType.Label, maxLines = 1)
            val takes = pluralStringResource(R.plurals.dictionary_takes, e.takes.size, e.takes.size)
            if (quality?.oftenUnsure == true) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    ToneDot(OuverColor.Amber)
                    LabelText(stringResource(R.string.dictionary_entry_state, stringResource(R.string.dictionary_often_unsure), takes), OuverType.LabelSmall, color = OuverColor.Amber)
                }
            } else {
                LabelText(stringResource(R.string.dictionary_entry_state, stringResource(e.language.label()), takes), OuverType.LabelSmall, color = OuverColor.Text2)
            }
        }
        OuverIconButton(if (playing) OuverIcons.Stop else OuverIcons.Play, stringResource(R.string.dictionary_play, e.text), onPlay, soft = true)
    }
}

// ---------- Teach and the word page (round1 "Teach"; m08 frames 1 and 3) ----------

@Composable
private fun WordHeader(s: DictionaryState, a: DictionaryActions, onDelete: (Long) -> Unit) {
    val id = s.teach.editing
    val title = if (id == null) stringResource(R.string.dictionary_teach_title) else s.entries.firstOrNull { it.id == id }?.text ?: s.teach.text
    BackHeader(title, stringResource(R.string.nav_back), a.teach.onClose, trailing = id?.let {
        { OuverIconButton(OuverIcons.Trash, stringResource(R.string.dictionary_delete_word), { onDelete(it) }, tint = OuverColor.Danger, enabled = !s.teach.saving) }
    })
}

/** The right pane's title row in landscape: the word's name, Delete, and a way to close the pane. */
@Composable
private fun PaneHeader(s: DictionaryState, a: DictionaryActions, onDelete: (Long) -> Unit) {
    val id = s.teach.editing
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        val title = if (id == null) stringResource(R.string.dictionary_teach_title) else s.entries.firstOrNull { it.id == id }?.text ?: s.teach.text
        TruncatedText(title, OuverType.CardTitle, maxLines = 1, modifier = Modifier.weight(1f))
        if (id != null) {
            OuverButton(stringResource(R.string.dictionary_delete), { onDelete(id) }, kind = ButtonKind.LINE_DANGER, icon = OuverIcons.Trash, enabled = !s.teach.saving)
        }
        OuverIconButton(OuverIcons.Close, stringResource(R.string.dictionary_close), a.teach.onClose)
    }
}

@Composable
private fun ColumnScope.WordBody(s: DictionaryState, a: DictionaryActions) {
    val t = s.teach
    val editing = t.editing != null
    s.notice?.let { Banner(it, BannerKind.INFO) }
    NoWrapText(stringResource(R.string.dictionary_word), OuverType.LabelSmall, color = OuverColor.Text2)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        OuverTextField(t.text, a.teach.onText, stringResource(R.string.dictionary_word_hint), Modifier.weight(1f))
        LanguageChip(t.language, enabled = !t.saving, onPick = a.teach.onLanguage)
    }
    t.problem?.let { Banner(stringResource(it.message()), BannerKind.ERROR) }
    val quality = t.editing?.let { s.qualities[it] }
    if (editing && quality?.oftenUnsure == true) {
        NoteCard(
            OuverIcons.Alert, stringResource(R.string.dictionary_unsure_title),
            t.oddTake?.let { stringResource(R.string.dictionary_unsure_odd, it + 1) } ?: stringResource(R.string.dictionary_unsure_close),
        )
    }
    if (!editing) RecordCard(t, a.teach)
    if (t.shortWarning) NoteCard(OuverIcons.Info, stringResource(R.string.dictionary_short_title), stringResource(R.string.dictionary_short_text))
    if (editing) NoWrapText(stringResource(R.string.dictionary_takes), OuverType.LabelSmall, color = OuverColor.Text2)
    if (t.takes.isNotEmpty() || editing) TakesCard(s, a)
    if (editing) SubText(stringResource(R.string.dictionary_takes_note), Modifier.padding(horizontal = Space.S1))
    ActionRow(listOf(false, true)) { save, m ->
        when {
            save -> OuverButton(stringResource(if (editing) R.string.dictionary_save else R.string.dictionary_save_word), a.teach.onSave, m, icon = OuverIcons.Check, enabled = t.canSave)
            editing -> OuverButton(stringResource(R.string.dictionary_record_all), a.teach.onRecordAll, m, kind = ButtonKind.GHOST, icon = OuverIcons.Refresh, enabled = !t.recording && !t.saving)
            else -> OuverButton(stringResource(R.string.dictionary_start_again), a.teach.onStartAgain, m, kind = ButtonKind.GHOST, icon = OuverIcons.Refresh, enabled = t.takes.isNotEmpty() && !t.saving)
        }
    }
}

@Composable
private fun LanguageChip(language: SpeakLanguage, enabled: Boolean, onPick: (SpeakLanguage) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OuverChip(stringResource(language.label()), icon = OuverIcons.Globe, onClick = if (enabled) ({ open = true }) else null)
        val names = SpeakLanguage.entries.map { stringResource(it.label()) }
        OuverMenu(open, { open = false }, names, SpeakLanguage.entries.indexOf(language)) {
            open = false
            onPick(SpeakLanguage.entries[it])
        }
    }
}

/** The big record button with the take dots: one take at a time, 3 to 5 in all. */
@Composable
private fun RecordCard(t: TeachUi, a: TeachActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            val now = (t.recordingAt ?: t.takes.size) + 1
            val shown = now.coerceAtMost(DictionaryRules.MAX_TAKES)
            TakeDots(done = t.takes.size, now = if (t.recording || t.canAddTake) now else null, total = DictionaryRules.MAX_TAKES)
            Gap(Space.S2)
            TitleText(stringResource(R.string.dictionary_take_of, shown, DictionaryRules.MAX_TAKES), OuverType.StateTitle)
            SubText(stringResource(R.string.dictionary_take_hint), Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            Gap(Space.S4)
            CaptureButton(
                recording = t.recording,
                label = stringResource(if (t.recording) R.string.dictionary_stop else R.string.dictionary_record),
                onClick = { if (t.recording) a.onStop() else a.onRecord(null) },
                enabled = t.recording || (t.canAddTake && !t.saving),
            )
            Gap(Space.S3)
            if (t.recording) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    LiveTag(stringResource(R.string.dictionary_recording), OuverColor.Amber)
                    NoWrapText(stringResource(R.string.dictionary_tap_to_stop), OuverType.Label, color = OuverColor.Amber)
                }
                Gap(Space.S3)
                LevelBars(t.levels, TakeLevelCount, Modifier.fillMaxWidth())
            } else {
                NoWrapText(stringResource(R.string.dictionary_tap_to_record), OuverType.Label, color = OuverColor.Amber)
            }
        }
    }
}

@Composable
private fun TakesCard(s: DictionaryState, a: DictionaryActions) {
    val t = s.teach
    val editing = t.editing != null
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
        t.takes.forEachIndexed { i, take -> TakeRow(i, take, s, a) }
        // On the word page a new take records in its own row; Teach records with the big button.
        if (editing && t.recordingAt == t.takes.size) RecordingRow(t.recordingAt, t, a.teach)
        if (editing && t.canAddTake && !t.saving) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = Size.ListRow).clip(RoundedCornerShape(Radius.M))
                    .clickable(role = Role.Button) { a.teach.onRecord(null) }
                    .padding(horizontal = Space.S3, vertical = Space.S1),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Space.S3),
            ) {
                TakeMark(OuverIcons.Plus, OuverColor.Text3, OuverColor.SoftFill)
                Column(Modifier.weight(1f)) {
                    LabelText(stringResource(R.string.dictionary_add_take), OuverType.Label, color = OuverColor.Text2)
                    LabelText(stringResource(R.string.dictionary_add_take_text), OuverType.LabelSmall, color = OuverColor.Text3)
                }
            }
        }
    }
}

@Composable
private fun TakeRow(i: Int, take: DraftTake, s: DictionaryState, a: DictionaryActions) {
    val t = s.teach
    if (t.recordingAt == i) {
        RecordingRow(i, t, a.teach)
        return
    }
    val odd = t.oddTake == i
    val warn = odd || take.shortForVoice
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow).padding(start = Space.S3, end = Space.S1, top = Space.S1, bottom = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        if (warn) TakeMark(OuverIcons.Alert, OuverColor.Amber, OuverColor.Amber.copy(alpha = OuverTint.AmberFill))
        else TakeMark(OuverIcons.Check, OuverColor.Teal, OuverColor.Teal.copy(alpha = OuverTint.Ring))
        Column(Modifier.weight(1f)) {
            LabelText(stringResource(R.string.dictionary_take, i + 1), OuverType.Label, color = if (warn) OuverColor.Amber else OuverColor.Text1)
            val seconds = seconds(take.durationMs)
            val info = when {
                odd -> stringResource(R.string.dictionary_take_differs, seconds)
                take.shortForVoice -> stringResource(R.string.dictionary_take_short, seconds)
                else -> stringResource(R.string.dictionary_seconds, seconds)
            }
            NoWrapText(info, OuverType.LabelSmall, color = if (warn) OuverColor.Amber else OuverColor.Text2)
        }
        val busy = t.recording || t.saving
        OuverIconButton(
            if (s.playing == TakePlayer.takeKey(take.key)) OuverIcons.Stop else OuverIcons.Play,
            stringResource(R.string.dictionary_play_take, i + 1), { a.onPlayTake(take) }, soft = true, enabled = !t.recording,
        )
        if (t.editing != null) {
            OuverIconButton(OuverIcons.Refresh, stringResource(R.string.dictionary_record_take_again, i + 1), { a.teach.onRecord(i) }, enabled = !busy)
        }
        if (t.canRemoveTake && !t.saving) {
            OuverIconButton(OuverIcons.Close, stringResource(R.string.dictionary_remove_take, i + 1), { a.teach.onRemove(i) })
        }
    }
}

/** A take being recorded in its row: its loudness, and Stop. */
@Composable
private fun RecordingRow(i: Int, t: TeachUi, a: TeachActions) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow).padding(start = Space.S3, end = Space.S1, top = Space.S1, bottom = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        TakeMark(OuverIcons.Mic, OuverColor.Coral, OuverColor.Coral.copy(alpha = OuverTint.Tag))
        Column(Modifier.weight(1f)) {
            LabelText(stringResource(R.string.dictionary_take, i + 1), OuverType.Label, color = OuverColor.Amber)
            LevelBars(t.levels, TakeLevelCount, Modifier.fillMaxWidth())
        }
        OuverIconButton(OuverIcons.Stop, stringResource(R.string.dictionary_stop), a.onStop, tint = OuverColor.Coral)
    }
}

@Composable
private fun TakeMark(icon: ImageVector, tint: androidx.compose.ui.graphics.Color, fill: androidx.compose.ui.graphics.Color) {
    Box(Modifier.size(Size.Avatar).background(fill, RoundedCornerShape(Radius.S)), contentAlignment = Alignment.Center) {
        OuverIcon(icon, tint, size = Size.IconSmall)
    }
}

/** An amber note in a page: "Often unsure" and "Too short to know it's you". */
@Composable
private fun NoteCard(icon: ImageVector, title: String, text: String) {
    OuverCard(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, padding = Space.S3, accent = OuverColor.Amber) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            DeviceIcon(icon, accent = OuverColor.Amber)
            Column(Modifier.weight(1f)) {
                NoWrapText(title, OuverType.Label)
                SubText(text)
            }
        }
    }
}

@Composable
private fun DeleteDialog(e: DictEntry, onKeep: () -> Unit, onDelete: () -> Unit) {
    OuverDialog(onKeep, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { delete, m ->
            if (delete) OuverButton(stringResource(R.string.dictionary_delete), onDelete, m, kind = ButtonKind.DANGER)
            else OuverButton(stringResource(R.string.dictionary_cancel), onKeep, m, kind = ButtonKind.GHOST)
        }
    }) {
        DeviceIcon(OuverIcons.Trash, accent = OuverColor.Danger)
        Gap(Space.S4)
        CardTitle(stringResource(R.string.dictionary_delete_title, e.text))
        Gap(Space.S2)
        SubText(pluralStringResource(R.plurals.dictionary_delete_text, e.takes.size, e.takes.size))
    }
}

// ---------- Test (round1 "Test"; m08 frame 6) ----------

@Composable
private fun ColumnScope.TestBody(s: DictionaryState, a: DictionaryActions) {
    s.notice?.let { Banner(it, BannerKind.INFO) }
    ListenStrip(s, a)
    s.live.pending?.let { p ->
        MatchCard(p, stringResource(R.string.dictionary_matched), OuverIcons.Check, a.onCancelWord, a.onSpeakNow)
    }
    NoWrapText(stringResource(R.string.dictionary_last_tries), OuverType.LabelSmall, color = OuverColor.Text2, modifier = Modifier.padding(horizontal = Space.S1))
    if (s.live.tries.isEmpty()) {
        SubText(stringResource(R.string.dictionary_no_tries), Modifier.padding(horizontal = Space.S1))
    } else {
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
            s.live.tries.forEach { TryRow(it) }
        }
    }
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.dictionary_speak_the_word))
        Gap(Space.S3)
        OuverSegmented(
            listOf(SegmentOption(stringResource(R.string.dictionary_after_pause)), SegmentOption(stringResource(R.string.dictionary_confirm_first))),
            selected = if (s.mode == SpeakMode.CONFIRM) 1 else 0,
            onSelect = { a.onMode(if (it == 1) SpeakMode.CONFIRM else SpeakMode.AFTER_PAUSE) },
        )
        Gap(Space.S3)
        val label = stringResource(R.string.dictionary_with_captions)
        // M13a-4: the switch drops under the label only where the label alone does not fit beside it.
        TextActionRow(Modifier.fillMaxWidth(), pinned = { OuverToggle(s.withCaptions, a.onWithCaptions, label) }) {
            Column {
                TitleText(label, OuverType.Label)
                SubText(stringResource(R.string.dictionary_with_captions_text))
            }
        }
    }
}

@Composable
private fun ListenStrip(s: DictionaryState, a: DictionaryActions) {
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S2) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            OuverIconButton(
                if (s.listening) OuverIcons.Pause else OuverIcons.Play,
                stringResource(if (s.listening) R.string.dictionary_pause else R.string.dictionary_listen),
                a.onListen, soft = true, tint = OuverColor.Teal,
            )
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                    NoWrapText(stringResource(if (s.listening) R.string.dictionary_listening else R.string.dictionary_paused), OuverType.Label)
                    Equalizer(active = s.listening)
                }
                val sub = when {
                    !s.listening -> R.string.dictionary_paused_text
                    s.onlyWearer -> R.string.dictionary_listening_you
                    else -> R.string.dictionary_listening_all
                }
                NoWrapText(stringResource(sub), OuverType.LabelSmall, color = OuverColor.Text2)
            }
        }
    }
}

@Composable
private fun TryRow(t: DictTry) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow).padding(horizontal = Space.S3, vertical = Space.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        val time = clock(t.atMs)
        when (t) {
            is DictTry.Matched -> {
                TakeMark(OuverIcons.Check, OuverColor.Teal, OuverColor.Teal.copy(alpha = OuverTint.Ring))
                Column(Modifier.weight(1f)) {
                    TruncatedText(t.text, OuverType.Label, maxLines = 1)
                    NoWrapText(stringResource(R.string.dictionary_try_sure, time, t.percent), OuverType.LabelSmall, color = OuverColor.Text2)
                }
            }
            is DictTry.Unsure -> {
                TakeMark(OuverIcons.Question, OuverColor.Text3, OuverColor.SoftFill)
                Column(Modifier.weight(1f)) {
                    NoWrapText(stringResource(R.string.dictionary_try_unsure), OuverType.Label)
                    NoWrapText(stringResource(R.string.dictionary_try_unsure_tip, time), OuverType.LabelSmall, color = OuverColor.Text2)
                }
            }
        }
    }
}

// ---------- The matched word (m08 frames 4 and 5; round1 "Test") ----------

/**
 * A matched word waiting to be spoken: it counts down ("After a pause") or asks first ("Confirm
 * first"). Cancel or Not now keeps it silent. Shared by the Test page and the captions screen.
 */
@Composable
fun MatchCard(p: PendingWord, tag: String, tagIcon: ImageVector, onCancel: () -> Unit, onSpeak: () -> Unit, modifier: Modifier = Modifier) {
    OuverCard(modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }, accent = OuverColor.Amber) {
        AccentTag(tag, tagIcon)
        Gap(Space.S2)
        TruncatedText(p.text, OuverType.PageTitle, maxLines = 2)
        Gap(Space.S2)
        if (p.confirm) {
            SubText(stringResource(R.string.dictionary_speak_it))
        } else {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                CountBadge(p.secondsLeft)
                SubText(pluralStringResource(R.plurals.dictionary_speaking_in, p.secondsLeft, p.secondsLeft))
            }
        }
        ActionRow(listOf(false, true)) { speak, m ->
            if (speak) {
                OuverButton(stringResource(if (p.confirm) R.string.dictionary_speak else R.string.dictionary_speak_now), onSpeak, m, kind = ButtonKind.AMBER, icon = OuverIcons.Speak)
            } else {
                OuverButton(stringResource(if (p.confirm) R.string.dictionary_not_now else R.string.dictionary_cancel), onCancel, m, kind = ButtonKind.GHOST)
            }
        }
    }
}

// ---------- Helpers ----------

private fun TeachProblem.message(): Int = when (this) {
    TeachProblem.TOO_SHORT -> R.string.dictionary_problem_too_short
    TeachProblem.TOO_LONG -> R.string.dictionary_problem_too_long
    TeachProblem.SILENT -> R.string.dictionary_problem_silent
    TeachProblem.MIC -> R.string.dictionary_problem_mic
    TeachProblem.DUPLICATE -> R.string.dictionary_problem_duplicate
    TeachProblem.SAVE_FAILED -> R.string.dictionary_problem_save
    TeachProblem.GONE -> R.string.dictionary_problem_gone
}

private const val TakeLevelCount = WordTeacher.LEVEL_BARS

/** "1.2" for a take of 1.2 seconds, in the user's number format. */
private fun seconds(ms: Long): String = String.format(Locale.getDefault(), "%.1f", ms / 1000f)

private fun clock(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))
