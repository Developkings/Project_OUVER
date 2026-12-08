package org.ouver.app.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import org.ouver.app.R
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.edgeFade
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.DeviceIcon
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.LabelText
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverTextField
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TruncatedText
import org.ouver.core.history.Conversation
import org.ouver.core.history.HistoryRules
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/** What the History screen shows. [conversations] come oldest first, as [HistoryRules.conversations] makes them. */
class HistoryState(
    val conversations: List<Conversation>,
    val query: String,
    /** True once the first answer from the store arrived, so the empty state does not flash on open. */
    val loaded: Boolean,
)

class HistoryActions(
    val onBack: () -> Unit,
    val onQuery: (String) -> Unit,
    val onClear: () -> Unit,
)

/**
 * Caption history (approved mockups: round1 phones.html and tablets.html, screen "8. History with
 * confirm"). One column on phones and in tablet portrait; conversations beside the chosen one in
 * tablet landscape. Clearing always asks first.
 */
@Composable
fun HistoryScreen(s: HistoryState, a: HistoryActions) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val askClear = { confirm = true }
    when (LocalSizeClass.current) {
        SizeClass.TABLET_LANDSCAPE -> TwoPanes(s, a, askClear)
        SizeClass.PHONE_PORTRAIT -> OneColumn(s, a, askClear, Modifier.padding(horizontal = Space.S4))
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            OneColumn(s, a, askClear, Modifier.widthIn(max = Size.ContentMax).padding(horizontal = Space.S6))
        }
    }
    if (confirm) ClearDialog(s.conversations, onCancel = { confirm = false }, onClear = { confirm = false; a.onClear() })
}

// ---------- Layouts ----------

@Composable
private fun OneColumn(s: HistoryState, a: HistoryActions, askClear: () -> Unit, modifier: Modifier) {
    Column(modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Header(a) }
            if (s.conversations.isNotEmpty()) {
                OuverIconButton(OuverIcons.Trash, stringResource(R.string.history_clear), askClear, tint = OuverColor.Danger)
            }
        }
        Search(s, a, Modifier.fillMaxWidth())
        Gap(Space.S3)
        if (s.conversations.isEmpty()) {
            Empty(s, Modifier.weight(1f).fillMaxWidth())
        } else {
            val newestFirst = remember(s.conversations) { s.conversations.asReversed() }
            val list = rememberLazyListState()
            LazyColumn(
                Modifier.weight(1f).fillMaxWidth().edgeFade(list),
                state = list,
                verticalArrangement = Arrangement.spacedBy(Space.S3),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Space.NavClearance),
            ) {
                items(newestFirst, key = { it.lines.first().id }) { c ->
                    Column {
                        DayHeader(c)
                        Gap(Space.S2)
                        OuverCard(Modifier.fillMaxWidth()) { Lines(c) }
                    }
                }
            }
        }
    }
}

/** Tablet landscape: conversations by day on the left, the chosen one on the right. */
@Composable
private fun TwoPanes(s: HistoryState, a: HistoryActions, askClear: () -> Unit) {
    val newestFirst = remember(s.conversations) { s.conversations.asReversed() }
    var chosenId by rememberSaveable { mutableStateOf<Long?>(null) }
    val chosen = newestFirst.firstOrNull { it.lines.first().id == chosenId } ?: newestFirst.firstOrNull()
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
            Box(Modifier.weight(1f)) { Header(a) }
            Search(s, a, Modifier.widthIn(max = Size.SideColumn))
            if (s.conversations.isNotEmpty()) {
                OuverButton(stringResource(R.string.history_clear), askClear, kind = ButtonKind.LINE_DANGER, icon = OuverIcons.Trash)
            }
        }
        Gap(Space.S4)
        if (chosen == null) {
            Empty(s, Modifier.weight(1f).fillMaxWidth())
            return@Column
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
            val days = rememberLazyListState()
            LazyColumn(Modifier.weight(LIST_SHARE).fillMaxHeight().edgeFade(days), state = days, verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                items(newestFirst, key = { it.lines.first().id }) { c ->
                    ConversationCard(c, selected = c === chosen) { chosenId = c.lines.first().id }
                }
            }
            OuverCard(Modifier.weight(1f).fillMaxHeight()) {
                DayHeader(chosen)
                Gap(Space.S3)
                val lines = rememberLazyListState()
                LazyColumn(Modifier.edgeFade(lines), state = lines, verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    items(chosen.lines, key = { it.id }) { line -> Line(line.timeMs, line.text) }
                }
            }
        }
    }
}

// ---------- Blocks ----------

@Composable
private fun Header(a: HistoryActions) =
    org.ouver.app.ui.design.BackHeader(stringResource(R.string.history_title), stringResource(R.string.nav_back), a.onBack)

@Composable
private fun Search(s: HistoryState, a: HistoryActions, modifier: Modifier) =
    OuverTextField(s.query, { a.onQuery(it.take(HistoryRules.MAX_QUERY)) }, stringResource(R.string.history_search), modifier, icon = OuverIcons.Search, clearLabel = stringResource(R.string.history_search_clear))

@Composable
private fun Empty(s: HistoryState, modifier: Modifier) {
    if (!s.loaded) return
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        DeviceIcon(if (s.query.isBlank()) OuverIcons.History else OuverIcons.Search, dim = true)
        Gap(Space.S4)
        CardTitle(stringResource(if (s.query.isBlank()) R.string.history_empty_title else R.string.history_no_match_title))
        Gap(Space.S2)
        SubText(
            stringResource(if (s.query.isBlank()) R.string.history_empty_text else R.string.history_no_match_text),
            Modifier.widthIn(max = Size.ContentMax).fillMaxWidth(),
            textAlign = TextAlign.Center,
        )
    }
}

/** "Today", "Yesterday" or the date, then the time span of the conversation. */
@Composable
private fun DayHeader(c: Conversation) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        NoWrapText(dayLabel(c.startMs), OuverType.Label)
        LabelText(stringResource(R.string.history_span, time(c.startMs), time(c.endMs)), OuverType.LabelSmall, color = OuverColor.Text3)
    }
}

@Composable
private fun Lines(c: Conversation) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.S3)) {
        c.lines.forEach { Line(it.timeMs, it.text) }
    }
}

@Composable
private fun Line(timeMs: Long, text: String) {
    Column {
        NoWrapText(time(timeMs), OuverType.Who, color = OuverColor.VoiceNeutral)
        androidx.compose.material3.Text(text, style = if (LocalSizeClass.current.isTablet) OuverType.SaidWide else OuverType.Said, color = OuverColor.Text1)
    }
}

/** A conversation in the tablet list: when, how long, and its first words. */
@Composable
private fun ConversationCard(c: Conversation, selected: Boolean, onClick: () -> Unit) {
    val minutes = ((c.endMs - c.startMs) / MINUTE_MS).toInt().coerceAtLeast(1)
    OuverCard(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.L))
            .clickable(role = Role.Button, onClick = onClick)
            .then(if (selected) Modifier.border(Size.StrokeBold, OuverColor.Teal.copy(alpha = OuverTint.SelectedLine), RoundedCornerShape(Radius.L)) else Modifier),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalAlignment = Alignment.CenterVertically) {
            NoWrapText(dayLabel(c.startMs), OuverType.Label, color = if (selected) OuverColor.Teal else OuverColor.Text1)
            NoWrapText(time(c.startMs), OuverType.LabelSmall, color = OuverColor.Text3)
            NoWrapText(pluralStringResource(R.plurals.history_minutes, minutes, minutes), OuverType.LabelSmall, color = OuverColor.Text3)
        }
        Gap(Space.S1)
        TruncatedText(c.lines.first().text, OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
    }
}

/** The confirm before deleting: says how much goes, and that it cannot be undone. */
@Composable
private fun ClearDialog(conversations: List<Conversation>, onCancel: () -> Unit, onClear: () -> Unit) {
    val days = remember(conversations) { conversations.map { day(it.startMs) }.distinct().size }
    OuverDialog(onCancel, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { clear, m ->
            if (clear) OuverButton(stringResource(R.string.history_clear_confirm), onClear, m, kind = ButtonKind.DANGER)
            else OuverButton(stringResource(R.string.history_clear_cancel), onCancel, m, kind = ButtonKind.GHOST)
        }
    }) {
        DeviceIcon(OuverIcons.Trash, accent = OuverColor.Danger)
        Gap(Space.S4)
        CardTitle(stringResource(R.string.history_clear_title))
        Gap(Space.S2)
        SubText(
            stringResource(
                R.string.history_clear_text,
                pluralStringResource(R.plurals.history_conversations, conversations.size, conversations.size),
                pluralStringResource(R.plurals.history_days, days, days),
            ),
        )
    }
}

// ---------- Dates ----------

private fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

@Composable
private fun dayLabel(ms: Long): String {
    val d = day(ms)
    val today = LocalDate.now()
    return when (d) {
        today -> stringResource(R.string.history_today)
        today.minusDays(1) -> stringResource(R.string.history_yesterday)
        else -> d.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    }
}

private fun time(ms: Long): String =
    Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime().format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

private const val MINUTE_MS = 60_000L
private const val LIST_SHARE = 0.62f
