package org.ouver.app.ui.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.TextFieldValue

/*
 * Speaking parts of the Captions screen (m13a5 fused mockup; m07a warning sheet). Each carries its own
 * sizes and spacing, so the screen only places them.
 */

/**
 * The typing row under the captions (approved mockup m13a5/captions-speak-fused): a pill field typed
 * with the phone's own keyboard, and the speak icon beside it. The keyboard's Send key says the text
 * too. The field grows to a few lines for a long phrase; the button stays at its foot.
 */
@Composable
fun ComposerRow(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    placeholder: String,
    speakLabel: String,
    canSend: Boolean,
    onSend: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Boolean = false,
) {
    val height = if (wide) Size.ComposerTablet else Size.Composer
    val style = if (wide) OuverType.Compose else OuverType.Body
    val shape = RoundedCornerShape(height / 2)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(Space.S3)) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            keyboardActions = KeyboardActions(onSend = { if (canSend) onSend() }),
            textStyle = style.copy(color = OuverColor.Text1),
            cursorBrush = SolidColor(OuverColor.Amber),
            maxLines = COMPOSER_LINES,
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = height)
                        .clip(shape)
                        .background(OuverColor.Inset)
                        .border(Size.StrokeBold, OuverColor.Amber.copy(alpha = if (value.text.isEmpty()) OuverTint.AmberLine else 1f), shape)
                        .padding(horizontal = Space.S5, vertical = Space.S3),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.text.isEmpty()) Text(placeholder, style = style, color = OuverColor.Text3, maxLines = 1)
                    inner()
                }
            },
        )
        RoundIcon(RoundKind.SPEAK, OuverIcons.Speak, speakLabel, onSend, diameter = height, enabled = canSend)
    }
}

/** A long phrase scrolls inside the field past this, so the conversation keeps its room. */
private const val COMPOSER_LINES = 4

/**
 * The warning message's text, with the pencil that opens the edit sheet (m13a5 mockup T1, tablet side
 * column). The Warning button in the header says it, so the card has no say button of its own.
 */
@Composable
fun WarningTextCard(
    title: String,
    /** The message in quotes; null while it loads, which shows the loading ring (M13a-4). */
    quote: String?,
    editLabel: String,
    onEdit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radius.L)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.verticalGradient(listOf(OuverColor.CardTop, OuverColor.CardBottom)))
            .background(Brush.radialGradient(listOf(OuverColor.Amber.copy(alpha = OuverTint.Tag), OuverColor.Amber.copy(alpha = 0f))))
            .border(Size.Stroke, OuverColor.Line, shape)
            .padding(start = Space.S5, end = Space.S2, top = Space.S1, bottom = Space.S5),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            OuverIcon(OuverIcons.Alert, OuverColor.Amber, size = Size.IconSmall)
            TitleText(title, OuverType.Label, color = OuverColor.Amber, modifier = Modifier.weight(1f))
            OuverIconButton(OuverIcons.Edit, editLabel, onEdit, tint = OuverColor.Text2)
        }
        if (quote == null) OuverSpinner() else Text(quote, style = OuverType.Quote.copy(fontSize = TypeSize.S17), color = OuverColor.Text1, modifier = Modifier.padding(end = Space.S3))
    }
}

/** A text input of several lines, styled like [OuverTextField], with a note and a count under it. */
@Composable
fun OuverTextArea(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    note: String,
    count: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radius.S)
    Column(modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            textStyle = OuverType.Body.copy(color = OuverColor.Text1),
            cursorBrush = SolidColor(OuverColor.Teal),
            modifier = Modifier.fillMaxWidth(),
            decorationBox = { inner ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = Size.TextAreaMin)
                        .clip(shape)
                        .background(OuverColor.Inset)
                        .border(Size.StrokeBold, OuverColor.Teal.copy(alpha = OuverTint.LiveLine), shape)
                        .padding(Space.S3),
                ) {
                    if (value.isEmpty()) Text(placeholder, style = OuverType.Body, color = OuverColor.Text3)
                    inner()
                }
            },
        )
        Gap(Space.S2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.S2)) {
            // The note is a sentence, so it wraps beside the count at a large font (M13a-4b).
            WrapText(note, OuverType.LabelSmall, Modifier.weight(1f), color = OuverColor.Text3)
            NoWrapText(count, OuverType.LabelSmall, color = OuverColor.Text3)
        }
    }
}

/** A teal text action, such as "Use the standard message", with a full touch target. */
@Composable
fun TextLink(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .heightIn(min = Size.Hit)
            .widthIn(min = Size.Hit) // a short label such as "Close" still gets a 48 dp target (M13a-2)
            .alpha(if (enabled) 1f else OuverTint.Disabled)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.CenterStart,
    ) { NoWrapText(label, OuverType.Label, color = OuverColor.Teal) }
}
