package org.ouver.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.ouver.app.R
import org.ouver.app.datacopy.CopyMessage
import org.ouver.app.datacopy.CopyWork
import org.ouver.app.datacopy.DataCopy
import org.ouver.app.datacopy.DataCopyUi
import org.ouver.app.datacopy.CopyCounts
import org.ouver.app.settings.AttributionData
import org.ouver.app.settings.CreditGroup
import org.ouver.app.settings.Creator
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.fadingScroll
import org.ouver.app.ui.design.BackHeader
import org.ouver.app.ui.design.Banner
import org.ouver.app.ui.design.BannerKind
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.ChoiceRows
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIcon
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.LoadingLine
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TextLink
import org.ouver.app.ui.design.TruncatedText
import org.ouver.app.ui.design.pressScale
import org.ouver.core.datacopy.DataCopyFormat.Refusal
import org.ouver.core.datacopy.SafetyCopies

// ---- Data copy (phones.html "Data copy", tablets.html "Settings · Data copy") ----

@Composable
internal fun DataCopyPage(copy: DataCopyUi, a: SettingsActions) {
    val busy = copy.work != null
    SubText(stringResource(R.string.copy_lead))
    copy.message?.let { MessageBanner(it, a) }
    NoWrapText(stringResource(R.string.copy_holds), OuverType.Label, Modifier.padding(top = Space.S2))
    copy.counts?.let { CountsView(it) }
    SubText(stringResource(R.string.copy_not_included))
    val wide = LocalSizeClass.current != SizeClass.PHONE_PORTRAIT
    val save = @Composable { m: Modifier -> ActionWithNote(R.string.copy_save, R.string.copy_save_note, ButtonKind.TEAL, OuverIcons.Export, !busy, a.onSave, m) }
    val load = @Composable { m: Modifier -> ActionWithNote(R.string.copy_load, R.string.copy_load_note, ButtonKind.GHOST, OuverIcons.Download, !busy, a.onLoad, m) }
    if (wide) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            save(Modifier.weight(1f))
            load(Modifier.weight(1f))
        }
    } else {
        save(Modifier.fillMaxWidth())
        load(Modifier.fillMaxWidth())
    }
    when (copy.work) {
        CopyWork.SAVING -> LoadingLine(stringResource(R.string.copy_saving))
        CopyWork.CHECKING -> LoadingLine(stringResource(R.string.copy_checking))
        else -> Unit
    }
    NoWrapText(stringResource(R.string.copy_safety), OuverType.Label, Modifier.padding(top = Space.S2))
    if (copy.safety.isEmpty()) {
        SubText(stringResource(R.string.copy_safety_none))
    } else {
        val context = LocalContext.current
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S2) {
            copy.safety.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(horizontal = Space.S2, vertical = Space.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
                    OuverIcon(OuverIcons.History, OuverColor.Teal)
                    Column(Modifier.weight(1f)) {
                        TruncatedText(stringResource(safetyReason(row.entry.reason)), OuverType.Label, maxLines = 2)
                        TruncatedText(stringResource(R.string.copy_safety_meta, dateTime(row.entry.createdMs), bytes(context, row.bytes)), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
                    }
                    OuverButton(stringResource(R.string.copy_restore), { a.onRestore(row.entry) }, kind = ButtonKind.GHOST, enabled = !busy)
                }
            }
        }
    }
}

@Composable
private fun ActionWithNote(label: Int, note: Int, kind: ButtonKind, icon: ImageVector, enabled: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.S1)) {
        OuverButton(stringResource(label), onClick, Modifier.fillMaxWidth(), kind = kind, icon = icon, enabled = enabled)
        SubText(stringResource(note), Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** The counts of a copy: a short list on phones in portrait, tiles where there is width (mockups). */
@Composable
private fun CountsView(c: CopyCounts) {
    val items = listOf(
        stringResource(R.string.copy_count_dictionary) to c.dictionary.toString(),
        stringResource(R.string.copy_count_trainer) to c.trainer.toString(),
        stringResource(R.string.copy_count_words) to c.words.toString(),
        stringResource(R.string.copy_count_voices) to c.voices.toString(),
        stringResource(R.string.copy_count_history) to c.history.toString(),
        stringResource(R.string.copy_count_settings) to stringResource(R.string.copy_count_all),
    )
    if (LocalSizeClass.current == SizeClass.PHONE_PORTRAIT) {
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
            items.forEach { (label, value) -> CountLine(label, value) }
        }
    } else {
        ChoiceRows(items) { (label, value), m ->
            OuverCard(m, padding = Space.S3) {
                NoWrapText(value, OuverType.Figure, color = OuverColor.Teal)
                TruncatedText(label, OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
            }
        }
    }
}

@Composable
private fun CountLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S1), verticalAlignment = Alignment.CenterVertically) {
        TruncatedText(label, OuverType.BodySmall, maxLines = 1, modifier = Modifier.weight(1f), color = OuverColor.Text2)
        NoWrapText(value, OuverType.Label)
    }
}

private fun safetyReason(r: SafetyCopies.Reason) = when (r) {
    SafetyCopies.Reason.LOAD -> R.string.copy_safety_load
    SafetyCopies.Reason.RESTORE -> R.string.copy_safety_restore
}

@Composable
private fun MessageBanner(m: CopyMessage, a: SettingsActions) {
    val text = when (m) {
        CopyMessage.Saved -> R.string.copy_saved
        CopyMessage.SaveFailed -> R.string.copy_save_failed
        is CopyMessage.Refused -> when (m.reason) {
            Refusal.NOT_A_COPY -> R.string.copy_refused_not_copy
            Refusal.OTHER_APP -> R.string.copy_refused_other_app
            Refusal.NEWER -> R.string.copy_refused_newer
            Refusal.DAMAGED -> R.string.copy_refused_damaged
            Refusal.TOO_LARGE -> R.string.copy_refused_too_large
        }
        is CopyMessage.LoadFailed -> when (m.reason) {
            DataCopy.LoadFailure.NOT_READY -> R.string.copy_failed_not_ready
            DataCopy.LoadFailure.NO_SPACE -> R.string.copy_failed_space
            DataCopy.LoadFailure.SAFETY_COPY_FAILED -> R.string.copy_failed_safety
            DataCopy.LoadFailure.WRITE_FAILED -> R.string.copy_failed_write
        }
    }
    Banner(
        stringResource(text),
        if (m == CopyMessage.Saved) BannerKind.INFO else BannerKind.ERROR,
        action = { TextLink(stringResource(R.string.copy_dismiss), a.onDismissMessage) },
    )
}

/**
 * The review before a load or restore (phones.html "Replace your data?"). It is the confirmation:
 * nothing is written until Replace. A safety copy names its reason and time, each on its own line.
 */
@Composable
internal fun CopyReviewDialog(copy: DataCopyUi, a: SettingsActions) {
    val review = copy.review ?: return
    val loading = copy.work == CopyWork.LOADING
    OuverDialog(
        onDismiss = { if (!loading) a.onCancelReview() },
        closeLabel = stringResource(R.string.copy_close),
        actions = {
            ActionRow(listOf(false, true)) { replace, m ->
                if (replace) OuverButton(stringResource(R.string.copy_replace), a.onConfirm, m, kind = ButtonKind.AMBER, enabled = !loading)
                else OuverButton(stringResource(R.string.copy_cancel), a.onCancelReview, m, kind = ButtonKind.GHOST, enabled = !loading)
            }
        },
    ) {
        Box(Modifier.size(Size.DevIcon).clip(CircleShape).background(OuverColor.Amber.copy(alpha = OuverTint.Tag)), contentAlignment = Alignment.Center) {
            OuverIcon(OuverIcons.Alert, OuverColor.Amber, size = Size.IconLarge)
        }
        Gap(Space.S3)
        Text(stringResource(if (review.safety != null) R.string.copy_review_restore_title else R.string.copy_review_title), style = OuverType.StateTitle, color = OuverColor.Text1)
        Gap(Space.S2)
        SubText(stringResource(R.string.copy_review_body))
        Gap(Space.S4)
        val safety = review.safety
        if (safety == null) {
            CheckLine(stringResource(R.string.copy_review_file, dateTime(review.createdMs), review.schema))
        } else {
            CheckLine(stringResource(if (safety.reason == SafetyCopies.Reason.LOAD) R.string.copy_review_safety_load else R.string.copy_review_safety_restore))
            Text(dateTime(safety.createdMs), style = OuverType.Label, color = OuverColor.Text1, modifier = Modifier.padding(start = Size.Icon + Space.S3))
        }
        Gap(Space.S2)
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S3) {
            CountLine(stringResource(R.string.copy_count_dictionary), review.counts.dictionary.toString())
            CountLine(stringResource(R.string.copy_count_trainer), review.counts.trainer.toString())
            CountLine(stringResource(R.string.copy_count_words), review.counts.words.toString())
            CountLine(stringResource(R.string.copy_count_voices), review.counts.voices.toString())
            CountLine(stringResource(R.string.copy_count_history), review.counts.history.toString())
        }
        Gap(Space.S2)
        CheckLine(stringResource(R.string.copy_review_safety_first))
        Gap(Space.S2)
        SubText(stringResource(if (loading) R.string.copy_loading else R.string.copy_review_restart))
    }
}

@Composable
private fun CheckLine(text: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = Space.S1), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        OuverIcon(OuverIcons.Check, OuverColor.Teal)
        Text(text, style = OuverType.BodySmall, color = OuverColor.Text1, modifier = Modifier.weight(1f))
    }
}

// ---- Privacy (phones.html "Privacy") ----

@Composable
internal fun PrivacyPage(a: SettingsActions) {
    OuverCard(Modifier.fillMaxWidth(), accent = OuverColor.Teal) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            Box(Modifier.size(Size.DevIcon).clip(CircleShape).background(OuverColor.Teal.copy(alpha = OuverTint.Tag)), contentAlignment = Alignment.Center) {
                OuverIcon(OuverIcons.Shield, OuverColor.Teal, size = Size.IconLarge)
            }
            Column(Modifier.weight(1f)) {
                TruncatedText(stringResource(R.string.privacy_hero_title), OuverType.CardTitle, maxLines = 2)
                SubText(stringResource(R.string.privacy_hero_sub))
            }
        }
    }
    PrivacyItem(OuverIcons.Data, R.string.privacy_stored, R.string.privacy_stored_short)
    PrivacyItem(OuverIcons.Globe, R.string.privacy_network, R.string.privacy_network_short)
    PrivacyItem(OuverIcons.Voices, R.string.privacy_voices, R.string.privacy_voices_short)
    PrivacyItem(OuverIcons.Bell, R.string.privacy_notifications, R.string.privacy_notifications_short)
    PrivacyItem(OuverIcons.Save, R.string.privacy_backups, R.string.privacy_backups_short)
    OuverButton(stringResource(R.string.privacy_full), { a.onPage(SettingsPage.PRIVACY_FULL) }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, icon = OuverIcons.Shield)
}

@Composable
private fun PrivacyItem(icon: ImageVector, title: Int, text: Int) {
    Row(Modifier.fillMaxWidth().padding(horizontal = Space.S1), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        OuverIcon(icon, OuverColor.Teal)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
            TruncatedText(stringResource(title), OuverType.Label, maxLines = 2)
            Text(stringResource(text), style = OuverType.BodySmall, color = OuverColor.Text2)
        }
    }
}

/** The full policy, in the four sections of Shared knowledge guides/data-copy.md. */
@Composable
internal fun PrivacyFullPage() {
    PolicySection(R.string.privacy_section_stored, R.string.privacy_stored_1)
    PolicySection(R.string.privacy_section_where, R.string.privacy_where_1, R.string.privacy_where_2, R.string.privacy_where_3, R.string.privacy_where_4)
    PolicySection(R.string.privacy_section_shared, R.string.privacy_shared_1, R.string.privacy_shared_2, R.string.privacy_shared_3, R.string.privacy_shared_4)
    PolicySection(R.string.privacy_section_copies, R.string.privacy_copies_1, R.string.privacy_copies_2, R.string.privacy_copies_3, R.string.privacy_copies_4)
}

@Composable
private fun PolicySection(title: Int, vararg paragraphs: Int) {
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(title))
        paragraphs.forEach {
            Gap(Space.S2)
            Text(stringResource(it), style = OuverType.Body, color = OuverColor.Text2)
        }
    }
}

// ---- Attribution (phones.html "More pages") ----

@Composable
internal fun AttributionPage(a: SettingsActions) {
    SubText(stringResource(R.string.attribution_intro))
    val credits = AttributionData.credits
    for (group in CreditGroup.entries) {
        NoWrapText(
            stringResource(when (group) { CreditGroup.CODE -> R.string.attribution_code; CreditGroup.FONTS -> R.string.attribution_fonts; CreditGroup.DATA -> R.string.attribution_data; CreditGroup.PERMISSION -> R.string.attribution_permission }),
            OuverType.LabelSmall, Modifier.padding(start = Space.S1, top = Space.S2), color = OuverColor.Text3,
        )
        OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
            credits.forEachIndexed { i, c ->
                if (c.group != group) return@forEachIndexed
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier.fillMaxWidth().heightIn(min = Size.ListRow + Space.S3).clip(RoundedCornerShape(Radius.M))
                        .pressScale(interaction).clickable(interaction, ripple(), role = Role.Button) { a.onLicence(i) }
                        .padding(horizontal = Space.S3, vertical = Space.S2),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.S3),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
                        TruncatedText(stringResource(c.name), OuverType.Label, maxLines = 2)
                        TruncatedText(stringResource(c.use), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
                    }
                    OuverChip(stringResource(c.licence))
                }
            }
        }
    }
}

/** One credit: its use, its source and its full licence (from the app's assets, or a link). */
@Composable
internal fun ColumnScope.LicenceHeaderAndPage(index: Int, a: SettingsActions) {
    val c = AttributionData.credits.getOrNull(index) ?: AttributionData.credits.first()
    BackHeader(stringResource(c.name), stringResource(R.string.nav_back), a.onBack, trailing = {})
    val context = LocalContext.current
    val text by produceState<String?>(null, c.licenceFile) {
        val file = c.licenceFile ?: return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                context.assets.open(file).bufferedReader().use { it.readText() }
            } catch (e: java.io.IOException) {
                ""
            }
        }
    }
    Column(
        Modifier.weight(1f).fillMaxWidth().fadingScroll().padding(bottom = Space.S6),
        verticalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        OuverCard(Modifier.fillMaxWidth()) {
            SubText(stringResource(c.use))
            Gap(Space.S3)
            Row(verticalAlignment = Alignment.CenterVertically) { OuverChip(stringResource(c.licence)) }
            c.url?.let { url ->
                Gap(Space.S3)
                OuverButton(stringResource(R.string.attribution_source), { a.onOpenUrl(url) }, Modifier.fillMaxWidth(), kind = ButtonKind.TEAL, icon = OuverIcons.External)
            }
            c.licenceUrl?.let { url ->
                Gap(Space.S2)
                OuverButton(stringResource(R.string.attribution_licence_page), { a.onOpenUrl(url) }, Modifier.fillMaxWidth(), kind = ButtonKind.GHOST, icon = OuverIcons.External)
            }
        }
        val shown = text
        if (c.licenceFile != null && shown != null) {
            if (shown.isEmpty()) {
                Banner(stringResource(R.string.attribution_licence_missing), BannerKind.ERROR)
            } else {
                OuverCard(Modifier.fillMaxWidth()) { Text(shown, style = OuverType.BodySmall, color = OuverColor.Text2) }
            }
        }
    }
}

// ---- About (tablets.html "Settings · About") ----

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AboutPane(version: String, a: SettingsActions) {
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            Box(Modifier.size(Size.DevIcon).clip(RoundedCornerShape(Radius.Icon)).background(OuverColor.SoftFill), contentAlignment = Alignment.Center) {
                OuverIcon(OuverIcons.Logo, OuverColor.Teal, size = Size.IconLarge)
            }
            Column(Modifier.weight(1f)) {
                CardTitle(stringResource(R.string.app_name))
                TruncatedText(stringResource(R.string.about_version, version), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
            }
        }
        Gap(Space.S3)
        Text(stringResource(R.string.about_description), style = OuverType.Body, color = OuverColor.Text2)
        TestBuildNotice()
        Gap(Space.S3)
        // The two chips wrap to a second line where they do not fit (M13a-3: the licence chip was cut).
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.S2), verticalArrangement = Arrangement.spacedBy(Space.S2)) {
            OuverChip(Creator.repoLabel, icon = OuverIcons.Code)
            OuverChip(stringResource(R.string.about_licence))
        }
        Gap(Space.S3)
        OuverButton(stringResource(R.string.about_open_repo), { a.onOpenUrl(Creator.REPO) }, Modifier.fillMaxWidth(), kind = ButtonKind.TEAL, icon = OuverIcons.External)
    }
    SupporterCard()
    OuverCard(Modifier.fillMaxWidth()) {
        CardTitle(stringResource(R.string.settings_privacy))
        Gap(Space.S2)
        listOf(
            R.string.privacy_check_stays, R.string.privacy_check_no_accounts, R.string.privacy_check_online,
            R.string.privacy_check_consent, R.string.privacy_check_relay,
        ).forEach { CheckLine(stringResource(it)) }
        TextLink(stringResource(R.string.privacy_read_full), { a.onPage(SettingsPage.PRIVACY) })
    }
    OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
        SetRow(OuverIcons.Dictionary, stringResource(R.string.settings_guide), stringResource(R.string.settings_guide_detail), onClick = a.onGuide)
        SetRow(OuverIcons.Code, stringResource(R.string.settings_attribution), stringResource(R.string.settings_attribution_detail)) { a.onPage(SettingsPage.ATTRIBUTION) }
        SetRow(OuverIcons.Alert, stringResource(R.string.settings_report), stringResource(R.string.settings_report_detail), end = RowEnd.Link) { a.onOpenUrl(Creator.ISSUES) }
    }
}

/**
 * The association that supports the project (M09d-b, plan item 10): a line naming it, its logo and a
 * thanks to its President. The logo resource is white on transparent and tinted from a text token, so
 * it follows the theme. It is used with the association's written permission (THIRD_PARTY.md).
 */
@Composable
internal fun SupporterCard() {
    val name = stringResource(R.string.supporter_ouvir_name)
    OuverCard(Modifier.fillMaxWidth()) {
        NoWrapText(stringResource(R.string.about_supporter_label), OuverType.LabelSmall, color = OuverColor.Text3)
        Gap(Space.S2)
        Text(stringResource(R.string.about_supporter_text, name), style = OuverType.Body, color = OuverColor.Text2)
        Gap(Space.S4)
        Image(
            painterResource(R.drawable.partner_ouvir_logo),
            contentDescription = stringResource(R.string.about_supporter_logo, stringResource(R.string.supporter_ouvir_short)),
            modifier = Modifier.widthIn(max = Size.PartnerLogoMax).fillMaxWidth().aspectRatio(PARTNER_LOGO_RATIO),
            contentScale = ContentScale.Fit,
            colorFilter = ColorFilter.tint(OuverColor.Text1),
        )
        Gap(Space.S4)
        Text(
            stringResource(R.string.about_supporter_thanks, stringResource(R.string.supporter_ouvir_president)),
            style = OuverType.BodySmall, color = OuverColor.Text2,
        )
    }
}

/**
 * The tester build (beta build type) says so, so a tester never takes it for the final app. Shown on
 * About in both layouts (M09e item 6); nothing in other builds.
 */
@Composable
internal fun TestBuildNotice() {
    if (!booleanResource(R.bool.test_build)) return
    Gap(Space.S2)
    Text(stringResource(R.string.about_test_build), style = OuverType.BodySmall, color = OuverColor.Amber)
}

/** Width over height of partner_ouvir_logo.webp (1000 × 291, made by scripts/make-partner-logo.py). */
private const val PARTNER_LOGO_RATIO = 1000f / 291f
