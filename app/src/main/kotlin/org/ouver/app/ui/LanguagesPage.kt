package org.ouver.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import org.ouver.app.R
import org.ouver.app.model.ModelKey
import org.ouver.app.model.ModelState
import org.ouver.app.model.ModelStorage
import org.ouver.app.ui.design.ActionRow
import org.ouver.app.ui.design.ButtonKind
import org.ouver.app.ui.design.CardTitle
import org.ouver.app.ui.design.Gap
import org.ouver.app.ui.design.LocalSizeClass
import org.ouver.app.ui.design.NoWrapText
import org.ouver.app.ui.design.OuverButton
import org.ouver.app.ui.design.OuverCard
import org.ouver.app.ui.design.OuverChip
import org.ouver.app.ui.design.OuverColor
import org.ouver.app.ui.design.OuverDialog
import org.ouver.app.ui.design.OuverIconButton
import org.ouver.app.ui.design.OuverIcons
import org.ouver.app.ui.design.OuverProgress
import org.ouver.app.ui.design.OuverTint
import org.ouver.app.ui.design.OuverType
import org.ouver.app.ui.design.Radius
import org.ouver.app.ui.design.Size
import org.ouver.app.ui.design.SizeClass
import org.ouver.app.ui.design.Space
import org.ouver.app.ui.design.SubText
import org.ouver.app.ui.design.TruncatedText
import org.ouver.core.model.ModelVariant
import org.ouver.core.speech.Language

/** One model as the Caption languages page shows it. */
class ModelEntry(val key: ModelKey, val state: ModelState, val sizeBytes: Long, val nonCommercial: Boolean)

/**
 * What the Caption languages page shows (M12d item 1; mockups docs/mockups/screens/m12d, notes §1).
 * [inUse] is the language captions use; its chosen model cannot be deleted without choosing another.
 */
class LanguagesUi(
    val models: Map<Language, List<ModelEntry>> = emptyMap(),
    val chosen: Map<Language, ModelVariant> = emptyMap(),
    val inUse: Language = Language.ENGLISH,
    val running: Boolean = false,
    val storage: ModelStorage? = null,
) {
    val downloading: Boolean get() = models.values.flatten().any { it.state is ModelState.Downloading }

    fun isChosen(key: ModelKey) = (chosen[key.language] ?: ModelVariant.STANDARD) == key.variant

    fun isInUse(key: ModelKey) = key.language == inUse && isChosen(key)

    fun entry(key: ModelKey): ModelEntry? = models[key.language]?.firstOrNull { it.key == key }

    /** Ready models captions could use instead of [key]. */
    fun replacements(key: ModelKey): List<ModelEntry> = models.values.flatten().filter { it.key != key && it.state == ModelState.Installed }
}

class LanguagesActions(
    val onDownload: (ModelKey) -> Unit = {},
    val onCancel: () -> Unit = {},
    val onChoose: (ModelKey) -> Unit = {},
    val onDelete: (ModelKey) -> Unit = {},
    /** Captions use [use] from now on (switching language if it is another one), then [delete] goes. */
    val onSwitchAndDelete: (delete: ModelKey, use: ModelKey) -> Unit = { _, _ -> },
)

/** The page body: storage, then one card per language (two columns on a tablet in landscape). */
@Composable
internal fun LanguagesPage(ui: LanguagesUi, a: LanguagesActions) {
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    ui.storage?.let { StorageSummary(it) }
    val languages = Language.entries.filter { ui.models[it].orEmpty().isNotEmpty() }
    if (LocalSizeClass.current == SizeClass.TABLET_LANDSCAPE) {
        val half = (languages.size + 1) / 2
        Row(horizontalArrangement = Arrangement.spacedBy(Space.S4)) {
            listOf(languages.take(half), languages.drop(half)).forEach { column ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S3)) {
                    column.forEach { LanguageCard(it, ui, a) { key -> deleting = key.id() } }
                }
            }
        }
    } else {
        languages.forEach { LanguageCard(it, ui, a) { key -> deleting = key.id() } }
    }
    val key = deleting?.let(::keyOf)
    if (key != null) {
        val close = { deleting = null }
        if (ui.isInUse(key)) InUseSheet(key, ui, a, close) else DeleteSheet(key, ui, a, close)
    }
}

private fun ModelKey.id() = "${language.tag}/${variant.key}"

private fun keyOf(id: String): ModelKey? {
    val (tag, variant) = id.split('/').takeIf { it.size == 2 } ?: return null
    return ModelKey(Language.fromTag(tag) ?: return null, ModelVariant.fromKey(variant) ?: return null)
}

@Composable
private fun StorageSummary(storage: ModelStorage) {
    val context = LocalContext.current
    OuverCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle(stringResource(R.string.languages_storage), Modifier.weight(1f))
            NoWrapText(bytes(context, storage.used), OuverType.Label, color = OuverColor.Teal)
        }
        Gap(Space.S3)
        val total = storage.used + storage.free
        OuverProgress(if (total > 0) storage.used.toFloat() / total else 0f)
        Gap(Space.S2)
        TruncatedText(
            stringResource(R.string.languages_storage_line, bytes(context, storage.used), bytes(context, storage.free)),
            OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2,
        )
    }
}

@Composable
private fun LanguageCard(language: Language, ui: LanguagesUi, a: LanguagesActions, onDelete: (ModelKey) -> Unit) {
    val inUse = language == ui.inUse
    OuverCard(Modifier.fillMaxWidth().testTag("lang-${language.tag}"), padding = Space.S2) {
        Row(Modifier.padding(horizontal = Space.S2, vertical = Space.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
            LanguageCode(language, inUse)
            TruncatedText(stringResource(Messages.language(language)), OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f))
            if (inUse) OuverChip(stringResource(R.string.languages_in_use), icon = OuverIcons.Check)
        }
        ui.models[language].orEmpty().forEach { ModelRow(it, ui, a, onDelete) }
    }
}

/** The language's short code in a circle; teal for the language captions use. */
@Composable
internal fun LanguageCode(language: Language, on: Boolean) {
    Box(
        Modifier.size(Size.Avatar + Space.S1).clip(CircleShape).background(if (on) OuverColor.Teal else OuverColor.SoftFill),
        contentAlignment = Alignment.Center,
    ) {
        NoWrapText(language.tag.take(2).uppercase(), OuverType.LabelSmall, color = if (on) OuverColor.TealInk else OuverColor.Teal)
    }
}

@Composable
private fun ModelRow(entry: ModelEntry, ui: LanguagesUi, a: LanguagesActions, onDelete: (ModelKey) -> Unit) {
    val context = LocalContext.current
    val chosen = ui.isChosen(entry.key)
    val ready = entry.state == ModelState.Installed
    val shape = RoundedCornerShape(Radius.M)
    val name = stringResource(variantName(entry.key.variant))
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow + Space.S3).clip(shape)
            .then(if (chosen && ready) Modifier.background(OuverColor.Teal.copy(alpha = OuverTint.Chosen)).border(Size.Stroke, OuverColor.Teal.copy(alpha = OuverTint.ChosenLine), shape) else Modifier)
            .selectable(chosen && ready, enabled = ready && !chosen, role = Role.RadioButton) { a.onChoose(entry.key) }
            .padding(start = Space.S3, end = Space.S1, top = Space.S2, bottom = Space.S2)
            .testTag("model-${entry.key.id()}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        Radio(chosen && ready, enabled = ready)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.S1)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
                TruncatedText(name, OuverType.Label, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                if (entry.nonCommercial) LicenceTag(stringResource(R.string.languages_non_commercial))
            }
            val size = bytes(context, entry.sizeBytes)
            when (val s = entry.state) {
                is ModelState.Downloading -> {
                    TruncatedText(stringResource(R.string.languages_downloading, bytes(context, (entry.sizeBytes * s.fraction).toLong()), size), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
                    OuverProgress(s.fraction)
                }
                is ModelState.Failed -> TruncatedText(stringResource(Messages.install(s.error)), OuverType.BodySmall, maxLines = 3, color = OuverColor.AmberLight)
                ModelState.Installed -> TruncatedText(stringResource(R.string.languages_ready, size), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
                ModelState.NotInstalled -> TruncatedText(stringResource(R.string.languages_not_downloaded, size), OuverType.BodySmall, maxLines = 2, color = OuverColor.Text2)
            }
        }
        when (entry.state) {
            is ModelState.Downloading -> OuverIconButton(OuverIcons.Close, stringResource(R.string.languages_cancel_download, name), a.onCancel, soft = true, tint = OuverColor.Text1)
            ModelState.Installed -> OuverIconButton(OuverIcons.Trash, stringResource(R.string.languages_delete, name), { onDelete(entry.key) })
            is ModelState.Failed -> OuverIconButton(OuverIcons.Refresh, stringResource(R.string.languages_retry, name), { a.onDownload(entry.key) }, soft = true, enabled = !ui.downloading, tint = OuverColor.Amber)
            ModelState.NotInstalled -> OuverIconButton(OuverIcons.Download, stringResource(R.string.languages_download, name), { a.onDownload(entry.key) }, soft = true, enabled = !ui.downloading, tint = OuverColor.Teal)
        }
    }
}

internal fun variantName(variant: ModelVariant): Int = when (variant) {
    ModelVariant.STANDARD -> R.string.languages_standard
    ModelVariant.ACCURATE -> R.string.languages_accurate
}

@Composable
private fun Radio(on: Boolean, enabled: Boolean) {
    Box(
        Modifier.size(Size.Radio).border(Size.StrokeBold * 1.5f, if (on) OuverColor.Teal else if (enabled) OuverColor.Text3 else OuverColor.Line2, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Box(Modifier.size(Size.RadioDot).background(OuverColor.Teal, CircleShape))
    }
}

@Composable
private fun LicenceTag(text: String) {
    val shape = RoundedCornerShape(Radius.S)
    Box(Modifier.border(Size.Stroke, OuverColor.Line2, shape).padding(horizontal = Space.S2)) {
        NoWrapText(text, OuverType.LabelSmall, color = OuverColor.Text3)
    }
}

/** The model's full name for the sheets: "English, More accurate"; a one-model language is named alone. */
@Composable
private fun modelTitle(key: ModelKey, ui: LanguagesUi): String {
    val language = stringResource(Messages.language(key.language))
    return if (ui.models[key.language].orEmpty().size > 1) stringResource(R.string.languages_model_name, language, stringResource(variantName(key.variant))) else language
}

/** Delete always asks first, with the room it frees. */
@Composable
private fun DeleteSheet(key: ModelKey, ui: LanguagesUi, a: LanguagesActions, onClose: () -> Unit) {
    val context = LocalContext.current
    OuverDialog(onClose, stringResource(R.string.add_close), actions = {
        ActionRow(listOf(false, true)) { confirm, m ->
            if (confirm) {
                OuverButton(stringResource(R.string.languages_delete_confirm), { a.onDelete(key); onClose() }, m, kind = ButtonKind.DANGER, icon = OuverIcons.Trash)
            } else {
                OuverButton(stringResource(R.string.voices_cancel), onClose, m, kind = ButtonKind.GHOST)
            }
        }
    }) {
        CardTitle(stringResource(R.string.languages_delete_title, modelTitle(key, ui)))
        Gap(Space.S2)
        SubText(stringResource(R.string.languages_delete_body, bytes(context, ui.entry(key)?.sizeBytes ?: 0)))
    }
}

/**
 * The model captions use: the user picks what captions use instead, then it is deleted. With nothing
 * else ready, or while captions run on it, the sheet explains and offers only Cancel.
 */
@Composable
private fun InUseSheet(key: ModelKey, ui: LanguagesUi, a: LanguagesActions, onClose: () -> Unit) {
    val options = ui.replacements(key)
    var pick by rememberSaveable { mutableStateOf(options.firstOrNull()?.key?.id()) }
    val use = pick?.let(::keyOf)?.takeIf { !ui.running && options.any { o -> o.key == it } }
    OuverDialog(onClose, stringResource(R.string.add_close), actions = {
        ActionRow(if (use != null) listOf(false, true) else listOf(false)) { confirm, m ->
            if (confirm && use != null) {
                OuverButton(stringResource(R.string.languages_switch_delete), { a.onSwitchAndDelete(key, use); onClose() }, m, kind = ButtonKind.DANGER)
            } else {
                OuverButton(stringResource(R.string.voices_cancel), onClose, m, kind = ButtonKind.GHOST)
            }
        }
    }) {
        CardTitle(stringResource(R.string.languages_in_use_title, modelTitle(key, ui)))
        Gap(Space.S2)
        when {
            ui.running -> SubText(stringResource(R.string.languages_in_use_running))
            options.isEmpty() -> SubText(stringResource(R.string.languages_in_use_none))
            else -> {
                SubText(stringResource(R.string.languages_in_use_body))
                Gap(Space.S3)
                OuverCard(Modifier.fillMaxWidth(), padding = Space.S1) {
                    options.forEach { option ->
                        val id = option.key.id()
                        ReplacementRow(modelTitle(option.key, ui), option.key.language, pick == id) { pick = id }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplacementRow(title: String, language: Language, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Size.ListRow).clip(RoundedCornerShape(Radius.M))
            .background(if (selected) OuverColor.Teal.copy(alpha = OuverTint.Chosen) else Color.Transparent)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = Space.S3, vertical = Space.S2),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.S3),
    ) {
        LanguageCode(language, false)
        TruncatedText(title, OuverType.Label, maxLines = 2, modifier = Modifier.weight(1f))
        Radio(selected, enabled = true)
    }
}
