package org.ouver.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.ScrollState
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.staticCompositionLocalOf
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.sideColumnWidth
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.ouver.app.R
import org.ouver.app.datacopy.DataCopyUi
import androidx.compose.foundation.selection.selectable
import org.ouver.app.settings.AppLanguage
import org.ouver.app.settings.CallMeSettings
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.settings.Creator
import org.ouver.app.settings.DebugEntry
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.LabelText
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.TitleText
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverProgress
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.OuverToggle
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.PageTitle
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.ToneDot
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.ui.design.pressScale
import org.ouver.core.datacopy.SafetyCopies
import org.ouver.core.output.RelaySettings

/**
 * Where Settings is. In portrait the categories are one long list and every other page opens over it;
 * in landscape the categories stay on the left and the chosen one shows on the right (approved round2
 * mockups: phones.html row 1 and "More pages", tablets.html "Settings · Data copy" and "Settings · About").
 */
enum class SettingsPage(val category: Boolean = false) {
    LIST, CAPTIONS(true), APP(true), OUTPUTS(true), RELAY(true), DATA(true), ABOUT(true), PRIVACY, PRIVACY_FULL, ATTRIBUTION, LICENCE,

    /** Caption languages (M12d): opened from the Captions group. */
    LANGUAGES;

    /** The page Back leads to, or null where Back leaves Settings. */
    fun parent(landscape: Boolean): SettingsPage? = when (this) {
        LANGUAGES -> if (landscape) CAPTIONS else LIST
        LICENCE -> ATTRIBUTION
        PRIVACY_FULL -> PRIVACY
        PRIVACY, ATTRIBUTION -> if (landscape) ABOUT else LIST
        DATA -> if (landscape) null else LIST
        else -> null
    }

    /** The category a landscape layout highlights on the left. */
    val group: SettingsPage
        get() = when (this) {
            LIST, LANGUAGES -> CAPTIONS
            PRIVACY, PRIVACY_FULL, ATTRIBUTION, LICENCE -> ABOUT
            else -> this
        }
}

class SettingsState(
    val page: SettingsPage,
    /** The attribution row whose licence the LICENCE page shows. */
    val licence: Int,
    val languages: Int,
    val voices: Int,
    /** The wearer's voice is saved but the speaker model that uses it is not installed (M08 notice). */
    val wearerWithoutModel: Boolean,
    val callMe: CallMeSettings,
    val smartband: Boolean,
    val relay: RelaySettings,
    val copy: DataCopyUi,
    val version: String,
    val debug: DebugEntry?,
    val notice: String?,
    /** The Caption languages page (M12d). */
    val languagesUi: LanguagesUi = LanguagesUi(),
    /** The app language's tag, "" for the phone's language (M12d). */
    val appLanguage: String = "",
    val fullScreen: Boolean = true,
    /** "Vibrate": a buzz for a new caption line while the screen is off (M13a-5). */
    val vibrate: Boolean = false,
    /** Captions hear the Ouver device's microphone (M06). */
    val boardMic: Boolean = false,
)

class SettingsActions(
    val onPage: (SettingsPage) -> Unit,
    val onBack: () -> Unit,
    val onLicence: (Int) -> Unit,
    val onLanguages: () -> Unit,
    val onVoices: () -> Unit,
    val onCallMe: (Boolean) -> Unit,
    val onCallMeEdit: () -> Unit,
    val onHistory: () -> Unit,
    val onDisplay: () -> Unit,
    val onSmartband: (Boolean) -> Unit,
    /** On: captions hear the Ouver device's microphone; off: the phone's. */
    val onMicrophone: (Boolean) -> Unit,
    val onRelay: (Boolean) -> Unit,
    val onRelayApps: () -> Unit,
    val onGuide: () -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onSave: () -> Unit,
    val onLoad: () -> Unit,
    val onRestore: (SafetyCopies.Entry) -> Unit,
    val onCancelReview: () -> Unit,
    val onConfirm: () -> Unit,
    val onDismissMessage: () -> Unit,
    val languages: LanguagesActions = LanguagesActions(),
    val onAppLanguage: (String) -> Unit = {},
    val onFullScreen: (Boolean) -> Unit = {},
    /** Opens the warning message sheet (M13a-5: Speak joined Captions). */
    val onWarning: () -> Unit = {},
    val onVibrate: (Boolean) -> Unit = {},
)

@Composable
fun SettingsScreen(s: SettingsState, a: SettingsActions) {
    val appSheet = rememberSaveable { mutableStateOf(false) }
    val place = remember { ListPlace() }
    CompositionLocalProvider(LocalNotice provides s.notice, LocalAppSheet provides appSheet, LocalListPlace provides place) { SettingsBody(s, a, appSheet, place) }
}

/**
 * Where the portrait list is, so rotating keeps the user's place (M12d fault, fixed in M13a-5): the
 * group at the top of the list opens as its category in landscape, and a category chosen in landscape
 * scrolls the portrait list to its group. The activity handles rotation itself, so this survives it.
 */
private class ListPlace {
    val scroll = ScrollState(0)
    /** Each group label's top inside the list, from its last layout. */
    val tops = mutableStateMapOf<SettingsPage, Float>()
    var top = SettingsPage.CAPTIONS
}

private val LocalListPlace = staticCompositionLocalOf<ListPlace?> { null }

@Composable
private fun SettingsBody(s: SettingsState, a: SettingsActions, appSheet: MutableState<Boolean>, place: ListPlace) {
    val size = LocalSizeClass.current
    if (size.isLandscape) {
        LaunchedEffect(Unit) { if (s.page == SettingsPage.LIST && place.top != SettingsPage.CAPTIONS) a.onPage(place.top) }
    } else {
        // Record the group at the top while the list scrolls, and bring a chosen category's group up.
        LaunchedEffect(Unit) {
            val chosen = s.page.takeIf { it.category && it != SettingsPage.CAPTIONS }
            if (chosen != null) snapshotFlow { place.tops[chosen] }.filterNotNull().first().let { place.scroll.scrollTo(it.toInt()) }
            snapshotFlow { place.scroll.value }.collect { v ->
                place.top = place.tops.entries.filter { it.value <= v + 1f }.maxByOrNull { it.value }?.key ?: SettingsPage.CAPTIONS
            }
        }
    }
    when (size) {
        SizeClass.PHONE_PORTRAIT -> Column(Modifier.fillMaxSize().padding(horizontal = Space.S4)) { PortraitPage(s, a) }
        SizeClass.TABLET_PORTRAIT -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = Size.ContentMax).fillMaxHeight().padding(horizontal = Space.S6)) { PortraitPage(s, a) }
        }
        else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.S5)) {
            Column(Modifier.width(sideColumnWidth()).fillMaxHeight().fadingScroll().padding(bottom = Space.S4), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                Header(null, a)
                Categories(s, a)
                StorageCard(s.copy)
            }
            Column(Modifier.weight(1f).fillMaxHeight()) { LandscapePane(s, a) }
        }
    }
    if (s.copy.review != null) CopyReviewDialog(s.copy, a)
    if (appSheet.value) AppLanguageSheet(s.appLanguage, a) { appSheet.value = false }
}

/** Whether the App language sheet is open; kept across rotation. */
private val LocalAppSheet = staticCompositionLocalOf<MutableState<Boolean>> { mutableStateOf(false) }

/** The page title; sub-pages get a back arrow. */
@Composable
private fun Header(title: Int?, a: SettingsActions) {
    if (title == null) {
        Box(Modifier.fillMaxWidth().heightIn(min = Size.Hit + Space.S4), contentAlignment = Alignment.CenterStart) {
            PageTitle(stringResource(R.string.settings_title))
        }
    } else {
        BackHeader(stringResource(title), stringResource(R.string.nav_back), a.onBack)
    }
}

/** A scrolling page body. Settings never shows the floating nav bar (M13a-2), so it needs no room for it. */
@Composable
private fun ColumnScope.Body(scroll: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    val clearance = Space.S6
    val notice = LocalNotice.current
    Column(
        Modifier.weight(1f).fillMaxWidth().fadingScroll(scroll).padding(bottom = clearance),
        verticalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        // A short message, such as a link no app can open, shows at the top of whichever page is in front.
        if (notice != null) Banner(notice, BannerKind.INFO)
        content()
    }
}

private val LocalNotice = staticCompositionLocalOf<String?> { null }

@Composable
private fun ColumnScope.PortraitPage(s: SettingsState, a: SettingsActions) {
    when (s.page) {
        SettingsPage.DATA -> { Header(R.string.settings_data_copy, a); Body { DataCopyPage(s.copy, a) } }
        SettingsPage.LANGUAGES -> { Header(R.string.languages_title, a); Body { LanguagesPage(s.languagesUi, a.languages) } }
        SettingsPage.PRIVACY -> { Header(R.string.settings_privacy, a); Body { PrivacyPage(a) } }
        SettingsPage.PRIVACY_FULL -> { Header(R.string.privacy_full_title, a); Body { PrivacyFullPage() } }
        SettingsPage.ATTRIBUTION -> { Header(R.string.settings_attribution, a); Body { AttributionPage(a) } }
        SettingsPage.LICENCE -> LicenceHeaderAndPage(s.licence, a)
        // A category chosen in landscape is part of the one list in portrait. Portrait has no nav bar
        // here, so the list has a Back arrow to the screen Settings was opened from (M13a-2).
        else -> {
            Header(R.string.settings_title, a)
            Body(LocalListPlace.current?.scroll ?: rememberScrollState()) {
                CaptionsGroup(s, a)
                GroupLabel(R.string.settings_group_app, SettingsPage.APP)
                GroupCard { AppRows(s, a) }
                OutputsGroup(s, a)
                RelayGroup(s, a)
                GroupLabel(R.string.settings_group_data, SettingsPage.DATA)
                GroupCard { SetRow(OuverIcons.Save, stringResource(R.string.settings_data_copy), lastSaved(s.copy), onClick = { a.onPage(SettingsPage.DATA) }) }
                AboutGroup(a)
                s.debug?.let { DebugGroup(it) }
                Footer(s.version)
            }
        }
    }
}

@Composable
private fun ColumnScope.LandscapePane(s: SettingsState, a: SettingsActions) {
    when (s.page) {
        SettingsPage.PRIVACY -> { Header(R.string.settings_privacy, a); Body { PrivacyPage(a) } }
        SettingsPage.PRIVACY_FULL -> { Header(R.string.privacy_full_title, a); Body { PrivacyFullPage() } }
        SettingsPage.ATTRIBUTION -> { Header(R.string.settings_attribution, a); Body { AttributionPage(a) } }
        SettingsPage.LICENCE -> LicenceHeaderAndPage(s.licence, a)
        SettingsPage.LANGUAGES -> { Header(R.string.languages_title, a); Body { LanguagesPage(s.languagesUi, a.languages) } }
        else -> {
            val group = s.page.group
            PaneTitle(
                when (group) {
                    SettingsPage.APP -> R.string.settings_group_app
                    SettingsPage.OUTPUTS -> R.string.settings_group_outputs
                    SettingsPage.RELAY -> R.string.settings_group_relay
                    SettingsPage.DATA -> R.string.settings_data_copy
                    SettingsPage.ABOUT -> R.string.settings_group_about
                    else -> R.string.settings_group_captions
                },
            )
            Body {
                when (group) {
                    SettingsPage.APP -> GroupCard { AppRows(s, a) }
                    SettingsPage.OUTPUTS -> GroupCard { OutputRows(s, a) }
                    SettingsPage.RELAY -> GroupCard { RelayRow(s, a) }
                    SettingsPage.DATA -> DataCopyPage(s.copy, a)
                    SettingsPage.ABOUT -> AboutPane(s.version, a)
                    else -> GroupCard { CaptionRows(s, a) }
                }
            }
        }
    }
}

/** The right pane's title, level with the page title on the left. */
@Composable
private fun PaneTitle(title: Int) {
    Box(Modifier.fillMaxWidth().heightIn(min = Size.Hit + Space.S4), contentAlignment = Alignment.CenterStart) {
        TitleText(stringResource(title), OuverType.StateTitle)
    }
}

// ---- The list ----

@Composable
private fun GroupLabel(text: Int, group: SettingsPage? = null) {
    val place = LocalListPlace.current
    val mark = if (group != null && place != null) Modifier.onPlaced { place.tops[group] = it.positionInParent().y } else Modifier
    LabelText(stringResource(text), OuverType.LabelSmall, mark.padding(start = Space.S1, top = Space.S2), color = OuverColor.Text3)
}

@Composable
private fun GroupCard(content: @Composable ColumnScope.() -> Unit) {
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S1, content = content)
}

/** What a row ends with: an arrow to a page, a switch, or the sign of a link that leaves the app. */
internal sealed interface RowEnd {
    data object Next : RowEnd
    data object Link : RowEnd
    class Toggle(val checked: Boolean, val onChange: (Boolean) -> Unit) : RowEnd
}

/** One settings row (mockup `.set-row`): icon, name, current value, and its end. */
@Composable
internal fun SetRow(
    icon: ImageVector,
    title: String,
    detail: String,
    end: RowEnd = RowEnd.Next,
    detailColor: Color = OuverColor.Text2,
    tag: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow + Space.S3).clip(RoundedCornerShape(Radius.M))
            .pressScale(interaction).clickable(interaction, ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.S3, vertical = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        Box(Modifier.size(Size.Avatar + Space.S1).clip(RoundedCornerShape(Radius.S)).background(OuverColor.SoftFill), contentAlignment = Alignment.Center) {
            OuverIcon(icon, OuverColor.Teal)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                TruncatedText(title, OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (tag != null) OuverChip(tag)
            }
            TruncatedText(detail, OuverType.BodySmall, maxLines = 2, color = detailColor)
        }
        when (end) {
            RowEnd.Next -> OuverIcon(OuverIcons.Chevron, OuverColor.Text3)
            RowEnd.Link -> OuverIcon(OuverIcons.External, OuverColor.Text3)
            is RowEnd.Toggle -> OuverToggle(end.checked, end.onChange, title)
        }
    }
}

@Composable
private fun CaptionsGroup(s: SettingsState, a: SettingsActions) {
    GroupLabel(R.string.settings_group_captions, SettingsPage.CAPTIONS)
    GroupCard { CaptionRows(s, a) }
}

@Composable
private fun CaptionRows(s: SettingsState, a: SettingsActions) {
    SetRow(
        OuverIcons.Globe, stringResource(R.string.settings_languages),
        if (s.languages == 0) stringResource(R.string.settings_languages_none) else stringResource(R.string.settings_languages_detail, s.languages),
        onClick = a.onLanguages,
    )
    SetRow(
        OuverIcons.Voices, stringResource(R.string.settings_voices),
        when {
            s.wearerWithoutModel -> stringResource(R.string.settings_voices_model_missing)
            s.voices == 0 -> stringResource(R.string.settings_voices_none)
            else -> pluralStringResource(R.plurals.settings_voices_count, s.voices, s.voices)
        },
        detailColor = if (s.wearerWithoutModel) OuverColor.AmberLight else OuverColor.Text2,
        onClick = a.onVoices,
    )
    val callMeOn = s.callMe.active
    SetRow(
        OuverIcons.Ear, stringResource(R.string.settings_call_me),
        if (callMeOn) stringResource(R.string.settings_call_me_on, s.callMe.names.first()) else stringResource(R.string.settings_call_me_off),
        end = RowEnd.Toggle(callMeOn, a.onCallMe),
        onClick = a.onCallMeEdit,
    )
    SetRow(OuverIcons.History, stringResource(R.string.settings_history), stringResource(R.string.settings_history_detail), onClick = a.onHistory)
    SetRow(OuverIcons.Alert, stringResource(R.string.speak_warning_title), stringResource(R.string.settings_warning_detail), onClick = a.onWarning)
}

/** The App group (M12d): the app language and full screen. */
@Composable
private fun AppRows(s: SettingsState, a: SettingsActions) {
    val sheet = LocalAppSheet.current
    val language = if (s.appLanguage.isEmpty()) {
        stringResource(R.string.app_language_default_detail, java.util.Locale.getDefault().let { it.getDisplayLanguage(it).replaceFirstChar { c -> c.titlecase(it) } })
    } else {
        stringResource(AppLanguage.label(s.appLanguage))
    }
    SetRow(OuverIcons.Globe, stringResource(R.string.settings_app_language), language) { sheet.value = true }
    SetRow(
        OuverIcons.Grid, stringResource(R.string.settings_full_screen),
        stringResource(if (s.fullScreen) R.string.settings_full_screen_on else R.string.settings_full_screen_off),
        end = RowEnd.Toggle(s.fullScreen, a.onFullScreen),
        onClick = { a.onFullScreen(!s.fullScreen) },
    )
}

/** The app language: the phone's or one of the six; a tap applies it and closes the sheet. */
@Composable
private fun AppLanguageSheet(current: String, a: SettingsActions, onClose: () -> Unit) {
    OuverDialog(onClose, stringResource(R.string.add_close)) {
        CardTitle(stringResource(R.string.settings_app_language))
        Gap(Space.S2)
        SubText(stringResource(R.string.app_language_explain))
        Gap(Space.S4)
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
            AppLanguage.tags.forEach { tag ->
                val on = tag == current
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Size.ListRow).clip(RoundedCornerShape(Radius.M))
                        .background(if (on) OuverColor.Teal.copy(alpha = OuverTint.Chosen) else Color.Transparent)
                        .selectable(on, role = Role.RadioButton) { onClose(); if (!on) a.onAppLanguage(tag) }
                        .padding(horizontal = Space.S3, vertical = Space.S2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TruncatedText(stringResource(AppLanguage.label(tag)), OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f))
                    if (on) OuverIcon(OuverIcons.Check, OuverColor.Teal)
                }
            }
        }
    }
}

@Composable
private fun OutputsGroup(s: SettingsState, a: SettingsActions) {
    GroupLabel(R.string.settings_group_outputs, SettingsPage.OUTPUTS)
    GroupCard { OutputRows(s, a) }
}

@Composable
private fun OutputRows(s: SettingsState, a: SettingsActions) {
    SetRow(OuverIcons.Pendant, stringResource(R.string.settings_display), stringResource(R.string.settings_display_detail), onClick = a.onDisplay)
    SetRow(
        OuverIcons.Watch, stringResource(R.string.settings_smartband), stringResource(R.string.settings_smartband_detail),
        end = RowEnd.Toggle(s.smartband, a.onSmartband),
        onClick = { a.onSmartband(!s.smartband) },
    )
    SetRow(
        OuverIcons.Vibrate, stringResource(R.string.settings_vibrate), stringResource(R.string.settings_vibrate_detail),
        end = RowEnd.Toggle(s.vibrate, a.onVibrate),
        onClick = { a.onVibrate(!s.vibrate) },
    )
    SetRow(
        OuverIcons.Mic, stringResource(R.string.settings_microphone),
        stringResource(if (s.boardMic) R.string.settings_microphone_detail_device else R.string.settings_microphone_detail),
        end = RowEnd.Toggle(s.boardMic, a.onMicrophone),
        onClick = { a.onMicrophone(!s.boardMic) },
    )
}

@Composable
private fun RelayGroup(s: SettingsState, a: SettingsActions) {
    GroupLabel(R.string.settings_group_relay, SettingsPage.RELAY)
    GroupCard { RelayRow(s, a) }
}

@Composable
private fun RelayRow(s: SettingsState, a: SettingsActions) {
    SetRow(OuverIcons.Bell, stringResource(R.string.settings_relay), relayDetail(s.relay), end = RowEnd.Toggle(s.relay.enabled, a.onRelay), onClick = a.onRelayApps)
}

@Composable
private fun relayDetail(relay: RelaySettings): String = when (val id = relayDetailId(relay)) {
    R.plurals.settings_relay_on -> pluralStringResource(id, relay.apps.size, relay.apps.size)
    else -> stringResource(id)
}

/** The Settings relay row's status text: a string id, or the plural [R.plurals.settings_relay_on]. */
internal fun relayDetailId(relay: RelaySettings): Int = when {
    relay.apps.isEmpty() -> if (relay.enabled) R.string.relay_summary_on_none else R.string.settings_relay_none
    relay.enabled -> R.plurals.settings_relay_on
    else -> R.string.settings_relay_off
}

@Composable
private fun AboutGroup(a: SettingsActions) {
    GroupLabel(R.string.settings_group_about, SettingsPage.ABOUT)
    GroupCard {
        SetRow(OuverIcons.Shield, stringResource(R.string.settings_privacy), stringResource(R.string.settings_privacy_detail)) { a.onPage(SettingsPage.PRIVACY) }
        SetRow(OuverIcons.Code, stringResource(R.string.settings_attribution), stringResource(R.string.settings_attribution_detail)) { a.onPage(SettingsPage.ATTRIBUTION) }
        SetRow(OuverIcons.Dictionary, stringResource(R.string.settings_guide), stringResource(R.string.settings_guide_detail), onClick = a.onGuide)
        SetRow(OuverIcons.Logo, stringResource(R.string.settings_made_by), Creator.repoLabel, end = RowEnd.Link) { a.onOpenUrl(Creator.REPO) }
        SetRow(OuverIcons.Alert, stringResource(R.string.settings_report), stringResource(R.string.settings_report_detail), end = RowEnd.Link) { a.onOpenUrl(Creator.ISSUES) }
    }
    // Landscape shows these in its About pane; the portrait list shows them here (M09e item 6).
    TestBuildNotice()
    SupporterCard()
}

@Composable
private fun DebugGroup(entry: DebugEntry) {
    GroupLabel(R.string.settings_debug_only)
    GroupCard { SetRow(OuverIcons.Bug, entry.title, entry.detail, tag = entry.tag, onClick = entry.open) }
}

@Composable
private fun Footer(version: String) {
    SubText(stringResource(R.string.settings_footer, version), Modifier.fillMaxWidth().padding(vertical = Space.S3), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
}

// ---- Landscape: categories and storage ----

@Composable
private fun Categories(s: SettingsState, a: SettingsActions) {
    val on = s.page.group
    Column(verticalArrangement = Arrangement.spacedBy(Space.S1)) {
        Category(OuverIcons.Captions, R.string.settings_group_captions, stringResource(R.string.settings_group_captions_hint), on == SettingsPage.CAPTIONS) { a.onPage(SettingsPage.CAPTIONS) }
        Category(OuverIcons.Settings, R.string.settings_group_app, stringResource(R.string.settings_group_app_hint), on == SettingsPage.APP) { a.onPage(SettingsPage.APP) }
        Category(OuverIcons.Devices, R.string.settings_group_outputs, stringResource(R.string.settings_group_outputs_hint), on == SettingsPage.OUTPUTS) { a.onPage(SettingsPage.OUTPUTS) }
        Category(OuverIcons.Bell, R.string.settings_group_relay, relayDetail(s.relay), on == SettingsPage.RELAY) { a.onPage(SettingsPage.RELAY) }
        Category(OuverIcons.Save, R.string.settings_data_copy, lastSaved(s.copy), on == SettingsPage.DATA) { a.onPage(SettingsPage.DATA) }
        Category(OuverIcons.Info, R.string.settings_group_about, stringResource(R.string.settings_group_about_hint), on == SettingsPage.ABOUT) { a.onPage(SettingsPage.ABOUT) }
        s.debug?.let { d -> Category(OuverIcons.Bug, null, d.detail, false, title = d.title, tag = d.tag, onClick = d.open) }
    }
}

@Composable
private fun Category(icon: ImageVector, name: Int?, hint: String, selected: Boolean, title: String? = null, tag: String? = null, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(Radius.M)
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow).clip(shape)
            .background(if (selected) OuverColor.Ink4 else Color.Transparent)
            .pressScale(interaction).clickable(interaction, ripple(), role = Role.Tab, onClick = onClick)
            .padding(horizontal = Space.S3, vertical = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        OuverIcon(icon, if (selected) OuverColor.Teal else OuverColor.Text2)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                TruncatedText(title ?: stringResource(name!!), OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f, fill = false), color = if (selected) OuverColor.Text1 else OuverColor.Text2)
                if (tag != null) OuverChip(tag)
            }
            TruncatedText(hint, OuverType.BodySmall, maxLines = 1, color = OuverColor.Text3)
        }
    }
}

/** How much room Ouver takes: the language models and the user's own data (tablets.html "On this phone"). */
@Composable
private fun StorageCard(copy: DataCopyUi) {
    val models = copy.modelBytes ?: return
    val data = copy.dataBytes ?: return
    val total = models + data
    val context = LocalContext.current
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            NoWrapText(stringResource(R.string.settings_storage), OuverType.Label, Modifier.weight(1f))
            NoWrapText(bytes(context, total), OuverType.Label, color = OuverColor.Teal)
        }
        Gap(Space.S3)
        OuverProgress(if (total > 0) models.toFloat() / total else 0f)
        Gap(Space.S3)
        StorageLine(OuverColor.Teal, stringResource(R.string.settings_storage_models), bytes(context, models))
        StorageLine(OuverColor.Text3, stringResource(R.string.settings_storage_data), bytes(context, data))
    }
}

@Composable
private fun StorageLine(color: Color, label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
        ToneDot(color)
        TruncatedText(label, OuverType.BodySmall, maxLines = 1, modifier = Modifier.weight(1f), color = OuverColor.Text2)
        NoWrapText(value, OuverType.LabelSmall)
    }
}

@Composable
private fun lastSaved(copy: DataCopyUi): String =
    copy.lastSavedMs?.let { stringResource(R.string.settings_last_saved, dateTime(it)) } ?: stringResource(R.string.settings_never_saved)

internal fun bytes(context: android.content.Context, n: Long): String = android.text.format.Formatter.formatShortFileSize(context, n)

internal fun dateTime(ms: Long): String =
    java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(ms))
